package com.madhav.universalsearch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val UPDATE_REPO="madhav-manchanda/NeuroNest"
const val UPDATE_INTERVAL_DAYS=5
private const val UPDATE_CHANNEL="updates"
private const val UPDATE_JOB_ID=43
internal const val UPDATE_INTERVAL_MS=UPDATE_INTERVAL_DAYS*24L*3600_000L
internal const val UPDATE_CHECK_THROTTLE_MS=UPDATE_INTERVAL_DAYS*24L*3600_000L

internal fun shouldCheckForUpdate(lastCheckMs:Long,nowMs:Long,throttleMs:Long=UPDATE_CHECK_THROTTLE_MS):Boolean {
    if(lastCheckMs<=0L)return true
    val elapsed=nowMs-lastCheckMs
    return elapsed<0L || elapsed>=throttleMs
}

data class UpdateInfo(
    val version:String,
    val releaseUrl:String,
    val apkUrl:String="",
    val notes:String="",
    val hasUpdate:Boolean=false
){
    val downloadUrl:String get()=apkUrl.ifBlank {releaseUrl}
}

internal fun parseSemver(version:String):List<Int>{
    val clean=version.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
    return Regex("""\d+""").findAll(clean).mapNotNull {it.value.toIntOrNull()}.toList()
}

internal fun isNewerVersion(candidate:String,current:String):Boolean{
    val a=parseSemver(candidate)
    val b=parseSemver(current)
    if(a.isEmpty() || b.isEmpty())return false
    val maxLen=maxOf(a.size,b.size)
    for(i in 0 until maxLen){
        val ai=a.getOrElse(i){0}
        val bi=b.getOrElse(i){0}
        if(ai!=bi)return ai>bi
    }
    return false
}

private fun jsonStringField(raw:String,key:String):String{
    val m=Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""").find(raw)?:return ""
    return m.groupValues[1]
        .replace("\\n","\n")
        .replace("\\r","\r")
        .replace("\\t","\t")
        .replace("\\/","/")
        .replace("\\\"","\"")
        .replace("\\\\","\\")
}

internal fun parseGitHubReleaseJson(rawJson:String,currentVersion:String):UpdateInfo?{
    val parsed=runCatching {
        val j=JSONObject(rawJson)
        val tag=j.optString("tag_name").trim()
        if(tag.isBlank())return null
        val htmlUrl=j.optString("html_url").ifBlank {"https://github.com/$UPDATE_REPO/releases/latest"}
        val notes=j.optString("body").trim().take(600)
        var apkUrl=""
        val assets=j.optJSONArray("assets")
        if(assets!=null){
            for(i in 0 until assets.length()){
                val a=assets.optJSONObject(i)?:continue
                val name=a.optString("name").lowercase()
                val url=a.optString("browser_download_url")
                if(name.endsWith(".apk") && url.startsWith("https://")){
                    apkUrl=url
                    break
                }
            }
        }
        Triple(tag,htmlUrl,Pair(notes,apkUrl))
    }.getOrNull() ?: run {
        // Fallback for JVM unit tests where org.json.JSONObject is an unmocked stub.
        val tag=jsonStringField(rawJson,"tag_name").trim()
        if(tag.isBlank())return null
        val htmlUrl=jsonStringField(rawJson,"html_url").ifBlank {"https://github.com/$UPDATE_REPO/releases/latest"}
        val notes=jsonStringField(rawJson,"body").trim().take(600)
        val apkUrl=Regex(""""browser_download_url"\s*:\s*"(https://[^"]+\.apk)"""",RegexOption.IGNORE_CASE)
            .find(rawJson)?.groupValues?.get(1).orEmpty()
        Triple(tag,htmlUrl,Pair(notes,apkUrl))
    }
    val cleanVer=parsed.first.removePrefix("v").removePrefix("V")
    return UpdateInfo(
        version=cleanVer,
        releaseUrl=parsed.second,
        apkUrl=parsed.third.second,
        notes=parsed.third.first,
        hasUpdate=isNewerVersion(cleanVer,currentVersion)
    )
}

fun Context.currentVersionName():String=runCatching {
    packageManager.getPackageInfo(packageName,0).versionName.orEmpty().ifBlank {"1.0"}
}.getOrDefault("1.0")

fun Context.updateChannel():NotificationManager=getSystemService(NotificationManager::class.java).apply {
    createNotificationChannel(NotificationChannel(UPDATE_CHANNEL,"App updates",NotificationManager.IMPORTANCE_DEFAULT))
}

fun Context.notifyAppUpdate(info:UpdateInfo,force:Boolean=false){
    if(!info.hasUpdate)return
    val lastNotified=prefs.getString("notifiedUpdateVersion","").orEmpty()
    if(!force && lastNotified==info.version)return
    if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
    val openIntent=Intent(Intent.ACTION_VIEW,Uri.parse(info.downloadUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val pi=PendingIntent.getActivity(this,901,openIntent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val body=info.notes.lines().firstOrNull {it.isNotBlank()}?.take(140)
        ?:"Tap to download NeuroNest v${info.version}."
    val notif=Notification.Builder(this,UPDATE_CHANNEL)
        .setSmallIcon(R.drawable.mark)
        .setContentTitle("NeuroNest v${info.version} available")
        .setContentText(body)
        .setStyle(Notification.BigTextStyle().bigText(body))
        .setContentIntent(pi)
        .setAutoCancel(true)
        .build()
    updateChannel().notify("update",901,notif)
    prefs.edit().putString("notifiedUpdateVersion",info.version).apply()
}

fun Context.storedUpdate():UpdateInfo?{
    val ver=prefs.getString("availableUpdateVersion","").orEmpty()
    if(ver.isBlank())return null
    val has=isNewerVersion(ver,currentVersionName())
    if(!has)return null
    return UpdateInfo(
        version=ver,
        releaseUrl=prefs.getString("availableUpdateUrl","https://github.com/$UPDATE_REPO/releases/latest").orEmpty(),
        apkUrl=prefs.getString("availableUpdateApk","").orEmpty(),
        notes=prefs.getString("availableUpdateNotes","").orEmpty(),
        hasUpdate=true
    )
}

fun Context.checkForAppUpdate(notify:Boolean=true,force:Boolean=false):Result<UpdateInfo>{
    val now=System.currentTimeMillis()
    if(!force && !shouldCheckForUpdate(prefs.getLong("lastUpdateCheck",0L),now)){
        val cached=storedUpdate()
        if(cached!=null)return Result.success(cached)
        return Result.success(UpdateInfo(currentVersionName(),"https://github.com/$UPDATE_REPO/releases/latest",hasUpdate=false))
    }
    return runCatching {
        val current=currentVersionName()
        val conn=(URL("https://api.github.com/repos/$UPDATE_REPO/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout=7000
            readTimeout=8000
            setRequestProperty("Accept","application/vnd.github+json")
            setRequestProperty("User-Agent","NeuroNest/$current")
        }
        val body=try{
            val code=conn.responseCode
            if(code==404){
                prefs.edit().putLong("lastUpdateCheck",now).remove("availableUpdateVersion").apply()
                return@runCatching UpdateInfo(current,"https://github.com/$UPDATE_REPO/releases",hasUpdate=false)
            }
            check(code in 200..299){"HTTP $code"}
            conn.inputStream.bufferedReader().use {it.readText()}
        }finally{conn.disconnect()}
        val info=checkNotNull(parseGitHubReleaseJson(body,current)){"Invalid release payload"}
        prefs.edit().putLong("lastUpdateCheck",now).apply {
            if(info.hasUpdate){
                putString("availableUpdateVersion",info.version)
                putString("availableUpdateUrl",info.releaseUrl)
                putString("availableUpdateApk",info.apkUrl)
                putString("availableUpdateNotes",info.notes)
            }else{
                remove("availableUpdateVersion")
                remove("availableUpdateUrl")
                remove("availableUpdateApk")
                remove("availableUpdateNotes")
            }
        }.apply()
        if(notify && info.hasUpdate)notifyAppUpdate(info,force=false)
        info
    }
}

fun Context.scheduleUpdateCheck(){
    val scheduler=getSystemService(JobScheduler::class.java)?:return
    if(!prefs.getBoolean("autoUpdate",true)){
        scheduler.cancel(UPDATE_JOB_ID)
        prefs.edit().remove("updateJobIntervalMs").apply()
        return
    }
    val registeredInterval=prefs.getLong("updateJobIntervalMs",0L)
    if(scheduler.getPendingJob(UPDATE_JOB_ID)==null || registeredInterval!=UPDATE_INTERVAL_MS){
        val job=JobInfo.Builder(UPDATE_JOB_ID,ComponentName(this,UpdateJob::class.java))
            .setPeriodic(UPDATE_INTERVAL_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build()
        runCatching {
            scheduler.schedule(job)
            prefs.edit().putLong("updateJobIntervalMs",UPDATE_INTERVAL_MS).apply()
        }
    }
}

class UpdateJob:JobService(){
    override fun onStartJob(params:JobParameters):Boolean{
        if(!prefs.getBoolean("autoUpdate",true))return false
        Thread {
            runCatching {checkForAppUpdate(notify=true,force=false)}
            jobFinished(params,false)
        }.start()
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean=true
}
