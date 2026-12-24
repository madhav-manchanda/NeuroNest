package com.madhav.universalsearch

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews

val tabs=listOf("All","Web","Apps","Actions","People","Media","Files","Calendar")
class SearchWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){
        val target=c.prefs.getString("shortcut","Actions")!!
        fun launch(tab:String)=PendingIntent.getActivity(c,tabs.indexOf(tab),Intent(c,MainActivity::class.java).putExtra("tab",tab).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ids.forEach { id ->
            m.updateAppWidget(id,RemoteViews(c.packageName,R.layout.widget).apply {
                setTextViewText(R.id.shortcut,target)
                setOnClickPendingIntent(R.id.find,PendingIntent.getActivity(c,400+id,Intent(c,QuickSearch::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                setOnClickPendingIntent(R.id.mic,PendingIntent.getActivity(c,500+id,Intent(c,QuickSearch::class.java).putExtra("voice",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                setOnClickPendingIntent(R.id.shortcut,launch(target))
            })
        }
    }
}
fun Context.refreshWidgets(){
    val m=AppWidgetManager.getInstance(this)
    SearchWidget().onUpdate(this,m,m.getAppWidgetIds(ComponentName(this,SearchWidget::class.java)))
}
