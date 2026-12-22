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

class Library(val ctx:Context):SQLiteOpenHelper(ctx,"local.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE VIRTUAL TABLE catalog USING fts4(source,uri,title,description,stamp,words,tokenize=unicode61)")
    }
    override fun onUpgrade(db:SQLiteDatabase,a:Int,b:Int) {}
    val queue=Executors.newSingleThreadExecutor()
    val version=AtomicInteger()
    var status by mutableStateOf(ctx.prefs.getString("status","Ready")!!)
    var revision by mutableIntStateOf(0)
    private val main=Handler(Looper.getMainLooper())
    fun update(clear:Boolean=false,done:()->Unit={}) {
        val ticket=version.incrementAndGet()
        val paused=ctx.prefs.getBoolean("pause",false)
        status=if(clear)"Clearing…" else if(paused)"Paused" else "Updating…"
        queue.execute {
            var message="Paused"
            try {
                val db=writableDatabase
                if(clear){
                    Models.clear()
                    db.execSQL("DELETE FROM catalog")
                    db.execSQL("VACUUM")
                    message="Index cleared"
                } else if(!paused && ticket==version.get()) message=scan(db,ticket)
            } catch(e:Exception){message="Update failed · try rebuilding"}
            main.post {
                if(ticket==version.get()){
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
        fun save(source:String,uri:Uri,name:String,detail:String,stamp:String,extract:()->String={""}){
            checkActive()
            val previous=old.remove(uri.toString())
            count++
            val signature="$stamp|$name|$detail|$source"
            if(previous?.second==signature)return
            var failed=false
            val extra=runCatching { extract() }.getOrElse { failed=true; missed++; "" }
            checkActive()
            db.execSQL("INSERT OR REPLACE INTO catalog(rowid,source,uri,title,description,stamp,words) VALUES(?,?,?,?,?,?,?)",
                arrayOf<Any?>(previous?.first,source,uri.toString(),name.take(400),detail.take(200),if(failed)"" else signature,"$name $detail $extra".folded()))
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
            media.forEach { (kind,base)->
                provider(if(Build.VERSION.SDK_INT>=33)kind else "Media",base,arrayOf("_id","_display_name","date_modified","_size","width","height").let { if(kind=="Photos")it else it.copyOfRange(0,4) }){
                    val uri=ContentUris.withAppendedId(base,it.getLong(0))
                    val recognize=kind=="Photos" && reader!=null && it.getLong(3) in 1..15000000 && it.getLong(4)*it.getLong(5) in 1..16000000
                    save("Media",uri,it.getString(1)?:return@provider,kind,"${it.getLong(2)}:$recognize"){
                        if(recognize)Tasks.await(reader!!.process(InputImage.fromFilePath(ctx,uri))).text.take(8000) else ""
                    }
                }
            }
            if(allFiles()){
                val files=MediaStore.Files.getContentUri("external")
                runCatching {
                    resolver.query(files,arrayOf("_id","_display_name","relative_path","date_modified","mime_type"),"media_type=0 AND mime_type IS NOT NULL",null,null)?.use {
                        while(it.moveToNext()){
                            checkActive()
                            val title=it.getString(1)?:continue
                            val path=it.getString(2).orEmpty()
                            if(path.startsWith("Android/data/") || path.startsWith("Android/obb/"))continue
                            val file=ContentUris.withAppendedId(files,it.getLong(0))
                            save("Files",file,title,path,it.getString(3).orEmpty()){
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
            old.values.forEach { db.delete("catalog","rowid=?",arrayOf(it.first.toString())) }
        } finally {reader?.close()}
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
        val matches=tokens.joinToString("") { args+=it; " AND instr(words,?)>0" }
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
