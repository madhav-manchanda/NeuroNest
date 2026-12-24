package com.madhav.universalsearch

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.format.DateFormat
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.Date
import java.util.zip.GZIPInputStream

const val SPACE="Mind Space"
const val TICKETS="Tickets"
const val REMIND="Reminders"
data class Saved(val kind:String,val id:String=UUID.randomUUID().toString(),val title:String="",val summary:String="",val link:String="",val file:String="",val due:Long=0,val done:Boolean=false,val details:String="",val meta:String=""){
    fun matches(q:String):Boolean{
        val hay="$title $summary $link $details $meta".folded()
        return q.folded().split(" ").filter {it.isNotBlank()}.all { t->
            hay.contains(t) || (t.length>=4 && t.endsWith("s") && !t.endsWith("ss") && hay.contains(t.dropLast(1)))
        }
    }
}
fun Context.itemsStore()=getSharedPreferences("personal",0)
fun Context.savedItems():List<Saved> = itemsStore().all.mapNotNull { (id,v)->
    runCatching {
        val j=JSONObject(v.toString())
        Saved(j.getString("kind"),id,j.getString("title"),j.optString("summary"),j.optString("link"),j.optString("file"),j.optLong("due"),j.optBoolean("done"),j.optString("details"),j.optString("meta"))
    }.getOrNull()
}.sortedByDescending {itemsStore().getString(it.id,null)?.let {s->JSONObject(s).optLong("updated")}?:0}
fun Context.saveItem(item:Saved){
    with(item){
        val j=JSONObject().put("kind",kind).put("title",title).put("summary",summary).put("link",link).put("file",file).put("due",due).put("done",done).put("updated",System.currentTimeMillis()).put("details",details).put("meta",meta)
        itemsStore().edit().putString(id,j.toString()).apply()
        if(kind==REMIND)alarm(item)
    }
}
fun Context.savedFile(name:String)=File(File(filesDir,"saved").apply { mkdirs() },name)
fun Context.removeItem(item:Saved){
    itemsStore().edit().remove(item.id).apply()
    if(item.file.isNotBlank())savedFile(item.file).delete()
    runCatching {
        val img=JSONObject(item.meta).optString("img")
        if(img.isNotBlank())savedFile(img).delete()
    }
    if(item.kind==REMIND)alarm(item.copy(done=true))
}
fun Context.privateUri(file:File)=FileProvider.getUriForFile(this,packageName+".saved",file)
fun Context.displayTime(time:Long)=DateFormat.getMediumDateFormat(this).format(Date(time))+" · "+DateFormat.getTimeFormat(this).format(Date(time))
fun webLink(value:String):Uri?{
    val url=Uri.parse(value.trim().let {if("://" in it)it else "https://$it"})
    return url.takeIf {it.scheme in listOf("https","http") && !it.host.isNullOrBlank() && it.host!!.contains('.') && it.userInfo==null && it.toString().none(Char::isWhitespace)}
}
private fun dotSim(a:FloatArray,b:FloatArray):Float{
    var s=0f
    for(i in a.indices)s+=a[i]*b[i]
    return s
}
private fun genericFileName(name:String):Boolean{
    val base=name.substringBeforeLast('.').trim()
    return base.isBlank() || base.matches(Regex("""(?i)(?:img|dsc|pxl|screenshot|vid|doc|scan|file|photo|image|saved[-_ ]item|pxl|mvimg)?[-_ \d]+"""))
}
private fun cleanOcrLine(s:String):String{
    val trimmed=s.replace(Regex("""\s+""")," ").trim()
    if(trimmed.length<3)return ""
    val letters=trimmed.count {it.isLetter()}
    if(letters<2)return ""
    val upper=trimmed.count {it.isUpperCase()}
    return if(upper>letters*0.7){
        trimmed.lowercase().split(" ").joinToString(" "){w->w.replaceFirstChar {c->c.uppercase()}}
    }else trimmed
}
fun Context.aiDescribeText(kind:String,rawTitle:String,text:String,tags:String="",image:Boolean=false):Pair<String,String>{
    val clean=text.replace(Regex("""\r\n?"""),"\n")
    val lines=clean.lines().map {it.replace(Regex("""\s+""")," ").trim()}.filter {it.length>2}.distinct()
    val candidates=clean.split(Regex("""(?<=[.!?])\s+|\n+"""))
        .map {it.replace(Regex("""\s+""")," ").trim()}
        .filter {it.length in 10..260}
        .distinct()
        .take(40)
    val model=runCatching {Models.get(this)}.getOrNull()
    val body=lines.take(35).joinToString("\n").take(2600)
    if(kind==TICKETS){
        val parsed=parseTicketInfo(text,rawTitle)
        if(parsed.hasStructuredData){
            return parsed.suggestedTitle(rawTitle).take(120) to parsed.compactSummary().ifBlank {rawTitle}
        }
        val key=Regex("""(?i)\b(pnr|flight|train|seat|gate|coach|departure|arrival|venue|date|boarding|booking|row|platform|from|to|reference|time|event|ticket|bus|class|ref)\b|\d{1,2}[:/-]\d{1,2}|\b[A-Z]{3}\s*[-→]\s*[A-Z]{3}\b""")
        val highlights=lines.filter {key.containsMatchIn(it) && !ticketNoise.containsMatchIn(it)}.distinct().take(6)
        val extracted=if(model!=null && body.length>=16) listOfNotNull(
            model.answer("What is the event, flight, train, movie, or booking name?",body)?.let {"Event: $it"},
            model.answer("What is the date and time?",body)?.let {"When: $it"},
            model.answer("What is the venue, location, route, or destination?",body)?.let {"Where: $it"},
            model.answer("What is the PNR, booking reference, ticket number, or seat?",body)?.let {"Ref/Seat: $it"}
        ).distinct() else emptyList()
        val ranked=if(model!=null && candidates.size>2){
            val target=model.vector("ticket booking event flight train seat gate venue date time pnr reference boarding")
            candidates.sortedByDescending {dotSim(target,model.vector(it))}.take(4)
        }else emptyList()
        val summary=(extracted+highlights+ranked).distinct().joinToString("\n")
            .ifBlank {lines.take(4).joinToString("\n")}
            .ifBlank {tags}
            .take(420)
            .ifBlank {if(image)"Photo · $rawTitle" else "Ticket · $rawTitle"}
        val suggestedTitle=if(genericFileName(rawTitle) && model!=null && body.length>=16){
            model.answer("What is the event, flight, train, movie, or booking name?",body)?.take(90)?:rawTitle
        }else rawTitle
        return suggestedTitle.take(120) to summary
    }
    val topic=if(model!=null && body.length>=16){
        model.answer("What is the main topic, title, or subject of this?",body)
    }else null
    val keyDetail=if(model!=null && body.length>=16){
        model.answer("What are the key details, dates, amounts, or summary?",body)
    }else null
    val ranked=if(model!=null && candidates.size>1){
        val focus=model.vector("main topic summary key details purpose date amount description")
        val docVec=candidates.take(12).map {model.vector(it)}.let {vecs->
            FloatArray(384){i->vecs.sumOf {it[i].toDouble()}.toFloat()/vecs.size}
        }
        candidates.sortedByDescending {
            val v=model.vector(it)
            0.55f*dotSim(docVec,v)+0.45f*dotSim(focus,v)
        }.take(3)
    }else lines.take(3)
    val parts=buildList {
        if(!topic.isNullOrBlank())add(cleanOcrLine(topic))
        if(!keyDetail.isNullOrBlank() && keyDetail!=topic)add(cleanOcrLine(keyDetail))
        for(s in ranked){
            val cs=cleanOcrLine(s)
            if(cs.isNotBlank() && none {it.contains(cs,true) || cs.contains(it,true)})add(cs)
            if(size>=3)break
        }
        val labelList=tags.split(",").map {it.trim()}.filter {it.isNotBlank()}
        if(image){
            val ocrPhrase=lines.map(::cleanOcrLine).filter {it.isNotBlank() && !it.matches(Regex("""^\d+\s+\w+$"""))}.distinct().take(3).joinToString(" — ")
            if(isEmpty() && ocrPhrase.isNotBlank()){
                val kindTag=labelList.firstOrNull()?.lowercase()?.takeIf {it !in setOf("flesh","nail","finger","hand","font","text")}
                add(if(kindTag!=null)"${kindTag.replaceFirstChar {it.uppercase()}} photo: $ocrPhrase" else "Photo showing $ocrPhrase")
            }else if(isEmpty() && labelList.isNotEmpty()){
                val main=labelList.first()
                val rest=labelList.drop(1).take(2).joinToString(", ")
                add(if(rest.isNotBlank())"Photo showing $main ($rest)" else "Photo of $main")
            }else if(ocrPhrase.isNotBlank() && none {it.contains(ocrPhrase.take(12),true)}){
                add(ocrPhrase)
            }
        }
    }.filter {it.isNotBlank()}
    val summary=parts.joinToString(" · ").ifBlank {lines.map(::cleanOcrLine).filter {it.isNotBlank()}.take(3).joinToString(" ").ifBlank {tags}}
        .take(260)
        .ifBlank {if(image)"Photo · $rawTitle" else "Document · $rawTitle"}
    val suggestedTitle=if(genericFileName(rawTitle)){
        val ocrTitle=if(image)lines.map(::cleanOcrLine).filter {it.isNotBlank() && !it.matches(Regex("""^\d+\s+\w+$"""))}.distinct().take(2).joinToString(" · ") else ""
        topic?.let(::cleanOcrLine)?.takeIf {it.isNotBlank()}?.take(90)
            ?:ocrTitle.takeIf {it.isNotBlank()}?.take(90)
            ?:tags.substringBefore(',').trim().takeIf {it.isNotBlank()}?.let {"$it photo"}
            ?:rawTitle
    }else rawTitle
    return suggestedTitle.take(120) to summary
}
data class LinkInfo(val title:String,val summary:String,val details:String,val ok:Boolean=true,val price:String="",val imageUrl:String="")

internal fun unescapeHtml(s:String)=s
    .replace("&amp;","&")
    .replace("&lt;","<")
    .replace("&gt;",">")
    .replace("&quot;","\"")
    .replace("&#39;","'")
    .replace("&apos;","'")
    .replace("&nbsp;"," ")
    .replace(Regex("""&#x([0-9a-fA-F]+);""")){m->m.groupValues[1].toIntOrNull(16)?.toChar()?.toString()?:""}
    .replace(Regex("""&#(\d+);""")){m->m.groupValues[1].toIntOrNull()?.toChar()?.toString()?:""}
    .replace(Regex("""\s+""")," ")
    .trim()

internal fun looksLikeCode(line:String):Boolean{
    if(line.length<4)return true
    val low=line.lowercase()
    if(low.contains("function(") || low.contains("function (") || low.contains("window.") ||
        low.contains("document.") || low.contains("ytcfg") || low.contains("ytinitial") ||
        low.contains("=>") || low.contains("__next_data__") || low.contains("data-chunk") ||
        low.startsWith("var ") || low.startsWith("const ") || low.startsWith("let ") ||
        low.startsWith("try{") || low.startsWith("try {") || low.startsWith("/*") ||
        low.startsWith("{") && low.endsWith("}"))return true
    val codeChars=line.count {it in "{};[]=|<>"}
    return codeChars>=6 && codeChars*10>=line.length
}

internal fun stripTagBlocks(raw:String,tag:String):String{
    val low=raw.lowercase()
    val openToken="<$tag"
    val closeToken="</$tag>"
    val sb=StringBuilder(raw.length)
    var i=0
    while(i<raw.length){
        val start=low.indexOf(openToken,i)
        if(start<0){
            sb.append(raw,i,raw.length)
            break
        }
        val afterTag=start+openToken.length
        val validBoundary=afterTag<raw.length && (raw[afterTag].isWhitespace() || raw[afterTag]=='>' || raw[afterTag]=='/')
        if(!validBoundary){
            sb.append(raw,i,afterTag)
            i=afterTag
            continue
        }
        sb.append(raw,i,start).append(' ')
        val end=low.indexOf(closeToken,afterTag)
        if(end<0)break // unclosed trailing tag — drop rest so code never leaks
        i=end+closeToken.length
    }
    return sb.toString()
}

internal fun stripHtmlComments(raw:String):String{
    val sb=StringBuilder(raw.length)
    var i=0
    while(i<raw.length){
        val start=raw.indexOf("<!--",i)
        if(start<0){sb.append(raw,i,raw.length);break}
        sb.append(raw,i,start).append(' ')
        val end=raw.indexOf("-->",start+4)
        if(end<0)break
        i=end+3
    }
    return sb.toString()
}

internal fun extractCleanHtmlText(raw:String):String{
    var s=stripHtmlComments(raw)
    for(tag in listOf("script","style","noscript","svg","head","template","iframe","nav","footer")){
        s=stripTagBlocks(s,tag)
    }
    s=s.replace(Regex("""(?is)</?(?:p|div|li|h[1-6]|br|tr|section|article|blockquote|dd|dt)[^>]*>"""),"\n")
        .replace(Regex("""(?is)<[^>]+>""")," ")
    return s.lines()
        .map(::unescapeHtml)
        .filter {it.length>=12 && !looksLikeCode(it)}
        .distinct()
        .take(60)
        .joinToString("\n")
}

internal fun extractMetaRefresh(raw:String):String?{
    val tag=Regex("""(?is)<meta\b[^>]*http-equiv\s*=\s*["']?refresh["']?[^>]*>""").find(raw)?.value?:return null
    val content=Regex("""(?is)content\s*=\s*["']([^"']+)["']""").find(tag)?.groupValues?.get(1)?:return null
    return Regex("""(?i)url\s*=\s*['"]?([^'">\s]+)""").find(content)?.groupValues?.get(1)?.trim()?.takeIf {it.isNotBlank()}
}

internal fun extractPrice(raw:String):String?{
    val metaAmt=extractMetaContent(raw,"product:price:amount")?:extractMetaContent(raw,"og:price:amount")
    val metaCur=extractMetaContent(raw,"product:price:currency")?:extractMetaContent(raw,"og:price:currency")
    if(!metaAmt.isNullOrBlank()){
        val sym=when(metaCur?.uppercase()){"INR"->"₹";"USD"->"$";"EUR"->"€";"GBP"->"£";null->"";else->"$metaCur "}
        return "$sym${metaAmt.trim()}"
    }
    val amzWhole=Regex("""class\s*=\s*["'][^"']*a-price-whole[^"']*["'][^>]*>\s*([0-9][0-9,]{0,12})""").find(raw)?.groupValues?.get(1)
    if(!amzWhole.isNullOrBlank()){
        val sym=if(raw.contains("INR") || raw.contains("₹") || raw.contains("amazon.in",true))"₹" else ""
        return "$sym${amzWhole.trimEnd('.')}"
    }
    val jsonAmt=Regex(""""priceAmount"\s*:\s*([0-9]+(?:\.[0-9]{1,2})?)""").find(raw)?.groupValues?.get(1)
    if(!jsonAmt.isNullOrBlank()){
        val cur=extractJsonStringField(raw,"currencyCode")
        val sym=when(cur?.uppercase()){"INR"->"₹";"USD"->"$";"EUR"->"€";"GBP"->"£";else->""}
        return "$sym$jsonAmt"
    }
    return null
}

internal fun cleanSiteTitle(rawTitle:String,host:String):String{
    var t=unescapeHtml(rawTitle)
    // Remove leading/trailing generic site branding when a real product/article title is present
    val brand=host.removePrefix("www.").removePrefix("m.").substringBefore('.')
    if(brand.length>=3){
        t=t.replace(Regex("""(?i)\s*[:|\-–—]\s*${Regex.escape(brand)}(?:\.[a-z.]+)?\s*$"""),"").trim()
    }
    return t
}

internal fun resolveImageUrl(candidate:String?,baseUrl:String):String{
    val clean=unescapeHtml(candidate.orEmpty()).trim()
    if(clean.isBlank() || clean.startsWith("data:",true) || clean.startsWith("blob:",true))return ""
    val resolved=runCatching {URL(URL(baseUrl),clean).toString()}.getOrDefault("")
    if(resolved.isBlank())return ""
    val https=if(resolved.startsWith("http://"))"https://"+resolved.removePrefix("http://") else resolved
    val low=https.lowercase()
    if(!low.startsWith("https://"))return ""
    if(low.endsWith(".svg") || low.contains("1x1") || low.contains("pixel.") || low.contains("spacer.") || low.contains("transparent.gif"))return ""
    return https
}

internal fun extractImageUrl(raw:String,baseUrl:String):String{
    val metaKeys=listOf("og:image:secure_url","og:image:url","og:image","twitter:image:src","twitter:image","image")
    for(key in metaKeys){
        val found=resolveImageUrl(extractMetaContent(raw,key),baseUrl)
        if(found.isNotBlank())return found
    }
    val linkSrc=Regex("""(?is)<link\b[^>]*\brel\s*=\s*["']image_src["'][^>]*\bhref\s*=\s*["']([^"']+)["']""").find(raw)?.groupValues?.get(1)
        ?:Regex("""(?is)<link\b[^>]*\bhref\s*=\s*["']([^"']+)["'][^>]*\brel\s*=\s*["']image_src["']""").find(raw)?.groupValues?.get(1)
    resolveImageUrl(linkSrc,baseUrl).takeIf {it.isNotBlank()}?.let {return it}
    // JSON-LD image (string, array, or ImageObject)
    val ldMatches=Regex("""(?is)<script[^>]+type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""").findAll(raw)
    for(m in ldMatches){
        val payload=m.groupValues[1].trim()
        val candidate=runCatching {
            fun fromObj(o:JSONObject):String{
                val img=o.opt("image")?:return ""
                return when(img){
                    is String->img
                    is JSONObject->img.optString("url").ifBlank {img.optString("contentUrl")}
                    is org.json.JSONArray->if(img.length()==0)"" else when(val first=img.opt(0)){
                        is String->first
                        is JSONObject->first.optString("url").ifBlank {first.optString("contentUrl")}
                        else->""
                    }
                    else->""
                }
            }
            if(payload.startsWith("[")){
                val arr=org.json.JSONArray(payload)
                (0 until minOf(arr.length(),4)).firstNotNullOfOrNull {arr.optJSONObject(it)?.let(::fromObj)?.takeIf {s->s.isNotBlank()}}.orEmpty()
            }else{
                val obj=JSONObject(payload)
                fromObj(obj).ifBlank {
                    val g=obj.optJSONArray("@graph")?:return@runCatching ""
                    (0 until minOf(g.length(),5)).firstNotNullOfOrNull {g.optJSONObject(it)?.let(::fromObj)?.takeIf {s->s.isNotBlank()}}.orEmpty()
                }
            }
        }.getOrDefault("")
        resolveImageUrl(candidate,baseUrl).takeIf {it.isNotBlank()}?.let {return it}
        val ldFallback=Regex(""""image"\s*:\s*(?:\[\s*)?(?:\{[^{}]*"url"\s*:\s*)?"((?:\\/|[^"\\]){6,600})"""").find(payload)?.groupValues?.get(1)
        resolveImageUrl(ldFallback?.replace("\\/","/"),baseUrl).takeIf {it.isNotBlank()}?.let {return it}
    }
    // Amazon product image fallbacks (mobile landingImageUrl, #landingImage, a-dynamic-image, hiRes JSON)
    val amzMobileLanding=Regex(""""landingImageUrl"\s*:\s*"(https?:(?:\\/|[^"\\])+)"""").find(raw)?.groupValues?.get(1)
    if(!amzMobileLanding.isNullOrBlank()){
        val upgraded=amzMobileLanding.replace("\\/","/").replace(Regex("""\._[A-Za-z0-9_,]+_\."""),"._AC_UF1000,1000_QL80_.")
        resolveImageUrl(upgraded,baseUrl).takeIf {it.isNotBlank()}?.let {return it}
    }
    val amzTag=Regex("""(?is)<img\b[^>]*\b(?:id\s*=\s*["'](?:landingImage|imgBlkFront|main-image)["']|class\s*=\s*["'][^"']*a-dynamic-image[^"']*["'])[^>]*>""").find(raw)?.value.orEmpty()
    if(amzTag.isNotBlank()){
        val hires=Regex("""(?is)\bdata-old-hires\s*=\s*["']([^"']+)["']""").find(amzTag)?.groupValues?.get(1)
        resolveImageUrl(hires,baseUrl).takeIf {it.isNotBlank()}?.let {return it}
        val dyn=Regex("""(?is)\bdata-a-dynamic-image\s*=\s*["']([^"']+)["']""").find(amzTag)?.groupValues?.get(1)
        if(!dyn.isNullOrBlank()){
            val firstDyn=Regex("""https?://[^"'\\,\s}]+""").find(unescapeHtml(dyn))?.value
            resolveImageUrl(firstDyn,baseUrl).takeIf {it.isNotBlank()}?.let {return it}
        }
        val src=Regex("""(?is)\bsrc\s*=\s*["']([^"']+)["']""").find(amzTag)?.groupValues?.get(1)
        if(!src.isNullOrBlank()){
            val upgraded=src.replace(Regex("""\._[A-Za-z0-9_,]+_\."""),"._AC_UF1000,1000_QL80_.")
            resolveImageUrl(upgraded,baseUrl).takeIf {it.isNotBlank()}?.let {return it}
        }
    }
    if(baseUrl.contains("amazon.",true)){
        val mediaHit=Regex("""https://m\.media-amazon\.com/images/I/[A-Za-z0-9+._%-]+\.(?:jpg|jpeg|png|webp)""",RegexOption.IGNORE_CASE).findAll(raw)
            .map {it.value}
            .firstOrNull {u->
                !u.contains("play-button",true) && !u.contains("_SS40_",true) &&
                    !u.contains("_SL75_",true) && !u.contains("_SX38_",true) && !u.contains("_SS100_",true)
            }
        resolveImageUrl(mediaHit,baseUrl).takeIf {it.isNotBlank()}?.let {return it}
    }
    val jsonHiRes=Regex(""""hiRes"\s*:\s*"(https?:(?:\\/|[^"\\])+)"""").find(raw)?.groupValues?.get(1)
    resolveImageUrl(jsonHiRes?.replace("\\/","/"),baseUrl).takeIf {it.isNotBlank()}?.let {return it}
    val jsonLarge=Regex(""""large"\s*:\s*"(https?:(?:\\/|[^"\\])+\.(?:jpg|jpeg|png|webp)(?:\\/|[^"\\])*)"""",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
    resolveImageUrl(jsonLarge?.replace("\\/","/"),baseUrl).takeIf {it.isNotBlank()}?.let {return it}
    return ""
}

fun Context.downloadLinkImage(imageUrl:String,fileBaseName:String):String{
    val start=resolveImageUrl(imageUrl,imageUrl).takeIf {it.isNotBlank()}?:return ""
    val outFile=savedFile("${fileBaseName}_thumb.jpg")
    return runCatching {
        var current=start
        var bytes:ByteArray?=null
        repeat(4){
            val target=if(current.startsWith("http://"))"https://"+current.removePrefix("http://") else current
            val conn=(URL(target).openConnection() as HttpURLConnection).apply {
                connectTimeout=7000
                readTimeout=9000
                instanceFollowRedirects=false
                setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
                setRequestProperty("Accept","image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            }
            try{
                val code=conn.responseCode
                if(code in listOf(301,302,303,307,308)){
                    val loc=conn.getHeaderField("Location")?:return ""
                    current=URL(URL(target),loc).toString()
                    return@repeat
                }
                if(code !in 200..299)return ""
                val type=conn.contentType.orEmpty()
                if(type.isNotBlank() && !type.contains("image",true) && !type.contains("octet-stream",true))return ""
                conn.inputStream.use {stream->
                    val baos=java.io.ByteArrayOutputStream()
                    val buf=ByteArray(8192)
                    var total=0
                    while(total<4*1024*1024){
                        val n=stream.read(buf)
                        if(n<0)break
                        baos.write(buf,0,n)
                        total+=n
                    }
                    bytes=baos.toByteArray()
                }
            }finally{conn.disconnect()}
            if(bytes!=null)return@repeat
        }
        val data=bytes?.takeIf {it.size>1024}?:return ""
        val bounds=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true}
        android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,bounds)
        if(bounds.outWidth<80 || bounds.outHeight<80)return ""
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>960)sample*=2
        val bmp=android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,android.graphics.BitmapFactory.Options().apply {inSampleSize=sample})?:return ""
        try{
            outFile.outputStream().use {fos->bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG,86,fos)}
        }finally{bmp.recycle()}
        outFile.name
    }.onFailure {
        runCatching {android.util.Log.w("NeuroNest","downloadLinkImage failed for $imageUrl: $it")}
        outFile.delete()
    }.getOrDefault("")
}

internal fun extractMetaContent(raw:String,name:String):String?{
    val esc=Regex.escape(name)
    return Regex("""(?is)<meta\b[^>]*\b(?:name|property|itemprop)\s*=\s*["']$esc["'][^>]*\bcontent\s*=\s*["']([^"']*)["']""").find(raw)?.groupValues?.get(1)
        ?:Regex("""(?is)<meta\b[^>]*\bcontent\s*=\s*["']([^"']*)["'][^>]*\b(?:name|property|itemprop)\s*=\s*["']$esc["']""").find(raw)?.groupValues?.get(1)
}

internal fun extractJsonStringField(raw:String,key:String):String?{
    val m=Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\]){4,2000})"""").find(raw)?:return null
    val s=m.groupValues[1]
        .replace(Regex("""\\u([0-9a-fA-F]{4})""")){it.groupValues[1].toInt(16).toChar().toString()}
        .replace("\\n","\n")
        .replace("\\r"," ")
        .replace("\\t"," ")
        .replace("\\\"","\"")
        .replace("\\/","/")
        .replace("\\\\","\\")
    return s.replace(Regex("""\s+""")," ").trim().takeIf {it.isNotBlank()}
}

internal fun cleanSiteDesc(rawDesc:String,host:String):String{
    var d=unescapeHtml(rawDesc)
        .replace(Regex("""^\s*[·•|:\-–—]+\s*"""),"")
        .trim()
    val brand=host.removePrefix("www.").removePrefix("m.").substringBefore('.')
    if(brand.length>=3){
        d=d.replace(Regex("""(?i)\s*[:|\-–—]\s*${Regex.escape(brand)}(?:\.[a-z.]+)?(?:\s*[:|\-–—].*)?$"""),"").trim()
    }
    return d
}

internal fun isGenericSiteTitle(title:String,host:String):Boolean{
    val t=title.trim().lowercase()
    val h=host.removePrefix("www.").removePrefix("m.").substringBefore('.').lowercase()
    return t.isBlank() || t==h || t==host.lowercase() ||
        t in setOf("youtube","x","twitter","instagram","facebook","reddit","spotify","vimeo","tiktok") ||
        t.contains("product summary presents") ||
        t.startsWith("skip to ") ||
        t.contains("key product information") ||
        t.contains("keyboard shortcuts") ||
        t=="accessibility" || t=="menu" || t=="navigation"
}

internal fun isGenericSiteDesc(desc:String):Boolean{
    val d=desc.trim().lowercase()
    return d.isBlank() ||
        d.startsWith("share your videos with friends") ||
        d.startsWith("enjoy the videos and music you love") ||
        d.startsWith("log in to") ||
        d.startsWith("sign in to") ||
        d.startsWith("enable javascript") ||
        d.startsWith("javascript is disabled")
}

internal fun extractYoutubeId(url:String):String?{
    return Regex("""(?:youtu\.be/|youtube\.com/(?:watch\?.*?v=|shorts/|embed/|live/))([A-Za-z0-9_-]{11})""").find(url)?.groupValues?.get(1)
}

internal fun smartInputStream(raw:InputStream):InputStream{
    val buf=BufferedInputStream(raw,4096)
    buf.mark(2)
    val b1=buf.read()
    val b2=buf.read()
    buf.reset()
    return if(b1==0x1f && b2==0x8b)GZIPInputStream(buf) else buf
}

internal fun canonicalCleanUrl(url:String):String{
    // Strip tracking/share query noise from Amazon product URLs and similar links
    val amz=Regex("""(https?://(?:www\.)?amazon\.[a-z.]+/(?:[^/?]+/)?(?:dp|gp/product)/[A-Z0-9]{10})(?:[/?].*)?$""",RegexOption.IGNORE_CASE).find(url)
    if(amz!=null)return amz.groupValues[1]
    return url.substringBefore('#').let {base->
        val qIdx=base.indexOf('?')
        if(qIdx<0)base else {
            val path=base.substring(0,qIdx)
            val kept=base.substring(qIdx+1).split('&').filterNot {p->
                val k=p.substringBefore('=').lowercase()
                k.startsWith("utm_") || k in setOf("ref","ref_","social_share","si","fbclid","gclid","tag","channelid","lv","plpredirect")
            }
            if(kept.isEmpty())path else "$path?${kept.joinToString("&")}"
        }
    }
}

private fun isChallengePage(title:String,body:String):Boolean{
    val t=title.lowercase()
    val b=body.lowercase().take(2000)
    return t.contains("robot check") || t.contains("captcha") || t.contains("just a moment") ||
        t.contains("attention required") || t.contains("access denied") ||
        b.contains("validatecaptcha") || b.contains("enter the characters you see below") ||
        b.contains("verify you are human")
}

private fun Context.fetchLinkViaWebView(targetUrl:String):LinkInfo?{
    val latch=CountDownLatch(1)
    val result=AtomicReference<LinkInfo?>(null)
    val webRef=AtomicReference<WebView?>(null)
    val main=Handler(Looper.getMainLooper())
    val extractorJs="""
        (function(){
          function m(n){
            var el=document.querySelector('meta[property="'+n+'"],meta[name="'+n+'"],meta[itemprop="'+n+'"]');
            return el?el.getAttribute('content')||'':'';
          }
          function clean(s){return (s||'').replace(/\s+/g,' ').trim();}
          function badTitle(s){
            var l=(s||'').toLowerCase();
            return !l || l.indexOf('product summary')>=0 || l.indexOf('skip to ')===0 || l.indexOf('key product information')>=0 || l.indexOf('keyboard shortcuts')>=0;
          }
          var pt=document.querySelector('#productTitle');
          var h1s=Array.from(document.querySelectorAll('h1'));
          var goodH1=h1s.map(function(x){return clean(x.innerText);}).find(function(t){return t.length>3 && !badTitle(t);})||'';
          var title=[pt?clean(pt.innerText):'',clean(m('og:title')),clean(m('twitter:title')),clean(document.title),goodH1].find(function(t){return t && !badTitle(t);})||'';
          var priceEl=document.querySelector('.a-price .a-offscreen,.a-price-whole,[itemprop="price"]');
          var price=priceEl?clean(priceEl.innerText||priceEl.getAttribute('content')||''):'';
          var p=Array.from(document.querySelectorAll('p')).map(function(x){return clean(x.innerText);}).filter(function(t){return t.length>30;}).slice(0,3).join(' ');
          var img='';
          var ogImg=m('og:image:secure_url')||m('og:image')||m('twitter:image:src')||m('twitter:image');
          if(ogImg && ogImg.indexOf('http')===0){img=ogImg;}
          if(!img){
            var ml=document.querySelector('script[data-a-state*="mobile-landing-image-data"]');
            if(ml){
              var mm=(ml.textContent||'').match(/"landingImageUrl"\s*:\s*"([^"]+)"/);
              if(mm && mm[1]){img=mm[1].replace(/\\\//g,'/');}
            }
          }
          if(!img){
            var li=document.querySelector('#landingImage,#imgBlkFront,img.a-dynamic-image,img[itemprop="image"]');
            if(li){img=li.getAttribute('data-old-hires')||li.currentSrc||li.getAttribute('src')||'';}
          }
          if(!img){
            var imgs=Array.from(document.querySelectorAll('img'));
            for(var i=0;i<imgs.length;i++){
              var im=imgs[i];
              var s=im.currentSrc||im.getAttribute('src')||'';
              var w=im.naturalWidth||parseInt(im.getAttribute('width')||'0',10)||0;
              var h=im.naturalHeight||parseInt(im.getAttribute('height')||'0',10)||0;
              var sl=s.toLowerCase();
              if(s.indexOf('http')===0 && w>=180 && h>=120 && sl.indexOf('.svg')<0 && sl.indexOf('sprite')<0 && sl.indexOf('logo')<0){img=s;break;}
            }
          }
          return JSON.stringify({
            title:title,
            desc:clean(m('og:description')||m('twitter:description')||m('description')||p||''),
            price:price,
            image:img,
            body:(document.body?document.body.innerText:'').slice(0,2500)
          });
        })();
    """.trimIndent()
    main.post {
        runCatching {
            val wv=WebView(applicationContext)
            webRef.set(wv)
            wv.settings.apply {
                javaScriptEnabled=true
                domStorageEnabled=true
                loadsImagesAutomatically=false
                blockNetworkImage=true
                userAgentString="Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            }
            var done=false
            fun finish(info:LinkInfo?){
                if(done)return
                done=true
                result.set(info)
                latch.countDown()
            }
            wv.webViewClient=object:WebViewClient(){
                override fun onPageFinished(view:WebView?,url:String?){
                    if(done || view==null)return
                    main.postDelayed({
                        if(done)return@postDelayed
                        runCatching {
                            view.evaluateJavascript(extractorJs){rawJson->
                                val parsed=runCatching {
                                    val unquoted=if(rawJson!=null && rawJson.startsWith("\""))org.json.JSONTokener(rawJson).nextValue().toString() else rawJson.orEmpty()
                                    JSONObject(unquoted)
                                }.getOrNull()
                                if(parsed==null){finish(null);return@evaluateJavascript}
                                val t=unescapeHtml(parsed.optString("title"))
                                val d=parsed.optString("desc")
                                val b=parsed.optString("body")
                                val p=parsed.optString("price").replace(Regex("""\s+"""),"").trim().trimEnd('.')
                                val host=runCatching {Uri.parse(url?:targetUrl).host.orEmpty().removePrefix("www.").removePrefix("m.")}.getOrDefault("")
                                if(isChallengePage(t,b)){
                                    android.util.Log.w("NeuroNest","WebView hit verification/challenge page for $targetUrl")
                                    finish(null)
                                    return@evaluateJavascript
                                }
                                val cleanT=cleanSiteTitle(t,host)
                                if(cleanT.isBlank() || (isGenericSiteTitle(cleanT,host) && d.isBlank())){
                                    finish(null)
                                    return@evaluateJavascript
                                }
                                val cleanD=cleanSiteDesc(d,host).takeUnless(::isGenericSiteDesc).orEmpty()
                                val priceStr=Regex("""^(?:₹|\$|€|£)?\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?$""").find(p)?.value?.let {num->
                                    val sym=if(host.endsWith(".in") && num.firstOrNull()?.isDigit()==true)"₹" else ""
                                    "$sym$num".replace(Regex("""\.00$"""),"")
                                }.orEmpty()
                                val finalTitle=if(isGenericSiteTitle(cleanT,host) && cleanD.isNotBlank())cleanD.substringBefore('|').trim().take(90) else cleanT.take(120)
                                val summary=cleanD.ifBlank {finalTitle}.take(320)
                                val rawImg=parsed.optString("image").let {u->
                                    if(host.contains("amazon.",true))u.replace(Regex("""\._[A-Za-z0-9_,]+_\."""),"._AC_UF1000,1000_QL80_.") else u
                                }
                                val imgUrl=resolveImageUrl(rawImg,url?:targetUrl)
                                val details=listOfNotNull(finalTitle,priceStr.takeIf {it.isNotBlank()}?.let {"Price: $it"},cleanD.takeIf {it.isNotBlank()}).joinToString("\n").take(3000)
                                finish(LinkInfo(finalTitle,summary,details,true,priceStr,imgUrl))
                            }
                        }.onFailure {finish(null)}
                    },900)
                }
            }
            wv.loadUrl(targetUrl)
        }.onFailure {
            android.util.Log.w("NeuroNest","WebView init failed: $it")
            latch.countDown()
        }
    }
    runCatching {latch.await(11,TimeUnit.SECONDS)}
    main.post {
        runCatching {
            webRef.get()?.apply {stopLoading();destroy()}
        }
    }
    return result.get()
}

fun Context.describeLink(url:Uri,kind:String):LinkInfo{
    val urlStr=url.toString().let {if(it.startsWith("http://"))"https://"+it.removePrefix("http://") else it}
    val host=url.host.orEmpty().removePrefix("www.").removePrefix("m.")
    val fallbackTitle=host.ifBlank {"Saved link"}
    val fallbackSummary=url.pathSegments.takeLast(2).joinToString(" · ").replace('-',' ').replace('_',' ').take(160).ifBlank {"Saved link from $fallbackTitle"}
    fun fetchUrl(
        startUrl:String,
        maxBytes:Int=700000,
        accept:String="text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        userAgent:String="Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    ):Triple<String,String,String>{
        var current=startUrl
        val cookies=linkedMapOf<String,String>()
        repeat(8){
            val target=if(current.startsWith("http://"))"https://"+current.removePrefix("http://") else current
            val conn=(URL(target).openConnection() as HttpURLConnection).apply {
                connectTimeout=7000
                readTimeout=9000
                instanceFollowRedirects=false
                setRequestProperty("User-Agent",userAgent)
                setRequestProperty("Accept",accept)
                setRequestProperty("Accept-Language","en-IN,en-US;q=0.9,en;q=0.8")
                setRequestProperty("Upgrade-Insecure-Requests","1")
                setRequestProperty("Sec-Fetch-Dest","document")
                setRequestProperty("Sec-Fetch-Mode","navigate")
                setRequestProperty("Sec-Fetch-Site","none")
                setRequestProperty("Sec-Fetch-User","?1")
                setRequestProperty("Cache-Control","no-cache")
                if(cookies.isNotEmpty())setRequestProperty("Cookie",cookies.entries.joinToString("; "){"${it.key}=${it.value}"})
            }
            try{
                conn.headerFields?.entries?.filter {it.key?.equals("Set-Cookie",true)==true}?.flatMap {it.value}?.forEach {rawCookie->
                    val pair=rawCookie.substringBefore(';').trim()
                    val eq=pair.indexOf('=')
                    if(eq>0)cookies[pair.substring(0,eq).trim()]=pair.substring(eq+1).trim()
                }
                val code=conn.responseCode
                if(code in listOf(301,302,303,307,308)){
                    val loc=conn.getHeaderField("Location")?:return Triple("","",target)
                    current=URL(URL(target),loc).toString()
                    return@repeat
                }
                if(code !in 200..299){
                    runCatching {android.util.Log.w("NeuroNest","fetchUrl HTTP $code for $target")}
                    return Triple("","",target)
                }
                val type=conn.contentType.orEmpty()
                val stream=smartInputStream(conn.inputStream)
                val charset=Regex("""charset\s*=\s*["']?([A-Za-z0-9._-]+)""",RegexOption.IGNORE_CASE).find(type)?.groupValues?.get(1)?:"UTF-8"
                val body=runCatching {stream.bufferedReader(java.nio.charset.Charset.forName(charset))}
                    .getOrElse {stream.bufferedReader()}.use {reader->
                    val buf=CharArray(4096)
                    val sb=StringBuilder()
                    while(sb.length<maxBytes){
                        val n=reader.read(buf)
                        if(n<0)break
                        sb.append(buf,0,n)
                    }
                    sb.toString()
                }
                if(type.contains("html",true) && body.length<8000){
                    val refresh=extractMetaRefresh(body)
                    if(refresh!=null){
                        current=URL(URL(target),refresh).toString()
                        return@repeat
                    }
                }
                return Triple(body,type,target)
            }finally{conn.disconnect()}
        }
        return Triple("","",current)
    }
    fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
    // 1. Structured API / oEmbed fast paths for JS-heavy sites (YouTube, Wikipedia, GitHub, Spotify, Vimeo, TikTok)
    val ytId=if(host.contains("youtube") || host=="youtu.be")extractYoutubeId(urlStr) else null
    if(ytId!=null){
        val canonical="https://www.youtube.com/watch?v=$ytId"
        val (oeRaw,_,_)=runCatching {fetchUrl("https://www.youtube.com/oembed?url=${enc(canonical)}&format=json",60000,"application/json")}.getOrDefault(Triple("","",""))
        val oeJson=runCatching {JSONObject(oeRaw)}.getOrNull()
        val oeTitle=oeJson?.optString("title")?.takeIf {it.isNotBlank()}
        val oeAuthor=oeJson?.optString("author_name")?.takeIf {it.isNotBlank()}
        // Also pull real video description / duration from watch page metadata if available (strictly without JS leak)
        val (watchRaw,_,_)=runCatching {fetchUrl(canonical,900000)}.getOrDefault(Triple("","",""))
        val shortDesc=if(watchRaw.isNotBlank())extractJsonStringField(watchRaw,"shortDescription")?:extractMetaContent(watchRaw,"description")?.let(::unescapeHtml) else null
        val cleanDesc=shortDesc?.takeUnless(::isGenericSiteDesc)
        val durationSec=if(watchRaw.isNotBlank())Regex(""""lengthSeconds"\s*:\s*"(\d+)"""").find(watchRaw)?.groupValues?.get(1)?.toIntOrNull() else null
        val duration=durationSec?.let {if(it>=3600)"${it/3600}h ${(it%3600)/60}m" else "${it/60}:${(it%60).toString().padStart(2,'0')}"}
        if(oeTitle!=null || cleanDesc!=null){
            val title=(oeTitle?:extractMetaContent(watchRaw,"og:title")?.let(::unescapeHtml)?:fallbackTitle).take(120)
            val header=listOfNotNull(oeAuthor?.let {"YouTube · $it"},duration).joinToString(" · ")
            val summary=listOfNotNull(header.takeIf {it.isNotBlank()},cleanDesc?.take(280)).joinToString("\n").ifBlank {title}.take(380)
            val details=listOfNotNull(title,oeAuthor?.let {"Channel: $it"},duration?.let {"Duration: $it"},cleanDesc,canonical).joinToString("\n").take(3000)
            val thumb=oeJson?.optString("thumbnail_url")?.takeIf {it.isNotBlank()}?:"https://i.ytimg.com/vi/$ytId/hqdefault.jpg"
            return LinkInfo(title,summary,details,true,imageUrl=thumb)
        }
    }
    if(host.endsWith("wikipedia.org") && "/wiki/" in url.path.orEmpty()){
        val slug=url.path.orEmpty().substringAfter("/wiki/").substringBefore('#')
        val (wpRaw,_,_)=runCatching {fetchUrl("https://$host/api/rest_v1/page/summary/$slug",120000,"application/json")}.getOrDefault(Triple("","",""))
        val wp=runCatching {JSONObject(wpRaw)}.getOrNull()
        val wpTitle=wp?.optString("title")?.takeIf {it.isNotBlank()}
        val wpExtract=wp?.optString("extract")?.takeIf {it.isNotBlank()}
        if(wpTitle!=null && wpExtract!=null){
            val thumb=wp.optJSONObject("originalimage")?.optString("source")?.takeIf {it.isNotBlank()}
                ?:wp.optJSONObject("thumbnail")?.optString("source").orEmpty()
            return LinkInfo(wpTitle.take(120),wpExtract.take(360),"$wpTitle\n$wpExtract\n$urlStr".take(3000),true,imageUrl=thumb)
        }
    }
    if(host=="github.com" && url.pathSegments.size>=2){
        val owner=url.pathSegments[0];val repo=url.pathSegments[1].removeSuffix(".git")
        val (ghRaw,_,_)=runCatching {fetchUrl("https://api.github.com/repos/$owner/$repo",80000,"application/vnd.github+json")}.getOrDefault(Triple("","",""))
        val gh=runCatching {JSONObject(ghRaw)}.getOrNull()
        if(gh!=null && gh.has("full_name")){
            val name=gh.optString("full_name")
            val desc=gh.optString("description").takeIf {it.isNotBlank() && it!="null"}
            val lang=gh.optString("language").takeIf {it.isNotBlank() && it!="null"}
            val stars=gh.optInt("stargazers_count",0)
            val meta=listOfNotNull(lang,if(stars>0)"★ $stars" else null).joinToString(" · ")
            val summary=listOfNotNull(meta.takeIf {it.isNotBlank()},desc).joinToString(" · ").ifBlank {"GitHub repository"}
            return LinkInfo(name.take(120),summary.take(360),"$name\n$meta\n${desc.orEmpty()}\n$urlStr".take(3000),true,imageUrl="https://opengraph.githubassets.com/1/$owner/$repo")
        }
    }
    val oembedEndpoint=when{
        host.contains("vimeo.com")->"https://vimeo.com/api/oembed.json?url=${enc(urlStr)}"
        host.contains("spotify.com")->"https://open.spotify.com/oembed?url=${enc(urlStr)}"
        host.contains("tiktok.com")->"https://www.tiktok.com/oembed?url=${enc(urlStr)}"
        else->null
    }
    if(oembedEndpoint!=null){
        val (oeRaw,_,_)=runCatching {fetchUrl(oembedEndpoint,60000,"application/json")}.getOrDefault(Triple("","",""))
        val oe=runCatching {JSONObject(oeRaw)}.getOrNull()
        val oeTitle=oe?.optString("title")?.takeIf {it.isNotBlank()}
        val oeAuthor=oe?.optString("author_name")?.takeIf {it.isNotBlank()}
        val oeProvider=oe?.optString("provider_name")?.takeIf {it.isNotBlank()}
        if(oeTitle!=null){
            val summary=listOfNotNull(oeProvider,oeAuthor,oeTitle).distinct().joinToString(" · ")
            val thumb=oe.optString("thumbnail_url").orEmpty()
            return LinkInfo(oeTitle.take(120),summary.take(360),"$oeTitle\n${oeAuthor.orEmpty()}\n$urlStr".take(3000),true,imageUrl=thumb)
        }
    }
    if(host.contains("reddit.com") && "/comments/" in url.path.orEmpty()){
        val jsonUrl=urlStr.substringBefore('?').trimEnd('/')+".json"
        val (rdRaw,_,_)=runCatching {fetchUrl(jsonUrl,120000,"application/json","NeuroNest/1.7 (Android)")}.getOrDefault(Triple("","",""))
        val post=runCatching {
            org.json.JSONArray(rdRaw).optJSONObject(0)?.optJSONObject("data")?.optJSONArray("children")?.optJSONObject(0)?.optJSONObject("data")
        }.getOrNull()
        val rdTitle=post?.optString("title")?.takeIf {it.isNotBlank()}
        if(rdTitle!=null){
            val sub=post.optString("subreddit_name_prefixed").takeIf {it.isNotBlank()}
            val self=post.optString("selftext").takeIf {it.isNotBlank()}?.take(280)
            val previewImg=resolveImageUrl(
                post.optJSONObject("preview")?.optJSONArray("images")?.optJSONObject(0)?.optJSONObject("source")?.optString("url")
                    ?:post.optString("thumbnail").takeIf {it.startsWith("http")},
                urlStr
            )
            val summary=listOfNotNull(sub,self).joinToString("\n").ifBlank {"Reddit post"}
            return LinkInfo(rdTitle.take(120),summary.take(360),"$rdTitle\n${sub.orEmpty()}\n${self.orEmpty()}\n$urlStr".take(3000),true,imageUrl=previewImg)
        }
    }
    // 2. General HTML / text page fetch with hardened script stripping + link-preview UA fallback
    fun parseHtmlPage(raw:String,contentType:String,finalUrl:String):LinkInfo?{
        if(raw.isBlank())return null
        if(!contentType.contains("html",true) && raw.trimStart().firstOrNull()!='<'){
            val (aiTitle,aiSummary)=aiDescribeText(kind,fallbackTitle,raw.take(4000))
            return LinkInfo(aiTitle.ifBlank {fallbackTitle},aiSummary.ifBlank {fallbackSummary},raw.take(3000),true)
        }
        val finalHost=runCatching {Uri.parse(finalUrl).host.orEmpty().removePrefix("www.").removePrefix("m.")}.getOrDefault(host)
        val site=unescapeHtml(extractMetaContent(raw,"og:site_name").orEmpty())
        val rawPageTitle=extractMetaContent(raw,"og:title")
            ?:extractMetaContent(raw,"twitter:title")
            ?:extractMetaContent(raw,"name")
            ?:Regex("""(?is)<title[^>]*>(.*?)</title>""").find(raw)?.groupValues?.get(1).orEmpty()
        val cleanedTitle=cleanSiteTitle(rawPageTitle,finalHost)
        val pageTitle=cleanedTitle.takeUnless {isGenericSiteTitle(it,finalHost)}?:fallbackTitle
        val metaDesc=cleanSiteDesc(
            extractMetaContent(raw,"og:description")
                ?:extractMetaContent(raw,"twitter:description")
                ?:extractMetaContent(raw,"description").orEmpty(),
            finalHost
        ).takeUnless(::isGenericSiteDesc).orEmpty()
        val price=extractPrice(raw).orEmpty().replace(Regex("""\s+"""),"").trim().trimEnd('.')
        fun ldText(j:JSONObject)=listOfNotNull(
            j.optString("headline").takeIf {it.isNotBlank()},
            j.optString("name").takeIf {it.isNotBlank()},
            j.optString("description").takeIf {it.isNotBlank() && !isGenericSiteDesc(it)},
            j.optJSONObject("offers")?.let {off->
                val p=off.optString("price").takeIf {it.isNotBlank()}
                val c=off.optString("priceCurrency").takeIf {it.isNotBlank()}
                p?.let {"Price: ${c.orEmpty()} $it".trim()}
            },
            j.optString("startDate").takeIf {it.isNotBlank()}?.let {"Date: $it"},
            j.optJSONObject("location")?.optString("name")?.takeIf {it.isNotBlank()}?.let {"Location: $it"}
        ).joinToString("\n")
        val jsonLd=Regex("""(?is)<script[^>]+type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""").findAll(raw).mapNotNull {m->
            val payload=m.groupValues[1].trim()
            runCatching {
                if(payload.startsWith("[")){
                    val arr=org.json.JSONArray(payload)
                    (0 until minOf(arr.length(),5)).mapNotNull {arr.optJSONObject(it)?.let(::ldText)}.filter {it.isNotBlank()}.joinToString("\n")
                }else{
                    val obj=JSONObject(payload)
                    val graph=obj.optJSONArray("@graph")
                    if(graph!=null)(0 until minOf(graph.length(),5)).mapNotNull {graph.optJSONObject(it)?.let(::ldText)}.filter {it.isNotBlank()}.joinToString("\n")
                    else ldText(obj)
                }
            }.getOrNull()
        }.filter {it.isNotBlank()}.joinToString("\n")
        val visible=extractCleanHtmlText(raw)
        val combined=listOfNotNull(
            site.takeIf {it.isNotBlank() && !isGenericSiteTitle(it,finalHost)}?.let {"Source: $it"},
            price.takeIf {it.isNotBlank()}?.let {"Price: $it"},
            metaDesc.takeIf {it.isNotBlank()},
            jsonLd.takeIf {it.isNotBlank()},
            visible.takeIf {it.isNotBlank()}
        ).joinToString("\n")
        val hasRealTitle=!isGenericSiteTitle(pageTitle,finalHost) && pageTitle!=fallbackTitle
        if(!hasRealTitle && metaDesc.isBlank() && jsonLd.isBlank())return null
        val (_,aiSummary)=if(metaDesc.length<20)aiDescribeText(kind,pageTitle,combined) else (pageTitle to "")
        val cleanAiSummary=aiSummary.takeUnless {looksLikeCode(it) || isGenericSiteDesc(it)}.orEmpty()
        val bodySummary=when{
            metaDesc.length>=12->metaDesc
            cleanAiSummary.isNotBlank()->cleanAiSummary
            jsonLd.isNotBlank()->jsonLd
            visible.isNotBlank()->visible
            else->fallbackSummary
        }.take(320)
        val imgUrl=extractImageUrl(raw,finalUrl)
        return LinkInfo(pageTitle.take(120),bodySummary,combined.ifBlank {pageTitle}.take(3000),true,price,imgUrl)
    }
    val desktopUa="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    val (raw,contentType,finalUrl)=runCatching {fetchUrl(urlStr)}.onFailure {runCatching {android.util.Log.w("NeuroNest","fetchUrl error: $it")}}.getOrDefault(Triple("","",urlStr))
    parseHtmlPage(raw,contentType,finalUrl)?.let {return it}
    // Retry resolved canonical URL (stripped of share/tracking params) with desktop Chrome UA
    val cleanUrl=canonicalCleanUrl(finalUrl.ifBlank {urlStr})
    val (deskRaw,deskType,deskUrl)=runCatching {fetchUrl(cleanUrl,700000,"text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",desktopUa)}.onFailure {runCatching {android.util.Log.w("NeuroNest","fetchUrl desktop error: $it")}}.getOrDefault(Triple("","",cleanUrl))
    parseHtmlPage(deskRaw,deskType,deskUrl)?.let {return it}
    // Fallback: load in Android's real WebView engine for JS-rendered SPAs (aborts on any verification/CAPTCHA page)
    runCatching {fetchLinkViaWebView(cleanUrl)}.getOrNull()?.let {return it}
    val bestHost=runCatching {Uri.parse(deskUrl.ifBlank {finalUrl.ifBlank {urlStr}}).host.orEmpty().removePrefix("www.")}.getOrDefault(fallbackTitle).ifBlank {fallbackTitle}
    val bestPath=runCatching {Uri.parse(deskUrl.ifBlank {finalUrl.ifBlank {urlStr}}).pathSegments.filter {it.length>1 && it!="dp" && it!="clp" && it!="d"}.takeLast(2).joinToString(" · ").replace('-',' ').replace('_',' ')}.getOrDefault("")
    return LinkInfo(bestHost,bestPath.ifBlank {fallbackSummary}.take(160),cleanUrl,ok=false)
}
fun Context.describe(uri:Uri,kind:String):Saved{
    val mime=contentResolver.getType(uri).orEmpty()
    val name=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {if(it.moveToFirst())it.getString(0) else null}?:"Saved item"
    val ext=name.substringAfterLast('.').lowercase()
    val image=mime.startsWith("image/") || ext in setOf("jpg","jpeg","png","webp","heic","bmp")
    val text=runCatching {
        if(image)photoText(uri) else extractBlocks(uri,name,"",{}) .take(3).joinToString("\n"){it.body}
    }.getOrDefault("")
    val tags=if(image)runCatching {
        val opts=ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build()
        val labeler=ImageLabeling.getClient(opts)
        val noisy=setOf("flesh","nail","finger","thumb","skin","wrist","arm","font","material property","rectangle","square")
        try {
            val input=runCatching {InputImage.fromFilePath(this,uri)}.getOrElse {InputImage.fromBitmap(scaledImage(uri),0)}
            val labels=Tasks.await(labeler.process(input)).sortedByDescending {it.confidence}
            val clean=labels.filter {it.text.lowercase() !in noisy}.take(3)
            (clean.ifEmpty {labels.take(2)}).joinToString(", "){it.text}
        } finally {labeler.close()}
    }.getOrDefault("") else ""
    val visualFallback=if(image && text.isBlank() && tags.isBlank())runCatching {
        val bmp=scaledImage(uri)
        try {
            val orient=when {bmp.width>bmp.height*1.1->"Landscape";bmp.height>bmp.width*1.1->"Portrait";else->"Square"}
            var sum=0L;var n=0
            val stepX=(bmp.width/16).coerceAtLeast(1)
            val stepY=(bmp.height/16).coerceAtLeast(1)
            for(y in 0 until bmp.height step stepY)for(x in 0 until bmp.width step stepX){
                val p=bmp.getPixel(x,y)
                sum+=((p shr 16 and 0xff)+(p shr 8 and 0xff)+(p and 0xff))/3
                n++
            }
            val luma=if(n>0)(sum/n).toInt() else 128
            val tone=when {luma<65->"low-light";luma>185->"bright";else->"balanced-light"}
            "$orient image (${bmp.width}×${bmp.height}, $tone)"
        } finally {bmp.recycle()}
    }.getOrDefault("") else ""
    val (title,summary)=aiDescribeText(kind,name,text,tags.ifBlank {visualFallback},image)
    val meta=if(kind==TICKETS)parseTicketInfo(text,name).toJson() else ""
    return Saved(kind,title=title,summary=summary,details=text.take(4000),meta=meta)
}
fun Context.copyItem(uri:Uri,item:Saved):Saved{
    val ext=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {if(it.moveToFirst())it.getString(0) else null}.orEmpty().substringAfterLast('.',"").lowercase().takeIf {it.matches(Regex("[a-z0-9]{1,10}"))}?:android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(uri))?:"bin"
    val file=savedFile(item.id+"."+ext)
    try {
        checkNotNull(contentResolver.openInputStream(uri)).use {stream->
            file.outputStream().use {out->
                val b=ByteArray(65536)
                var size=0L
                while(true){
                    val n=stream.read(b)
                    if(n<0)break
                    size+=n
                    require(size<=150L*1024*1024)
                    out.write(b,0,n)
                }
            }
        }
        return item.copy(file=file.name)
    }catch(e:Exception){file.delete();throw e}
}
private const val CHANNEL="reminders"
fun Context.channel():NotificationManager=getSystemService(NotificationManager::class.java).apply {
    createNotificationChannel(NotificationChannel(CHANNEL,"Reminders",NotificationManager.IMPORTANCE_HIGH))
}
fun Context.alarm(item:Saved){
    val pi=PendingIntent.getBroadcast(this,0,Intent(this,ReminderReceiver::class.java).setData(Uri.parse("spotlight://reminder/"+item.id)),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val alarms=getSystemService(AlarmManager::class.java)
    if(item.done){alarms.cancel(pi);channel().cancel(item.id,1);return}
    if(Build.VERSION.SDK_INT<31 || alarms.canScheduleExactAlarms()){
        try {alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,item.due,pi);return}catch(_:SecurityException){}
    }
    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,item.due,pi)
}
class ReminderReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,intent:Intent){
        val active=c.savedItems().filter {it.kind==REMIND && !it.done}
        if(intent.action==AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED || intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED){
            active.filter {it.due>System.currentTimeMillis()}.forEach {c.alarm(it)}
            return
        }
        val item=active.find {it.id==intent.data?.lastPathSegment}?:return
        if(Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val rMeta=ReminderMeta.fromJson(item.meta)
        val fallbackTap=PendingIntent.getActivity(c,item.id.hashCode(),Intent(c,MainActivity::class.java).putExtra("section",REMIND),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val actionIntent=if(rMeta.hasAction){
            if(AutoSendService.isEnabled(c)){
                AutoSendService.arm(c,rMeta,120_000L)
            }
            buildReminderActionIntent(rMeta,item.title)?.takeIf {it.resolveActivity(c.packageManager)!=null}
                ?:buildReminderActionUri(rMeta.actionApp,rMeta.recipient,rMeta.message,item.title)?.let {Intent(Intent.ACTION_VIEW,Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)}
        }else null
        val actionPi=actionIntent?.let {
            PendingIntent.getActivity(c,item.id.hashCode()+7,it,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val bodyText=when{
            rMeta.hasAction->"Tap to open ${actionAppLabel(rMeta.actionApp)} for ${rMeta.recipientName.ifBlank {rMeta.recipient}}: ${rMeta.message}"
            rMeta.extra.isNotBlank()->rMeta.extra
            item.summary.isNotBlank()->item.summary
            else->"Reminder"
        }
        val builder=Notification.Builder(c,CHANNEL)
            .setSmallIcon(R.drawable.mark)
            .setContentTitle(item.title)
            .setContentText(bodyText)
            .setStyle(Notification.BigTextStyle().bigText(bodyText))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(actionPi?:fallbackTap)
            .setAutoCancel(true)
        if(actionPi!=null){
            val label="Send on ${actionAppLabel(rMeta.actionApp)}"
            builder.addAction(Notification.Action.Builder(null,label,actionPi).build())
            builder.setFullScreenIntent(actionPi,true)
        }
        c.channel().notify(item.id,1,builder.build())
        val nextDue=nextOccurrence(item.due,rMeta.repeat)
        if(nextDue!=null){
            c.saveItem(item.copy(due=nextDue,done=false))
        }
    }
}
