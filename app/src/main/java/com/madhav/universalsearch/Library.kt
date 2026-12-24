package com.madhav.universalsearch

import android.app.job.*
import android.content.*
import android.database.sqlite.*
import android.net.Uri
import android.os.*
import android.provider.*
import android.provider.DocumentsContract.Document as Doc
import androidx.compose.runtime.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.text.Normalizer
import java.util.Locale

val Context.prefs get()=getSharedPreferences("sources",0)
val Context.folders get()=contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }
fun String.folded()=Normalizer.normalize(lowercase(Locale.ROOT),Normalizer.Form.NFD).replace(Regex("\\p{M}+"),"").replace(Regex("\\s+")," ").trim()
data class Hit(val title:String,val kind:String,val intent:Intent,val detail:String=kind)
fun view(uri:Uri)=Intent(Intent.ACTION_VIEW,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
val sources=buildMap {
    put("People","android.permission.READ_CONTACTS")
    put("Calendar","android.permission.READ_CALENDAR")
    if(Build.VERSION.SDK_INT>=33){
        put("Photos","android.permission.READ_MEDIA_IMAGES")
        put("Videos","android.permission.READ_MEDIA_VIDEO")
        put("Audio","android.permission.READ_MEDIA_AUDIO")
    } else put("Media","android.permission.READ_EXTERNAL_STORAGE")
}
fun Context.granted(key:String)=checkSelfPermission(sources.getValue(key))==android.content.pm.PackageManager.PERMISSION_GRANTED ||
    (Build.VERSION.SDK_INT>=34 && (key=="Photos" || key=="Videos") && checkSelfPermission(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)==android.content.pm.PackageManager.PERMISSION_GRANTED && prefs.getBoolean("asked$key",false))
fun Context.allowed(key:String)=granted(key) && prefs.getBoolean(key,true)
fun allFiles()=Build.VERSION.SDK_INT>=30 && Environment.isExternalStorageManager()
val media=mapOf("Photos" to MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"Videos" to MediaStore.Video.Media.EXTERNAL_CONTENT_URI,"Audio" to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
val controls=mapOf("Wi-Fi" to Settings.ACTION_WIFI_SETTINGS,"Bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,"Display" to Settings.ACTION_DISPLAY_SETTINGS,"Sound" to Settings.ACTION_SOUND_SETTINGS,"Battery saver" to Settings.ACTION_BATTERY_SAVER_SETTINGS,"Location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,"Security" to Settings.ACTION_SECURITY_SETTINGS,"Airplane mode" to Settings.ACTION_AIRPLANE_MODE_SETTINGS,"Accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS,"Notifications" to if(Build.VERSION.SDK_INT>=33)Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS else Settings.ACTION_SETTINGS)

class Library(val ctx:Context):SQLiteOpenHelper(ctx,"local.db",null,2) {
    init {setWriteAheadLoggingEnabled(true)}
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE VIRTUAL TABLE catalog USING fts4(source,uri,title,description,stamp,words,tokenize=unicode61)")
        install(db)
    }
    private fun install(db:SQLiteDatabase){
        db.execSQL("CREATE VIRTUAL TABLE passages USING fts4(src,title,section,firstline,heading,body,notindexed=src,notindexed=section,notindexed=firstline,notindexed=title,notindexed=heading,tokenize=unicode61)")
        db.execSQL("CREATE TABLE blocks(src TEXT PRIMARY KEY,lo INTEGER,hi INTEGER)")
    }
    override fun onUpgrade(db:SQLiteDatabase,a:Int,b:Int){if(a<2)install(db)}
    private fun removeBlocks(db:SQLiteDatabase,path:String){
        db.rawQuery("SELECT lo,hi FROM blocks WHERE src=?",arrayOf(path)).use { c->
            if(c.moveToFirst())db.execSQL("DELETE FROM passages WHERE rowid BETWEEN ? AND ?",arrayOf(c.getLong(0),c.getLong(1)))
        }
        db.delete("blocks","src=?",arrayOf(path))
    }
    val queue=Executors.newSingleThreadExecutor()
    val version=AtomicInteger()
    var status by mutableStateOf(ctx.prefs.getString("status","Ready")!!)
    var revision by mutableIntStateOf(0)
    private val main=Handler(Looper.getMainLooper())
    private var lastScan=0L
    private var lastAccess=""
    private fun checkpoint():String?{
        if(Build.VERSION.SDK_INT<30)return null
        return runCatching{
            val volumes=MediaStore.getExternalVolumeNames(ctx).sorted().joinToString { volume->
                volume+":"+MediaStore.getVersion(ctx,volume)+":"+MediaStore.getGeneration(ctx,volume)
            }
            "v17|$volumes|"+sources.keys.filter {ctx.allowed(it)}+"|"+allFiles()+"|"+ctx.folders+"|"+ctx.prefs.getBoolean("ocr",false)
        }.getOrNull()
    }
    init {
        if(status.startsWith("Updating") || status=="Ready"){
            val count=runCatching {
                readableDatabase.rawQuery("SELECT COUNT(*) FROM catalog",null).use { if(it.moveToFirst())it.getInt(0) else 0 }
            }.getOrDefault(0)
            if(count>0)status="$count indexed"
        }
    }
    fun refreshIfNeeded(){
        val access=sources.keys.filter{ctx.allowed(it)}.joinToString()+allFiles()+ctx.folders.toString()+ctx.prefs.getBoolean("ocr",false)
        if(lastAccess==access && (status.startsWith("Updating") || SystemClock.elapsedRealtime()-lastScan<120000))return
        lastAccess=access
        update()
    }
    fun update(clear:Boolean=false,done:()->Unit={}) {
        val ticket=version.incrementAndGet()
        val paused=ctx.prefs.getBoolean("pause",false)
        if(clear)status="Clearing…" else if(paused)status="Paused"
        queue.execute {
            var message="Paused"
            try {
                val db=writableDatabase
                if(clear){
                    ctx.prefs.edit().remove("checkpoint").apply()
                    db.execSQL("DELETE FROM passages")
                    db.execSQL("DELETE FROM blocks")
                    Models.clear()
                    db.execSQL("DELETE FROM catalog")
                    db.execSQL("VACUUM")
                    message="Index cleared"
                } else if(!paused && ticket==version.get()){
                    val check=checkpoint()
                    if(!clear && check!=null && check==ctx.prefs.getString("checkpoint",null) && System.currentTimeMillis()-ctx.prefs.getLong("lastFull",0) in 0L..21600000L){
                        val cached=ctx.prefs.getString("lastComplete",null)?:status
                        main.post {if(ticket==version.get())status=cached;done()}
                        return@execute
                    }
                    main.post {if(ticket==version.get())status="Updating…"}
                    message=scan(db,ticket)
                    if(ticket==version.get() && check!=null && check==checkpoint()){
                        ctx.prefs.edit().putString("checkpoint",check).putLong("lastFull",System.currentTimeMillis()).putString("lastComplete",message).apply()
                    }
                }
            } catch(e:Exception){message="Update failed · try rebuilding"}
            main.post {
                if(ticket==version.get()){
                    lastScan=SystemClock.elapsedRealtime()
                    status=message
                    ctx.prefs.edit().putString("status",message).apply()
                    revision++
                }
                done()
            }
        }
    }
    private fun scan(db:SQLiteDatabase,ticket:Int):String {
        val old=hashMapOf<String,Pair<Long,String>>()
        db.rawQuery("SELECT rowid,uri,stamp FROM catalog",null).use { while(it.moveToNext())old[it.getString(1)]=it.getLong(0) to it.getString(2) }
        var count=0
        var missed=0
        val resolver=ctx.contentResolver
        val ocr=ctx.prefs.getBoolean("ocr",false)
        val reader=if(ocr)TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) else null
        fun checkActive(){ check(version.get()==ticket) }
        var lastNotify=0L
        val batch=mutableListOf<Array<Any?>>()
        val pendingBlocks=mutableListOf<Triple<Long?,Array<Any?>,List<Block>>>()
        fun flush(){
            if(batch.isEmpty() && pendingBlocks.isEmpty())return
            db.beginTransactionNonExclusive()
            try {
                if(batch.isNotEmpty()){
                    db.compileStatement("INSERT OR REPLACE INTO catalog(rowid,source,uri,title,description,stamp,words) VALUES(?,?,?,?,?,?,?)").use { stmt->
                        for(record in batch){
                            record.forEachIndexed { i,v->android.database.DatabaseUtils.bindObjectToProgram(stmt,i+1,v) }
                            stmt.executeInsert()
                        }
                    }
                    batch.clear()
                }
                if(pendingBlocks.isNotEmpty()){
                    val insPass=db.compileStatement("INSERT INTO passages(src,title,section,firstline,heading,body) VALUES(?,?,?,?,?,?)")
                    val insCat=db.compileStatement("INSERT OR REPLACE INTO catalog(rowid,source,uri,title,description,stamp,words) VALUES(?,?,?,?,?,?,?)")
                    try {
                        for((prevId,catRow,blocks) in pendingBlocks){
                            val uriStr=catRow[2] as String
                            val titleStr=catRow[3] as String
                            if(prevId!=null)removeBlocks(db,uriStr)
                            if(blocks.isNotEmpty()){
                                var lo=0L;var hi=0L
                                for(block in blocks){
                                    insPass.clearBindings()
                                    insPass.bindString(1,uriStr);insPass.bindString(2,titleStr)
                                    insPass.bindString(3,block.section);insPass.bindLong(4,block.first.toLong())
                                    insPass.bindString(5,block.header);insPass.bindString(6,block.body)
                                    hi=insPass.executeInsert()
                                    if(lo==0L)lo=hi
                                }
                                db.execSQL("INSERT OR REPLACE INTO blocks VALUES(?,?,?)",arrayOf<Any>(uriStr,lo,hi))
                            }
                            catRow.forEachIndexed { i,v->android.database.DatabaseUtils.bindObjectToProgram(insCat,i+1,v) }
                            insCat.executeInsert()
                        }
                    } finally {insPass.close();insCat.close()}
                    pendingBlocks.clear()
                }
                db.setTransactionSuccessful()
            }finally {db.endTransaction()}
        }
        fun save(source:String,uri:Uri,name:String,detail:String,stamp:String,sizeBytes:Long=0L,extract:()->String={""}){
            checkActive()
            val previous=old.remove(uri.toString())
            count++
            val revisionKey=if(source=="Media" && detail=="Photos" && ocr)"3" else "2"
            val signature="$revisionKey|$stamp|$name|$detail|$source"
            if(previous?.second==signature)return
            if(previous?.second=="failed|$signature"){missed++;return}
            var failed=false
            val extra=runCatching { extract() }.getOrElse { failed=true; missed++; "" }
            checkActive()
            val blocks=if(sizeBytes<=25000000L && ((source=="Files" && name.substringAfterLast('.').lowercase() !in setOf("png","jpg","jpeg","webp")) || (source=="Media" && detail=="Photos" && extra.isNotEmpty())))
                runCatching {ctx.extractBlocks(uri,name,extra,::checkActive)}.getOrElse {failed=true;missed++;emptyList()} else emptyList()
            checkActive()
            val catRow=arrayOf<Any?>(previous?.first,source,uri.toString(),name.take(400),detail.take(200),if(failed)"failed|$signature" else signature,"$name $detail $extra".folded())
            if(previous==null && blocks.isEmpty()){
                batch.add(catRow)
                if(batch.size>=60)flush()
                return
            }
            pendingBlocks.add(Triple(previous?.first,catRow,blocks))
            if(pendingBlocks.size>=20){
                flush()
                if(SystemClock.elapsedRealtime()-lastNotify>2000){
                    lastNotify=SystemClock.elapsedRealtime()
                    main.post {if(ticket==version.get()){status="Updating · $count";revision++}}
                }
            }
        }
        try {
            fun provider(key:String,uri:Uri,columns:Array<String>,where:String?=null,body:(android.database.Cursor)->Unit){
                if(!ctx.allowed(key))return
                runCatching {
                    checkNotNull(resolver.query(uri,columns,where,null,null)).use { while(it.moveToNext()){checkActive();body(it)} }
                }.onFailure { missed++ }
            }
            provider("People",ContactsContract.Contacts.CONTENT_URI,arrayOf("_id","display_name","lookup")){
                val label=it.getString(1)?:return@provider
                save("People",ContactsContract.Contacts.getLookupUri(it.getLong(0),it.getString(2))?:return@provider,label,"Contact","")
            }
            provider("Calendar",CalendarContract.Events.CONTENT_URI,arrayOf("_id","title","dtstart","eventLocation"),"deleted=0"){
                val date=java.text.DateFormat.getDateInstance().format(java.util.Date(it.getLong(2)))
                save("Calendar",ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI,it.getLong(0)),it.getString(1)?:return@provider,"$date "+it.getString(3).orEmpty(),"")
            }
            fun loadMedia()=media.forEach { (kind,base)->
                provider(if(Build.VERSION.SDK_INT>=33)kind else "Media",base,arrayOf("_id","_display_name","date_modified","_size","width","height").let { if(kind=="Photos")it else it.copyOfRange(0,4) }){
                    val uri=ContentUris.withAppendedId(base,it.getLong(0))
                    val recognize=kind=="Photos" && reader!=null && it.getLong(3) in 1..48000000
                    save("Media",uri,it.getString(1)?:return@provider,kind,"${it.getLong(2)}:$recognize"){
                        if(recognize)ctx.scaledImage(uri).let { bitmap->try {reader!!.readPage(bitmap).joinToString("\n").take(16000)}finally {bitmap.recycle()} } else ""
                    }
                }
            }
            if(!ocr)loadMedia()
            flush()
            if(allFiles()){
                val files=MediaStore.Files.getContentUri("external")
                runCatching {
                    resolver.query(files,arrayOf("_id","_display_name","relative_path","date_modified","mime_type","_size","generation_modified"),"media_type IN (0,6) AND mime_type IS NOT NULL",null,"date_modified DESC")?.use {
                        while(it.moveToNext()){
                            checkActive()
                            val title=it.getString(1)?:continue
                            val path=it.getString(2).orEmpty()
                            if(path.startsWith("Android/data/") || path.startsWith("Android/obb/"))continue
                            val file=ContentUris.withAppendedId(files,it.getLong(0))
                            val size=it.getLong(5)
                            save("Files",file,title,path,"${it.getLong(3)}:$size:${it.getLong(6)}",size){
                                if(it.getString(4).startsWith("text/"))resolver.openInputStream(file)?.bufferedReader()?.use { input->
                                    val buffer=CharArray(16384)
                                    String(buffer,0,input.read(buffer).coerceAtLeast(0))
                                }.orEmpty() else ""
                            }
                        }
                    }
                }.onFailure { missed++ }
            }
            for(tree in ctx.folders){
                val pending=ArrayDeque<String>()
                val visited=hashSetOf<String>()
                pending.add(DocumentsContract.getTreeDocumentId(tree))
                while(pending.isNotEmpty()){
                    checkActive()
                    val id=pending.removeFirst()
                    if(!visited.add(id))continue
                    runCatching {
                        val children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id)
                        checkNotNull(resolver.query(children,arrayOf(Doc.COLUMN_DOCUMENT_ID,Doc.COLUMN_DISPLAY_NAME,Doc.COLUMN_MIME_TYPE,Doc.COLUMN_LAST_MODIFIED,Doc.COLUMN_SIZE),null,null,null)).use {
                            while(it.moveToNext()){
                                checkActive()
                                val child=it.getString(0)?:continue
                                val type=it.getString(2).orEmpty()
                                if(type==Doc.MIME_TYPE_DIR){pending.add(child);continue}
                                val uri=DocumentsContract.buildDocumentUriUsingTree(tree,child)
                                save("Files",uri,it.getString(1)?:continue,tree.lastPathSegment.orEmpty(),"${it.getLong(3)}:${it.getLong(4)}"){
                                    if(type.startsWith("text/")) resolver.openInputStream(uri)?.bufferedReader()?.use { stream ->
                                        val chars=CharArray(16384)
                                        String(chars,0,stream.read(chars).coerceAtLeast(0))
                                    }.orEmpty() else ""
                                }
                            }
                        }
                    }.onFailure { missed++ }
                }
            }
            checkActive()
            if(ocr)loadMedia()
            flush()
            old.forEach { (path,item)->removeBlocks(db,path);db.delete("catalog","rowid=?",arrayOf(item.first.toString())) }
        } finally {runCatching {flush()};reader?.close()}
        return "$count indexed"+if(missed>0)" · $missed unavailable" else ""
    }
    fun search(query:String,tab:String,limit:Int):List<Hit>{
        val keys=sources.keys.filter { ctx.allowed(it) }.toSet()
        val broad=allFiles()
        val trees=ctx.folders.map { it.toString()+"/" }
        val tokens=query.replace("\u0000"," ").split(' ').filter { it.isNotEmpty() }
        val args=mutableListOf<String>()
        if(tab!="All")args+=tab
        val where=if(tab=="All")"1" else "source=?"
        val searchable=Regex("""[\p{L}\p{N}]+""").findAll(query).map {it.value}.take(12).toList()
        val matches=if(searchable.isNotEmpty()){
            args+=searchable.joinToString(" "){it+"*"}
            " AND words MATCH ?"
        }else tokens.joinToString("") { args+=it; " AND instr(words,?)>0" }
        val out=mutableListOf<Hit>()
        readableDatabase.rawQuery("SELECT source,uri,title,description FROM catalog WHERE $where$matches ORDER BY title COLLATE NOCASE",args.toTypedArray()).use {
            while(out.size<limit && it.moveToNext()){
                val kind=it.getString(0)
                val uri=it.getString(1)
                val detail=it.getString(3)
                if(kind=="Media" && Build.VERSION.SDK_INT>=34 && detail in listOf("Photos","Videos") && detail in keys && ctx.checkSelfPermission(sources.getValue(detail))!=android.content.pm.PackageManager.PERMISSION_GRANTED && !runCatching { ctx.contentResolver.query(Uri.parse(uri),arrayOf("_id"),null,null,null)?.use { row->row.moveToFirst() }==true }.getOrDefault(false))continue
                if(when(kind){
                    "Files"->(broad && uri.startsWith("content://media/")) || trees.any { prefix->uri.startsWith(prefix) }
                    "Media"->detail in keys || "Media" in keys
                    else->kind in keys
                })out+=Hit(it.getString(2),kind,view(Uri.parse(uri)),detail)
            }
        }
        return out
    }
    companion object {
        @Volatile private var instance:Library?=null
        @Synchronized fun get(c:Context)=instance?:Library(c.applicationContext).also { instance=it }
    }
}
class RefreshJob:JobService(){
    override fun onStartJob(p:JobParameters):Boolean {
        Library.get(this).update { jobFinished(p,false) }
        return true
    }
    override fun onStopJob(p:JobParameters):Boolean {Library.get(this).version.incrementAndGet();return true}
}
fun Context.schedule(){
    val scheduler=getSystemService(JobScheduler::class.java)
    if(prefs.getBoolean("pause",false))scheduler.cancel(42)
    else if(scheduler.getPendingJob(42)==null)scheduler.schedule(JobInfo.Builder(42,ComponentName(this,RefreshJob::class.java)).setPeriodic(3600000L).setRequiresBatteryNotLow(true).build())
}
