package com.madhav.universalsearch

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AutoSendService:AccessibilityService(){
    private var lastClickAt=0L
    private var polling=false
    private val mainHandler=Handler(Looper.getMainLooper())

    override fun onAccessibilityEvent(event:AccessibilityEvent?){
        if(event==null)return
        val pkg=event.packageName?.toString().orEmpty()
        if(pkg.isBlank() || pkg==packageName || pkg=="com.android.systemui" || pkg.contains("launcher",true))return
        if(trySend(pkg))return
        // Some apps (e.g. Gmail WebView composer) finish populating body text slightly after the window event
        if(!polling && peek(this)!=null){
            polling=true
            var attempts=0
            val runner=object:Runnable{
                override fun run(){
                    if(peek(this@AutoSendService)==null || attempts>=8){
                        polling=false
                        return
                    }
                    attempts++
                    if(trySend(pkg)){
                        polling=false
                        return
                    }
                    mainHandler.postDelayed(this,450L)
                }
            }
            mainHandler.postDelayed(runner,450L)
        }
    }

    private fun trySend(pkg:String):Boolean{
        val armed=peek(this)?:return false
        val now=System.currentTimeMillis()
        if(now-lastClickAt<700L)return false
        val root=rootInActiveWindow?:return false
        val rootPkg=root.packageName?.toString().orEmpty()
        try{
            if(rootPkg.isBlank() || rootPkg==packageName || rootPkg=="com.android.systemui" || rootPkg.contains("launcher",true))return false
            if(!composerMatches(root,rootPkg,armed.message))return false
            val sendBtn=findSendButton(root,rootPkg)?:return false
            lastClickAt=now
            clear(this)
            val clicked=sendBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            runCatching {android.util.Log.i("NeuroNest","AutoSendService clicked send=$clicked for pkg=$rootPkg app=${armed.app}")}
            return clicked
        }finally{
            @Suppress("DEPRECATION")
            runCatching {root.recycle()}
        }
    }

    override fun onInterrupt(){}

    private fun normalize(s:CharSequence?):String =
        s?.toString().orEmpty().replace(Regex("""\s+""")," ").trim().lowercase()

    private fun composerMatches(root:AccessibilityNodeInfo,pkg:String,expectedMessage:String):Boolean{
        val target=normalize(expectedMessage)
        if(target.isEmpty())return false
        val probe=target.take(24)
        val probeNoSpace=target.replace(" ","").take(18)
        val knownIds=listOf(
            "$pkg:id/entry",
            "com.whatsapp:id/entry",
            "com.google.android.gm:id/body",
            "com.google.android.apps.messaging:id/compose_message_text",
            "com.samsung.android.messaging:id/message_edit_text"
        ).distinct()
        for(id in knownIds){
            val nodes=root.findAccessibilityNodeInfosByViewId(id)
            if(!nodes.isNullOrEmpty() && nodes.any {nodeMatches(it,probe,probeNoSpace)})return true
        }
        return findEditableOrBodyMatching(root,probe,probeNoSpace,0)
    }

    private fun nodeMatches(node:AccessibilityNodeInfo,probe:String,probeNoSpace:String):Boolean{
        val raw=node.text?.toString()?:node.contentDescription?.toString()?:return false
        val norm=normalize(raw)
        if(norm.contains(probe))return true
        if(probeNoSpace.length>=8 && norm.replace("+","").replace(" ","").contains(probeNoSpace))return true
        return false
    }

    private fun findEditableOrBodyMatching(node:AccessibilityNodeInfo?,probe:String,probeNoSpace:String,depth:Int):Boolean{
        if(node==null || depth>18)return false
        val cls=node.className?.toString().orEmpty()
        if((node.isEditable || cls.contains("EditText",true) || cls.contains("WebView",true)) && nodeMatches(node,probe,probeNoSpace))return true
        for(i in 0 until node.childCount){
            val child=node.getChild(i)?:continue
            if(findEditableOrBodyMatching(child,probe,probeNoSpace,depth+1))return true
        }
        return false
    }

    private fun findSendButton(root:AccessibilityNodeInfo,pkg:String):AccessibilityNodeInfo?{
        val knownIds=listOf(
            "$pkg:id/send",
            "com.whatsapp:id/send",
            "com.whatsapp.w4b:id/send",
            "com.google.android.gm:id/send",
            "com.google.android.apps.messaging:id/send_message_button_icon",
            "com.google.android.apps.messaging:id/send_message_button_container",
            "com.samsung.android.messaging:id/send_button1",
            "com.samsung.android.messaging:id/send_button",
            "com.samsung.android.email.provider:id/send"
        ).distinct()
        for(id in knownIds){
            val nodes=root.findAccessibilityNodeInfosByViewId(id)
            if(!nodes.isNullOrEmpty()){
                val btn=nodes.firstOrNull {it.isClickable && it.isEnabled}
                if(btn!=null)return btn
            }
        }
        return findSendByLabel(root,0)
    }

    private fun isSendLabel(raw:CharSequence?):Boolean{
        val s=raw?.toString()?.trim()?.lowercase().orEmpty()
        if(s.isBlank())return false
        if(s.contains("later") || s.contains("feedback") || s.contains("sending") || s.contains("schedule"))return false
        return s=="send" || s=="send message" || s=="send sms" || s=="send email" || s=="send mail" || s.startsWith("send ")
    }

    private fun findSendByLabel(node:AccessibilityNodeInfo?,depth:Int):AccessibilityNodeInfo?{
        if(node==null || depth>18)return null
        if(node.isClickable && node.isEnabled && (isSendLabel(node.contentDescription) || isSendLabel(node.text))){
            return node
        }
        for(i in 0 until node.childCount){
            val child=node.getChild(i)?:continue
            val hit=findSendByLabel(child,depth+1)
            if(hit!=null)return hit
        }
        return null
    }

    data class ArmedAction(val app:String,val message:String,val expiresAt:Long)

    companion object{
        private const val PREFS="autosend"
        private const val KEY_APP="app"
        private const val KEY_MSG="msg"
        private const val KEY_EXP="exp"
        private const val WINDOW_MS=30_000L

        fun arm(ctx:Context,meta:ReminderMeta,windowMs:Long=WINDOW_MS){
            if(meta.actionApp.isBlank() || meta.message.isBlank())return
            ctx.getSharedPreferences(PREFS,0).edit()
                .putString(KEY_APP,meta.actionApp)
                .putString(KEY_MSG,meta.message.trim())
                .putLong(KEY_EXP,System.currentTimeMillis()+windowMs)
                .apply()
        }

        fun clear(ctx:Context){
            ctx.getSharedPreferences(PREFS,0).edit().clear().apply()
        }

        fun peek(ctx:Context):ArmedAction?{
            val sp=ctx.getSharedPreferences(PREFS,0)
            val exp=sp.getLong(KEY_EXP,0L)
            val app=sp.getString(KEY_APP,"").orEmpty()
            val msg=sp.getString(KEY_MSG,null)?.takeIf {it.isNotBlank()}
            if(msg==null || System.currentTimeMillis()>exp){
                if(exp!=0L || msg!=null)clear(ctx)
                return null
            }
            return ArmedAction(app,msg,exp)
        }

        fun isEnabled(ctx:Context):Boolean{
            val expected=ComponentName(ctx,AutoSendService::class.java).flattenToString()
            val enabled=runCatching {
                Settings.Secure.getString(ctx.contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            }.getOrNull().orEmpty()
            return enabled.split(':').any {it.equals(expected,ignoreCase=true)}
        }
    }
}
