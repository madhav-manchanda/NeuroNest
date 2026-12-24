package com.madhav.universalsearch

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar

data class ReminderMeta(
    val template:String="general",
    val repeat:String="none",
    val extra:String="",
    val actionApp:String="",
    val recipientName:String="",
    val recipient:String="",
    val message:String=""
){
    val hasAction:Boolean get()=actionApp.isNotBlank() && recipient.isNotBlank() && message.isNotBlank()

    fun toJson():String=JSONObject()
        .put("tpl",template)
        .put("rep",repeat)
        .put("ext",extra)
        .put("app",actionApp)
        .put("rn",recipientName)
        .put("rcp",recipient)
        .put("msg",message)
        .toString()

    companion object{
        fun fromJson(raw:String):ReminderMeta{
            if(raw.isBlank())return ReminderMeta()
            return runCatching {
                val j=JSONObject(raw)
                ReminderMeta(
                    template=j.optString("tpl","general").ifBlank {"general"},
                    repeat=j.optString("rep","none").ifBlank {"none"},
                    extra=j.optString("ext",""),
                    actionApp=j.optString("app",""),
                    recipientName=j.optString("rn",""),
                    recipient=j.optString("rcp",""),
                    message=j.optString("msg","")
                )
            }.getOrDefault(ReminderMeta())
        }
    }
}

private fun encodeRfc3986(value:String):String =
    URLEncoder.encode(value,"UTF-8").replace("+","%20")

fun buildReminderActionUri(actionApp:String,recipient:String,message:String,subject:String="Reminder"):String?{
    val encMsg=encodeRfc3986(message)
    return when(actionApp){
        "whatsapp"->{
            val digits=recipient.filter(Char::isDigit)
            if(digits.length<7)return null
            "https://api.whatsapp.com/send?phone=$digits&text=$encMsg"
        }
        "sms"->{
            val clean=recipient.filter {it.isDigit() || it=='+'}
            if(clean.length<5)return null
            "smsto:$clean?body=$encMsg"
        }
        "email"->{
            val clean=recipient.trim()
            if(!clean.contains("@"))return null
            val encSubj=encodeRfc3986(subject)
            "mailto:$clean?subject=$encSubj&body=$encMsg"
        }
        else->null
    }
}

fun buildReminderActionIntent(meta:ReminderMeta,title:String):Intent?{
    val uriStr=buildReminderActionUri(meta.actionApp,meta.recipient,meta.message,title)?:return null
    val uri=Uri.parse(uriStr)
    return when(meta.actionApp){
        "whatsapp"->Intent(Intent.ACTION_VIEW,uri).apply {
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        "sms"->Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:"+meta.recipient.filter {it.isDigit() || it=='+'})).apply {
            putExtra("sms_body",meta.message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        "email"->Intent(Intent.ACTION_SENDTO,uri).apply {
            // Supply BOTH %20-encoded mailto: query params AND Intent extras so Gmail, Outlook, and Samsung Email all populate subject & body
            putExtra(Intent.EXTRA_EMAIL,arrayOf(meta.recipient.trim()))
            putExtra(Intent.EXTRA_SUBJECT,title)
            putExtra(Intent.EXTRA_TEXT,meta.message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        else->null
    }
}

fun actionAppLabel(actionApp:String):String=when(actionApp){
    "whatsapp"->"WhatsApp"
    "sms"->"SMS"
    "email"->"Email"
    else->"None"
}

fun Context.launchReminderAction(meta:ReminderMeta,title:String){
    val intent=buildReminderActionIntent(meta,title)?:run {
        Toast.makeText(this,"Add a valid recipient and message",Toast.LENGTH_SHORT).show()
        return
    }
    if(meta.actionApp.isNotBlank() && AutoSendService.isEnabled(this)){
        AutoSendService.arm(this,meta)
    }
    runCatching {startActivity(intent)}
        .onFailure {
            // Fallback for WhatsApp Business or browsers if standard com.whatsapp isn't installed
            val fallbackUrl=buildReminderActionUri(meta.actionApp,meta.recipient,meta.message,title)
            if(fallbackUrl!=null){
                runCatching {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
                    .onFailure {Toast.makeText(this,"${actionAppLabel(meta.actionApp)} not available",Toast.LENGTH_SHORT).show()}
            }else Toast.makeText(this,"${actionAppLabel(meta.actionApp)} not available",Toast.LENGTH_SHORT).show()
        }
}

data class ReminderTemplateSpec(
    val id:String,
    val label:String,
    val icon:ImageVector,
    val defaultRepeat:String,
    val titleLabel:String,
    val titlePlaceholder:String,
    val extraLabel:String,
    val extraPlaceholder:String,
    val quickChips:List<String>,
    val darkColor:Color,
    val lightColor:Color
)

val reminderTemplates=listOf(
    ReminderTemplateSpec(
        id="general",
        label="General",
        icon=Icons.Outlined.Notifications,
        defaultRepeat="none",
        titleLabel="Title",
        titlePlaceholder="What should I remind you about?",
        extraLabel="",
        extraPlaceholder="",
        quickChips=emptyList(),
        darkColor=Color(0xff22f565),
        lightColor=Color(0xff007738)
    ),
    ReminderTemplateSpec(
        id="medicine",
        label="Medicine",
        icon=Icons.Outlined.Medication,
        defaultRepeat="daily",
        titleLabel="Medicine name",
        titlePlaceholder="e.g. Vitamin D3",
        extraLabel="Dose & timing",
        extraPlaceholder="e.g. 1 tablet · After meal",
        quickChips=listOf("Morning","Afternoon","Night","Before meal","After meal"),
        darkColor=Color(0xff38bdf8),
        lightColor=Color(0xff0369a1)
    ),
    ReminderTemplateSpec(
        id="birthday",
        label="Birthday",
        icon=Icons.Outlined.Cake,
        defaultRepeat="yearly",
        titleLabel="Whose birthday?",
        titlePlaceholder="e.g. Rohan's Birthday",
        extraLabel="Gift / wishes note",
        extraPlaceholder="e.g. Order cake or call at midnight",
        quickChips=listOf("Send wishes","Call","Buy gift","Plan surprise"),
        darkColor=Color(0xfff472b6),
        lightColor=Color(0xffbe185d)
    ),
    ReminderTemplateSpec(
        id="occasion",
        label="Occasion",
        icon=Icons.Outlined.Celebration,
        defaultRepeat="yearly",
        titleLabel="Occasion name",
        titlePlaceholder="e.g. Parents' Anniversary",
        extraLabel="Plan / note",
        extraPlaceholder="e.g. Book dinner table",
        quickChips=listOf("Anniversary","Festival","Dinner","Party"),
        darkColor=Color(0xfffbbf24),
        lightColor=Color(0xffb45309)
    )
)

fun templateSpec(id:String):ReminderTemplateSpec =
    reminderTemplates.firstOrNull {it.id==id} ?: reminderTemplates.first()

@Composable fun ReminderTemplateSpec.accent():Color = if(lightMode.current)lightColor else darkColor

fun repeatLabel(repeat:String):String = when(repeat){
    "daily"->"Daily"
    "weekly"->"Weekly"
    "yearly"->"Yearly"
    else->"Once"
}

fun nextOccurrence(dueMillis:Long,repeat:String,nowMillis:Long=System.currentTimeMillis()):Long?{
    if(repeat=="none" || repeat.isBlank())return null
    val cal=Calendar.getInstance().apply {timeInMillis=dueMillis}
    var guard=0
    do{
        when(repeat){
            "daily"->cal.add(Calendar.DAY_OF_YEAR,1)
            "weekly"->cal.add(Calendar.WEEK_OF_YEAR,1)
            "yearly"->cal.add(Calendar.YEAR,1)
            else->return null
        }
        guard++
    }while(cal.timeInMillis<=nowMillis && guard<400)
    return cal.timeInMillis
}

@Composable fun ReminderCard(item:Saved,edit:()->Unit){
    val c=LocalContext.current
    val rMeta=ReminderMeta.fromJson(item.meta)
    val spec=templateSpec(rMeta.template)
    val accent=spec.accent()
    val shape=RoundedCornerShape(20.dp)
    val pastDue=!item.done && item.due<System.currentTimeMillis()
    Column(
        Modifier.fillMaxWidth().clip(shape).background(card).border(1.dp,accent.copy(.32f),shape).clickable{edit()}.padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)
    ){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Box(Modifier.size(30.dp).clip(CircleShape).background(accent.copy(.16f)),contentAlignment=Alignment.Center){
                Icon(spec.icon,null,tint=accent,modifier=Modifier.size(17.dp))
            }
            Text(spec.label.uppercase(),fontSize=11.sp,color=accent,fontWeight=FontWeight.Bold)
            if(rMeta.repeat!="none"){
                Row(
                    Modifier.clip(CircleShape).background(tileHigh).border(1.dp,accent.copy(.25f),CircleShape).padding(horizontal=8.dp,vertical=3.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(4.dp)
                ){
                    Icon(Icons.Outlined.Repeat,null,tint=accent,modifier=Modifier.size(11.dp))
                    Text(repeatLabel(rMeta.repeat),fontSize=10.sp,color=ink,fontWeight=FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Outlined.Edit,"Edit",tint=muted,modifier=Modifier.size(17.dp))
        }
        Text(item.title,color=ink,fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(rMeta.extra.isNotBlank()){
            Text(
                rMeta.extra,
                color=accent,
                fontSize=13.sp,
                fontWeight=FontWeight.SemiBold,
                maxLines=2,
                overflow=TextOverflow.Ellipsis,
                modifier=Modifier.clip(RoundedCornerShape(10.dp)).background(accent.copy(.11f)).padding(horizontal=10.dp,vertical=5.dp)
            )
        }
        if(item.summary.isNotBlank())Text(item.summary,color=muted,fontSize=14.sp,lineHeight=19.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
        if(rMeta.hasAction){
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tileHigh).border(1.dp,accent.copy(.22f),RoundedCornerShape(12.dp))
                    .clickable{c.launchReminderAction(rMeta,item.title)}.padding(horizontal=12.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)
            ){
                Icon(when(rMeta.actionApp){"email"->Icons.Outlined.Email;"sms"->Icons.Outlined.Sms;else->Icons.AutoMirrored.Outlined.Chat},null,tint=accent,modifier=Modifier.size(16.dp))
                Column(Modifier.weight(1f)){
                    Text("Send via ${actionAppLabel(rMeta.actionApp)} · ${rMeta.recipientName.ifBlank {rMeta.recipient}}",color=ink,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(rMeta.message,color=muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Text("Send",color=accent,fontSize=12.sp,fontWeight=FontWeight.Bold)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal=2.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(5.dp)
            ){
                Icon(Icons.Outlined.LockOpen,null,tint=if(lightMode.current)Color(0xffb45309) else Color(0xfffbbf24),modifier=Modifier.size(13.dp))
                Text(
                    "Important: Remove password/fingerprint lock on ${actionAppLabel(rMeta.actionApp)} for auto-send to work.",
                    color=if(lightMode.current)Color(0xff92400e) else Color(0xfffde68a),
                    fontSize=11.sp,
                    lineHeight=14.sp
                )
            }
        }
        HorizontalDivider(color=muted.copy(.14f))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Icon(Icons.Outlined.Schedule,null,tint=if(pastDue)MaterialTheme.colorScheme.error else muted,modifier=Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(c.displayTime(item.due),color=if(pastDue)MaterialTheme.colorScheme.error else muted,fontSize=12.sp,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f))
            Text(
                if(item.done)"Completed" else if(pastDue)"Past due" else "Scheduled",
                color=if(pastDue)MaterialTheme.colorScheme.error else accent,
                fontSize=12.sp,
                fontWeight=FontWeight.Bold
            )
        }
    }
}
