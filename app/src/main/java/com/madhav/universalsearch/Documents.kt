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

suspend fun Context.lookup(query:DocumentQuery,progress:(Report)->Unit)=withContext(Dispatchers.IO){
    val task=currentCoroutineContext()
    val docs=linkedMapOf<Uri,String>()
    var skipped=0
    var checked=0
    val meaning=Meaning(query)
    val found=mutableListOf<Finding>()
    fun results()=found.sortedBy { it.proof.answer.isBlank() }
    val photo=prefs.getBoolean("ocr",false)
    fun add(uri:Uri,title:String){
        val ext=title.substringAfterLast('.').lowercase()
        if(ext in formats && (photo || ext !in pictures))docs[uri]=title
    }
    if(allFiles()){
        val base=MediaStore.Files.getContentUri("external")
        try{
            checkNotNull(contentResolver.query(base,arrayOf("_id","_display_name"),if(photo)"media_type IN (0,1,6)" else "media_type IN (0,6)",null,"date_modified DESC")).use {
                while(it.moveToNext()){
                    task.ensureActive()
                    add(ContentUris.withAppendedId(base,it.getLong(0)),it.getString(1)?:continue)
                }
            }
        }catch(e:Exception){task.ensureActive();skipped++}
    }
    if(folders.isNotEmpty() || photo){
        for(kind in if(photo)listOf("Files","Media") else listOf("Files")){
            Library.get(this@lookup).search("",kind,Int.MAX_VALUE).forEach {
                val uri=it.intent.data?:return@forEach
                if(kind=="Files" && uri.authority!="media" || kind=="Media" && !allFiles())add(uri,it.title)
            }
        }
    }
    val engine=lazy {TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)}
    try {
        for((uri,title) in docs){
            task.ensureActive()
            val ext=title.substringAfterLast('.').lowercase()
            var columns=""
            var line=0
            var matcher=DocumentMatcher(query,title)
            var location=""
            fun section(label:String){line=0;columns="";matcher=DocumentMatcher(query,title);location=label}
            fun row(value:String){
                task.ensureActive()
                line++
                val ref=when {location.isBlank()->"Line "+line;ext=="xlsx"->location+" · row "+line;else->location}
                val table=ext=="xlsx" || ext=="csv" || ext=="tsv"
                if(table && columns.isBlank() && value.isNotBlank())columns=value.take(180)
                val passage=if(table && columns!=value)columns+"\n"+value else value
                meaning.add(uri,title,ref,line,passage)
                val proof=matcher.read(value)?:return
                if(found.size<100)found+=Finding(title,uri,when {location.isBlank()->"Line "+proof.line;ext=="xlsx"->location+" · row "+proof.line;else->location},proof)
                else error("Result limit")
            }
            fun recognize(image:InputImage){
                val lines=Tasks.await(engine.value.process(image)).textBlocks.flatMap { it.lines }.sortedBy { it.boundingBox?.centerY() }
                val group=mutableListOf<com.google.mlkit.vision.text.Text.Line>()
                fun flush(){
                    if(group.isEmpty())return
                    row(group.sortedBy { it.boundingBox?.left }.joinToString("\t"){it.text})
                    group.clear()
                }
                for(line in lines){
                    val first=group.firstOrNull()?.boundingBox
                    if(first!=null && (line.boundingBox?.centerY()?:0)>first.bottom)flush()
                    group+=line
                }
                flush()
            }
            try{
                when(ext){
                    "pdf"->checkNotNull(contentResolver.openFileDescriptor(uri,"r")).use { fd->
                        PdfRenderer(fd).use { pdf->
                            for(page in 0 until minOf(pdf.pageCount,60)){
                                task.ensureActive()
                                section("Page "+(page+1)+" · OCR")
                                pdf.openPage(page).use { p->
                                    val scale=2000f/maxOf(p.width,p.height)
                                    val bitmap=Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                                    try{
                                        bitmap.eraseColor(Color.WHITE)
                                        p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        recognize(InputImage.fromBitmap(bitmap,0))
                                    } finally {bitmap.recycle()}
                                }
                            }
                            if(pdf.pageCount>60)skipped++
                        }
                    }
                    in pictures->{
                        section("Image · OCR")
                        val opts=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,opts) }
                        require(opts.outWidth>0 && opts.outHeight>0 && opts.outWidth.toLong()*opts.outHeight<=16000000)
                        recognize(InputImage.fromFilePath(this@lookup,uri))
                    }
                    "docx","xlsx"->office(contentResolver,uri,ext=="xlsx",::section,::row,task)
                    else->checkNotNull(contentResolver.openInputStream(uri)).bufferedReader().use { input->
                        val chars=CharArray(8192)
                        val line=StringBuilder()
                        var size=0
                        while(true){
                            task.ensureActive()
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
                checked++
            }catch(e:Exception){task.ensureActive();skipped++}
            progress(Report(checked,skipped,results()))
            if(found.size>=100)break
        }
    } finally {if(engine.isInitialized())engine.value.close()}
    progress(Report(checked,skipped,results(),true,"Comparing passages…"))
    var note=""
    val semantic=try { meaning.search(this@lookup,found) }catch(e:Exception){
        task.ensureActive()
        note="Meaning search unavailable · showing word matches"
        emptyList()
    }
    if(meaning.limited && note.isBlank())note="Meaning search covered a sample of this library."
    Report(checked,skipped,(results()+semantic).sortedBy{it.proof.answer.isBlank()},false,note)
}

// Parse only document text and worksheet values. Never extract paths or resolve external references.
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
