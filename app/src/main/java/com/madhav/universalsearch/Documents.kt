package com.madhav.universalsearch

import android.content.*
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.MediaStore
import android.util.Xml
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import org.xmlpull.v1.XmlPullParser
import java.util.zip.ZipInputStream

data class Finding(val file:String,val uri:Uri,val where:String,val proof:Evidence,val linked:Finding?=null)
data class Report(val checked:Int=0,val skipped:Int=0,val answers:List<Finding> = emptyList(),val running:Boolean=true,val note:String="")
private val formats=setOf("txt","csv","tsv","md","docx","xlsx","pdf","jpg","jpeg","png","webp")
private val pictures=setOf("jpg","jpeg","png","webp")

data class Block(val section:String,val first:Int,val header:String,val body:String)

internal fun Context.extractBlocks(uri:Uri,title:String,photoText:String,active:()->Unit):List<Block>{
    val ext=title.substringAfterLast('.').lowercase()
    if(ext !in formats)return emptyList()
    val engine=lazy {TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)}
    val task=kotlin.coroutines.EmptyCoroutineContext
    val blocks=mutableListOf<Block>()
    var label=""
    var line=0
    var header=""
    val rows=mutableListOf<String>()
    var bytes=0
    fun flush(){
        if(rows.isNotEmpty()){
            blocks+=Block(label,line-rows.size+1,header,rows.joinToString("\n"))
            rows.clear()
        }
    }
    fun section(name:String){if(line>=24 && rows.size==4)rows.clear();flush();label=name;line=0;header=""}
    fun row(value:String){
        active()
        if(line==0 && (ext in listOf("xlsx","csv","tsv") || value.contains('\t')))header=value.take(512)
        line++
        bytes+=value.length
        require(line<=150000 && bytes<=8000000)
        rows.add(value.take(4096))
        if(rows.size>=24){
            val tail=rows.takeLast(4)
            flush()
            rows.addAll(tail)
        }
    }
    try{
                when(ext){
                    "pdf"->checkNotNull(contentResolver.openFileDescriptor(uri,"r")).use { fd->
                        PdfRenderer(fd).use { pdf->
                            for(page in 0 until minOf(pdf.pageCount,30)){
                                active()
                                section("Page "+(page+1))
                                pdf.openPage(page).use { p->
                                    if(android.os.Build.VERSION.SDK_INT>=35){
                                        val text=runCatching {p.textContents.joinToString("\n"){it.text}}.getOrDefault("")
                                        if(text.count{it.isLetterOrDigit()}>15 && text.count {it=='\uFFFD'}<3){
                                            text.lineSequence().forEach(::row)
                                            return@use
                                        }
                                    }
                                    label+=" · OCR"
                                    val scale=1800f/maxOf(p.width,p.height)
                                    val bitmap=Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                                    try{
                                        bitmap.eraseColor(Color.WHITE)
                                        p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        engine.value.readPage(bitmap).forEach(::row)
                                    } finally {bitmap.recycle()}
                                }
                            }
                            
                        }
                    }
                    in pictures->{section("Image · OCR");photoText.lineSequence().forEach(::row)}
                    "docx","xlsx"->office(contentResolver,uri,ext=="xlsx",::section,::row,task)
                    else->checkNotNull(contentResolver.openInputStream(uri)).bufferedReader().use { input->
                        val chars=CharArray(8192)
                        val line=StringBuilder()
                        var size=0
                        while(true){
                            active()
                            val n=input.read(chars)
                            if(n<0)break
                            size+=n
                            require(size<=8000000)
                            for(i in 0 until n)if(chars[i]=='\n'){row(line.toString());line.clear()}
                            else if(line.length<=4096)line.append(chars[i])
                        }
                        if(line.isNotEmpty())row(line.toString())
                    }
                }
        if(line>=24 && rows.size==4)rows.clear()
        flush()
        return blocks
    }finally{if(engine.isInitialized())engine.value.close()}
}

internal fun ftsPrefixOrExact(token:String):String{
    val v=token.folded().filter {it.isLetterOrDigit()}
    if(v.isBlank())return ""
    val ops=setOf("and","or","not","near")
    return if(v.length>=4 && v.endsWith("s") && !v.endsWith("ss") && v.dropLast(1) !in ops)"${v.dropLast(1)}*"
        else if(v in ops)"\"$v\""
        else if(v.length>=4)"$v*"
        else "\"$v\""
}
internal fun ftsToken(t:String)=when{
    t in institutionTerms->"(\"college\" OR \"university\" OR \"institute\" OR \"school\")"
    else->ftsPrefixOrExact(t)
}
internal fun filenameIdCandidate(fileName:String):String?{
    val base=fileName.substringBeforeLast('.')
    if(base.matches(Regex("""(?i)^(?:img|dsc|pxl|screenshot|vid|mvimg|wa|snap)[-_ ].*""")))return null
    return Regex("""(?<!\d)(\d{6,14})(?!\d)""").findAll(base)
        .map {it.groupValues[1]}
        .firstOrNull {id->
            !(id.length==8 && (id.startsWith("19") || id.startsWith("20")) && id.substring(4,6).toIntOrNull() in 1..12 && id.substring(6,8).toIntOrNull() in 1..31) &&
                !id.startsWith("202") || id.length>=10
        }
}

suspend fun Context.lookup(query:DocumentQuery,progress:(Report)->Unit)=withContext(Dispatchers.IO){
    val meaning=Meaning(query)
    val found=mutableListOf<Finding>()
    val db=Library.get(this@lookup).readableDatabase
    val broad=allFiles()
    val trees=folders.map {it.toString()+"/"}
    val photos=prefs.getBoolean("ocr",false) && allowed(if(android.os.Build.VERSION.SDK_INT>=33)"Photos" else "Media")
    val seen=hashSetOf<Long>()
    var partial=false
    val expectsId=query.roll!=null || query.tokens.any {it in setOf("registration","roll","enrollment","id")}
    fun canRead(path:String,title:String):Boolean{
        val ext=title.substringAfterLast('.').lowercase()
        return if(path.startsWith("content://media/")){
            if(ext in pictures){
                photos && checkSelfPermission(sources.getValue(if(android.os.Build.VERSION.SDK_INT>=33)"Photos" else "Media"))==android.content.pm.PackageManager.PERMISSION_GRANTED
            }else broad
        }else trees.any {path.startsWith(it)}
    }
    fun processRow(c:android.database.Cursor,semanticOnly:Boolean){
        if(!seen.add(c.getLong(0)))return
        val path=c.getString(1)
        val title=c.getString(2)
        if(!canRead(path,title))return
        val ext=title.substringAfterLast('.').lowercase()
        val uri=Uri.parse(path)
        val location=c.getString(3)
        val first=c.getInt(4)
        val header=c.getString(5)
        val matcher=DocumentMatcher(query,title)
        var seedCount=0
        val seeded=first>1 && header.isNotBlank()
        if(seeded){matcher.read(header);seedCount=1}
        else if(first>1){
            runCatching {
                db.rawQuery("SELECT body FROM passages WHERE src=? ORDER BY rowid ASC LIMIT 1",arrayOf(path)).use { headRow->
                    if(headRow.moveToFirst())headRow.getString(0).lineSequence().take(6).forEach {
                        matcher.read(it)
                        seedCount++
                    }
                }
            }
        }
        fun ref(n:Int)=when {location.isBlank()->"Line "+n;ext=="xlsx"->location+" · row "+n;else->location}
        val bodyText=c.getString(6)
        bodyText.split('\n').forEach { value->
            if(value.isBlank()){matcher.read("");return@forEach}
            if(!semanticOnly){
                val proof=matcher.read(value)
                if(proof!=null && found.size<60){
                    val adjustedLine=(first+proof.line-1-seedCount).coerceAtLeast(1)
                    found+=Finding(title,uri,ref(adjustedLine),proof)
                }
            }
        }
        if(expectsId && found.none {it.uri==uri && it.proof.answer.isNotBlank()}){
            val fileId=filenameIdCandidate(title)
            val combinedTerms=terms(title.substringBeforeLast('.')+" "+bodyText)
            val hasPerson=query.roll?.let {person->
                val alt=if(person.length>=4 && person.endsWith("s") && !person.endsWith("ss"))listOf(person,person.dropLast(1)) else listOf(person)
                alt.any {combinedTerms.contains(it)}
            }?:termsMatchAll(combinedTerms,query.tokens.filterNot {it in institutionTerms || it in setOf("registration","roll","number","id","enrollment")}.toSet())
            val needsInst=query.tokens.any {it in institutionTerms}
            val hasInst=!needsInst || combinedTerms.any {it in institutionHints}
            if(fileId!=null && hasPerson && hasInst && found.size<60){
                val snippet=bodyText.lines().map {it.trim()}.filter {it.isNotBlank()}.take(3).joinToString("  ·  ").take(260)
                found+=Finding(title,uri,"Filename · ${ref(first)}",Evidence(fileId,snippet.ifBlank {title},first,title+"\n"+snippet,"Possible registration / ID (from filename)"))
            }
        }
        if(found.none {it.proof.answer.isNotBlank()}){
            val blockContext=("File: $title\n"+(if(header.isNotBlank())header+"\n" else "")+bodyText).take(900)
            meaning.add(uri,title,ref(first),first,blockContext)
        }
    }
    fun collect(match:String?,limit:Int,semanticOnly:Boolean=false){
        val clause=if(match==null)"" else "WHERE body MATCH ?"
        runCatching {
            db.rawQuery("SELECT rowid,src,title,section,firstline,heading,body FROM passages $clause ORDER BY rowid DESC LIMIT $limit",match?.let {arrayOf(it)}).use { c->
                while(c.moveToNext()){
                    processRow(c,semanticOnly)
                    if(found.size>=60)break
                }
                if(c.count>=limit)partial=true
            }
        }
    }
    fun collectBySrc(src:String,limit:Int=20){
        runCatching {
            db.rawQuery("SELECT rowid,src,title,section,firstline,heading,body FROM passages WHERE src=? ORDER BY rowid ASC LIMIT $limit",arrayOf(src)).use { c->
                while(c.moveToNext()){
                    processRow(c,false)
                    if(found.size>=60)break
                }
            }
        }
    }
    fun expression(s:String)=Regex("""[\p{L}\p{N}]+""").findAll(s).map {ftsPrefixOrExact(it.value)}.filter {it.isNotBlank()}.take(8).joinToString(" ")
    val liveContacts=lookupContacts(query)
    val liveCalendar=lookupCalendar(query)
    found+=liveContacts
    found+=liveCalendar
    val skipDocs=(liveContacts.isNotEmpty() && (isPhoneQuery(query) || isEmailQuery(query)))
    val target=query.roll?.let(::expression)
    val terms=query.tokens.map(::ftsToken).filter{it.isNotBlank()}.take(8)
    val coreTerms=query.tokens.filterNot {it in institutionTerms}.map(::ftsToken).filter{it.isNotBlank()}.take(8)
    if(!skipDocs){
        if(!target.isNullOrBlank())collect(target,80)
        if(found.none {it.file!="Contacts" && it.file!="Calendar" && it.proof.answer.isNotBlank()} && terms.isNotEmpty()){
            collect(terms.joinToString(" "),40)
            if(found.none {it.proof.answer.isNotBlank()} && coreTerms.isNotEmpty() && coreTerms.size<terms.size){
                collect(coreTerms.joinToString(" "),40)
            }
            val noise=institutionTerms+setOf("number","details","detail","id","registration","roll","enrollment","code")
            val entityTokens=query.tokens.filterNot {it in noise}.take(3)
            if(found.none {it.proof.answer.isNotBlank()} && entityTokens.isNotEmpty()){
                val catQuery=entityTokens.map(::ftsPrefixOrExact).filter {it.isNotBlank()}.joinToString(" ")
                if(catQuery.isNotBlank())runCatching {
                    db.rawQuery("SELECT uri FROM catalog WHERE words MATCH ? LIMIT 12",arrayOf(catQuery)).use { c->
                        while(c.moveToNext() && found.size<60)collectBySrc(c.getString(0),12)
                    }
                }
            }
            if(found.none {it.proof.answer.isNotBlank()}){
                val orQuery=query.tokens.take(6).map(::ftsToken).filter {it.isNotBlank()}.joinToString(" OR ")
                if(orQuery.isNotBlank())collect(orQuery,60)
            }
            if(found.none {it.proof.answer.isNotBlank()})query.tokens.sortedByDescending{it.length}.take(4).forEach {collect(ftsToken(it),30)}
        }
    }
    val direct=found.any {it.proof.answer.isNotBlank()}
    var note=""
    val semantic=if(direct)emptyList() else try {
        progress(Report(seen.size,0,found.toList(),true,"Comparing indexed passages…"))
        collect(null,64,true)
        meaning.search(this@lookup,found)
    }catch(e:Exception){coroutineContext.ensureActive();note="Showing word matches";emptyList()}
    if((partial||meaning.limited) && note.isBlank())note="Showing a selection of indexed matches"
    Report(seen.size,0,(found+semantic).distinctBy { Triple(it.uri,it.where,it.proof.excerpt) }.sortedBy{it.proof.answer.isBlank()},false,note)
}

private fun office(resolver:ContentResolver,uri:Uri,sheet:Boolean,section:(String)->Unit,row:(String)->Unit,task:kotlin.coroutines.CoroutineContext){
    val shared=mutableListOf<String>()
    val sheets=Regex("xl/worksheets/sheet[0-9]+\\.xml")
    var remaining=24000000
    var parsed=false
    for(pass in (if(sheet)0 else 1)..1){
        ZipInputStream(checkNotNull(resolver.openInputStream(uri))).use { zip->
            val buffer=ByteArray(8192)
            var entries=0
            while(true){
                val entry=zip.nextEntry?:break
                require(++entries<=3000)
                val read=if(!sheet)entry.name=="word/document.xml" else if(pass==0)entry.name=="xl/sharedStrings.xml" else sheets.matches(entry.name)
                val data=if(read)java.io.ByteArrayOutputStream() else null
                while(true){
                    task.ensureActive()
                    val n=zip.read(buffer)
                    if(n<0)break
                    remaining-=n
                    require(remaining>=0)
                    data?.write(buffer,0,n)
                }
                if(data==null)continue
                if(pass==1)parsed=true
                val label=entry.name.substringAfterLast('/').substringBefore('.')
                if(sheet && pass==1)section(label)
                val parser=Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
                parser.setInput(data.toByteArray().inputStream(),null)
                val text=StringBuilder()
                val cells=mutableListOf<String>()
                var type=""
                var table=false
                var lastRow=0
                while(parser.nextToken()!=XmlPullParser.END_DOCUMENT){
                    task.ensureActive()
                    require(parser.eventType!=XmlPullParser.DOCDECL)
                    if(parser.eventType==XmlPullParser.START_TAG)when(parser.name){
                        "row"->{
                            val actual=parser.getAttributeValue(null,"r")?.toIntOrNull()?:lastRow+1
                            require(actual in (lastRow+1)..150000)
                            repeat(actual-lastRow-1){row("")}
                            lastRow=actual
                        }
                        "tr"->table=true
                        "c"->{
                            type=parser.getAttributeValue(null,"t").orEmpty()
                            val ref=parser.getAttributeValue(null,"r").orEmpty().takeWhile {it in 'A'..'Z'}
                            val col=ref.fold(0){a,c->a*26+(c-'A'+1)}
                            require(col in 0..1024)
                            while(cells.size<col-1)cells.add("")
                        }
                        "t","v"->if(text.length<4096)text.append(parser.nextText().take(4096))
                        "tab"->text.append('\t')
                    }
                    if(parser.eventType==XmlPullParser.END_TAG)when(parser.name){
                        "si"->{require(shared.size<150000);shared.add(text.toString());text.clear()}
                        "c","tc"->{
                            cells.add(if(type=="s")shared[text.toString().toInt()] else text.toString())
                            text.clear()
                        }
                        "tr","row"->{row(cells.joinToString("\t"));cells.clear();table=false}
                        "p"->if(!table){row(text.toString());text.clear()}
                    }
                }
            }
        }
    }
    require(parsed)
}
