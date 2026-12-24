package com.madhav.universalsearch

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import java.util.Calendar

private fun decodePreview(file:java.io.File):ImageBitmap?{
    if(!file.exists())return null
    val opts=BitmapFactory.Options().apply {inJustDecodeBounds=true}
    BitmapFactory.decodeFile(file.absolutePath,opts)
    var sample=1
    while(maxOf(opts.outWidth,opts.outHeight)/sample>720)sample*=2
    val full=BitmapFactory.Options().apply {inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888}
    return BitmapFactory.decodeFile(file.absolutePath,full)?.asImageBitmap()
}

@Composable fun SavedCard(item:Saved,edit:()->Unit){
    val c=LocalContext.current
    var display by remember(item.id){mutableStateOf(false)}
    var showTicketDetails by remember(item.id){mutableStateOf(false)}
    if(display)Attachment(item){display=false}
    val ticket=item.kind==TICKETS
    val reminder=item.kind==REMIND
    val accent=if(ticket)if(lightMode.current)Color(0xff943817) else Color(0xffffb38b) else green
    if(reminder){
        ReminderCard(item,edit)
        return
    }
    if(ticket){
        val ticketInfo=remember(item.id,item.meta,item.details,item.summary,item.title){
            TicketInfo.fromJson(item.meta)?.takeIf {it.hasStructuredData}
                ?:parseTicketInfo("${item.details}\n${item.summary}",item.title)
        }
        if(showTicketDetails){
            TicketDetailsDialog(item,ticketInfo,{showTicketDetails=false},{showTicketDetails=false;edit()},{
                showTicketDetails=false
                if(item.file.substringAfterLast('.') in setOf("pdf","jpg","jpeg","webp","png","heic","bmp"))display=true else runCatching {
                    val i=if(item.file!="")view(c.privateUri(c.savedFile(item.file))) else Intent(Intent.ACTION_VIEW,checkNotNull(webLink(item.link)))
                    c.startActivity(i)
                }.onFailure {Toast.makeText(c,"No compatible viewer found",Toast.LENGTH_SHORT).show()}
            })
        }
        TicketPassCard(item,ticketInfo,{showTicketDetails=true},edit)
        return
    }
    val ext=item.file.substringAfterLast('.').lowercase()
    val isPhoto=ext in setOf("jpg","jpeg","webp","png","heic","bmp")
    val preview by produceState<ImageBitmap?>(null,item.file){
        value=if(isPhoto)withContext(Dispatchers.IO){runCatching {decodePreview(c.savedFile(item.file))}.getOrNull()} else null
    }
    if(isPhoto && preview!=null){
        val shape=RoundedCornerShape(22.dp)
        Box(Modifier.fillMaxWidth().height(236.dp).shadow(10.dp,shape).clip(shape).border(1.dp,accent.copy(.35f),shape).clickable{display=true}){
            Image(preview!!,item.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(.42f),
                0.35f to Color.Transparent,
                0.55f to Color.Black.copy(.28f),
                1f to Color.Black.copy(.90f)
            )))
            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                Row(Modifier.clip(CircleShape).background(Color.Black.copy(.52f)).border(1.dp,Color.White.copy(.14f),CircleShape).padding(horizontal=10.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Icon(if(ticket)Icons.Outlined.ConfirmationNumber else Icons.Outlined.PhotoLibrary,null,tint=accent,modifier=Modifier.size(14.dp))
                    Text(if(ticket)"TICKET" else "SAVED PHOTO",fontSize=11.sp,color=accent,fontWeight=FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(.52f)).border(1.dp,Color.White.copy(.14f),CircleShape).clickable{edit()},contentAlignment=Alignment.Center){
                    Icon(Icons.Outlined.Edit,"Edit",tint=Color.White,modifier=Modifier.size(17.dp))
                }
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(item.title,style=TextStyle(color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold,shadow=Shadow(Color.Black.copy(.9f),Offset(0f,3f),10f)),maxLines=2,overflow=TextOverflow.Ellipsis)
                if(item.summary.isNotBlank())Text(item.summary,style=TextStyle(color=Color(0xffe8e1dc),fontSize=14.sp,lineHeight=19.sp,shadow=Shadow(Color.Black.copy(.9f),Offset(0f,2f),8f)),maxLines=if(ticket)4 else 2,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(if(ticket)"Tap to show ticket" else "Tap to view photo",color=accent,fontSize=12.sp,fontWeight=FontWeight.SemiBold)
            }
        }
        return
    }
    if(item.link.isNotBlank() && item.file.isBlank() && !reminder){
        val metaJson=remember(item.meta){runCatching {org.json.JSONObject(item.meta)}.getOrNull()}
        val host=remember(item.link){runCatching {Uri.parse(item.link).host.orEmpty().removePrefix("www.").removePrefix("m.")}.getOrDefault("Link")}
        val leadingPrice=remember(item.summary){Regex("""^\s*((?:₹|\$|€|£)\s?[0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*[·•|\n]+\s*""").find(item.summary)}
        val price=metaJson?.optString("price")?.takeIf {it.isNotBlank()}?:leadingPrice?.groupValues?.get(1).orEmpty()
        val imgFile=metaJson?.optString("img").orEmpty()
        val imgUrl=metaJson?.optString("imgUrl").orEmpty()
        val linkPreview by produceState<ImageBitmap?>(null,item.id,imgFile,imgUrl){
            value=withContext(Dispatchers.IO){
                val existingFile=imgFile.takeIf {it.isNotBlank()}?.let {decodePreview(c.savedFile(it))}
                if(existingFile!=null)existingFile
                else if(imgUrl.isNotBlank()){
                    val savedName=c.downloadLinkImage(imgUrl,item.id)
                    if(savedName.isNotBlank()){
                        val updatedMeta=(metaJson?:org.json.JSONObject()).put("img",savedName).toString()
                        c.saveItem(item.copy(meta=updatedMeta))
                        decodePreview(c.savedFile(savedName))
                    }else null
                }else null
            }
        }
        val rawBody=if(leadingPrice!=null)item.summary.substring(leadingPrice.range.last+1) else item.summary
        val cleanDesc=cleanSiteDesc(rawBody,host)
        val cleanTitle=if(isGenericSiteTitle(item.title,host) && cleanDesc.isNotBlank()){
            cleanDesc.substringBefore('|').trim().take(100)
        }else cleanSiteTitle(item.title,host).ifBlank {host}
        val shape=RoundedCornerShape(24.dp)
        fun openLink(){
            runCatching {c.startActivity(Intent(Intent.ACTION_VIEW,checkNotNull(webLink(item.link))))}
                .onFailure {Toast.makeText(c,"No browser found",Toast.LENGTH_SHORT).show()}
        }
        if(linkPreview!=null){
            Box(
                Modifier.fillMaxWidth().height(292.dp).shadow(10.dp,shape).clip(shape)
                    .border(1.dp,accent.copy(.32f),shape).clickable{openLink()}
            ){
                Image(linkPreview!!,cleanTitle,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                // Keep the middle photo completely crisp & untouched; only whisper-tint top corners & feather the very bottom
                Box(Modifier.fillMaxWidth().height(68.dp).background(
                    Brush.verticalGradient(listOf(Color.Black.copy(.30f),Color.Transparent))
                ))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.50f).background(
                    Brush.verticalGradient(listOf(Color.Transparent,Color(0x660B0A09),Color(0xCC0B0A09)))
                ))
                // Top floating utility pills
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)
                ){
                    Row(
                        Modifier.clip(CircleShape).background(Color(0xA60E0D0B)).border(1.dp,Color.White.copy(.18f),CircleShape).padding(horizontal=10.dp,vertical=5.dp),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(5.dp)
                    ){
                        Icon(Icons.Outlined.Link,null,tint=accent,modifier=Modifier.size(13.dp))
                        Text(host,fontSize=11.sp,color=Color.White,fontWeight=FontWeight.Bold,maxLines=1)
                    }
                    if(price.isNotBlank()){
                        Text(
                            price,
                            fontSize=11.sp,
                            color=Color.White,
                            fontWeight=FontWeight.Bold,
                            modifier=Modifier.clip(CircleShape).background(Color(0xA60E0D0B)).border(1.dp,accent.copy(.42f),CircleShape).padding(horizontal=10.dp,vertical=5.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(0xA60E0D0B)).border(1.dp,Color.White.copy(.18f),CircleShape).clickable{edit()},
                        contentAlignment=Alignment.Center
                    ){
                        Icon(Icons.Outlined.Edit,"Edit",tint=Color.White,modifier=Modifier.size(16.dp))
                    }
                }
                // Compact floating depth-glass plate at the bottom so text pops cleanly without cluttering the photo
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xB80E0C0B))
                        .border(1.dp,Brush.verticalGradient(listOf(Color.White.copy(.28f),Color.White.copy(.06f))),RoundedCornerShape(18.dp))
                        .padding(horizontal=14.dp,vertical=11.dp),
                    verticalArrangement=Arrangement.spacedBy(3.dp)
                ){
                    Text(
                        cleanTitle,
                        style=TextStyle(color=Color.White,fontSize=17.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,shadow=Shadow(Color.Black.copy(.85f),Offset(0f,1.5f),6f)),
                        maxLines=2,
                        overflow=TextOverflow.Ellipsis
                    )
                    if(cleanDesc.isNotBlank() && !cleanDesc.equals(cleanTitle,true)){
                        Text(
                            cleanDesc,
                            style=TextStyle(color=Color(0xffeae3de),fontSize=13.sp,lineHeight=17.sp,shadow=Shadow(Color.Black.copy(.75f),Offset(0f,1f),4f)),
                            maxLines=2,
                            overflow=TextOverflow.Ellipsis
                        )
                    }
                    Row(Modifier.padding(top=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        Text("Open link",color=accent,fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew,null,tint=accent,modifier=Modifier.size(13.dp))
                    }
                }
            }
            return
        }
        Column(
            Modifier.fillMaxWidth().clip(shape).background(card).border(1.dp,accent.copy(.28f),shape).clickable{openLink()}.padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)
        ){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Row(Modifier.clip(CircleShape).background(accent.copy(.14f)).padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    Icon(Icons.Outlined.Link,null,tint=accent,modifier=Modifier.size(14.dp))
                    Text(host,fontSize=12.sp,color=accent,fontWeight=FontWeight.Bold,maxLines=1)
                }
                if(price.isNotBlank()){
                    Text(price,fontSize=12.sp,color=ink,fontWeight=FontWeight.Bold,modifier=Modifier.clip(CircleShape).background(tileHigh).border(1.dp,muted.copy(.2f),CircleShape).padding(horizontal=10.dp,vertical=4.dp))
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(32.dp).clip(CircleShape).background(tile).clickable{edit()},contentAlignment=Alignment.Center){
                    Icon(Icons.Outlined.Edit,"Edit",tint=muted,modifier=Modifier.size(16.dp))
                }
            }
            Text(cleanTitle,color=ink,fontSize=18.sp,lineHeight=23.sp,fontWeight=FontWeight.Bold,maxLines=3,overflow=TextOverflow.Ellipsis)
            if(cleanDesc.isNotBlank() && !cleanDesc.equals(cleanTitle,true)){
                Text(cleanDesc,color=muted,fontSize=14.sp,lineHeight=20.sp,maxLines=4,overflow=TextOverflow.Ellipsis)
            }
            HorizontalDivider(color=muted.copy(.14f))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Open link",color=accent,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Outlined.OpenInNew,null,tint=accent,modifier=Modifier.size(15.dp))
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth().background(card,RoundedCornerShape(19.dp)).border(1.dp,accent.copy(.25f),RoundedCornerShape(19.dp)).clickable{edit()}.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            Icon(when {ticket->Icons.Outlined.ConfirmationNumber;reminder->Icons.Outlined.Notifications;item.link!=""->Icons.Outlined.Link;else->Icons.Outlined.BookmarkBorder},null,tint=accent)
            Text(if(reminder)c.displayTime(item.due) else if(ticket)"TICKET" else if(item.link!="")Uri.parse(item.link).host.orEmpty() else "SAVED FILE",Modifier.weight(1f),fontSize=13.sp,color=accent,fontWeight=FontWeight.Bold)
            Icon(Icons.Outlined.Edit,"Edit",tint=muted,modifier=Modifier.size(18.dp))
        }
        Text(item.title,color=ink,fontSize=19.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(ticket)HorizontalDivider(color=accent.copy(.25f))
        if(item.summary.isNotBlank())Text(item.summary,color=muted,fontSize=15.sp,maxLines=if(ticket)6 else 3,overflow=TextOverflow.Ellipsis)
        if(reminder)Text(if(item.done)"Completed" else if(item.due<System.currentTimeMillis())"Past due" else "Scheduled",color=accent)
        if(item.file!="" || item.link!="")TextButton({
            if(item.file.substringAfterLast('.') in setOf("pdf","jpg","jpeg","webp","png","heic","bmp"))display=true else runCatching {
                val i=if(item.file!="")view(c.privateUri(c.savedFile(item.file))) else Intent(Intent.ACTION_VIEW,checkNotNull(webLink(item.link)))
                c.startActivity(i)
            }.onFailure {Toast.makeText(c,"No compatible viewer found",Toast.LENGTH_SHORT).show()}
        }){Text(if(ticket)"Show ticket" else if(item.file!="")"Open copy" else "Open link")}
    }
}

@Composable fun CollectionPage(kind:String,items:List<Saved>,initial:Saved?,changed:()->Unit){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var draft by remember {mutableStateOf(initial)}
    var uri by remember {mutableStateOf<Uri?>(null)}
    var loading by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    var search by remember {mutableStateOf("")}
    val reminder=kind==REMIND
    val ticket=kind==TICKETS
    fun canExact():Boolean = Build.VERSION.SDK_INT<31 ||
        runCatching {c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms()==true}.getOrDefault(false)
    var exactAllowed by remember {mutableStateOf(canExact())}
    var autoSendAllowed by remember {mutableStateOf(AutoSendService.isEnabled(c))}
    val lifecycleOwner=LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner,reminder){
        if(!reminder)return@DisposableEffect onDispose {}
        val observer=LifecycleEventObserver {_,event->
            if(event==Lifecycle.Event.ON_RESUME){
                exactAllowed=canExact()
                autoSendAllowed=AutoSendService.isEnabled(c)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val receiver=if(Build.VERSION.SDK_INT>=31) object:BroadcastReceiver(){
            override fun onReceive(ctx:Context?,intent:Intent?){
                exactAllowed=canExact()
            }
        } else null
        if(receiver!=null && Build.VERSION.SDK_INT>=31){
            runCatching {
                ContextCompat.registerReceiver(
                    c,
                    receiver,
                    IntentFilter(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if(receiver!=null)runCatching {c.unregisterReceiver(receiver)}
        }
    }
    val permission=rememberLauncherForActivityResult(RequestPermission()){if(!it)error="Notifications are off. Enable them in Android settings to receive alerts."}
    val pick=rememberLauncherForActivityResult(OpenDocument()){selected->
        if(selected!=null){
            uri=selected
            error=""
            loading=true
            scope.launch {
                draft=withContext(Dispatchers.IO){runCatching {c.describe(selected,kind)}.getOrNull()}
                if(draft==null)error="Could not read this file. Choose a different one."
                loading=false
            }
        }
    }
    fun choose(types:Array<String>){runCatching {pick.launch(types)}.onFailure {error="File picker unavailable"}}
    val list=items.filter {it.kind==kind && it.matches(search)}.let {if(reminder)it.sortedWith(compareBy<Saved>{i->i.done}.thenBy {i->i.due}) else it}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=18.dp)){
        item{
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(reminder){
                    fun openReminder(tplId:String){
                        c.channel()
                        if(Build.VERSION.SDK_INT>=33 && !c.channel().areNotificationsEnabled())permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        val spec=templateSpec(tplId)
                        val defaultDue=when(tplId){
                            "birthday","occasion"->Calendar.getInstance().apply {
                                add(Calendar.DAY_OF_YEAR,1)
                                set(Calendar.HOUR_OF_DAY,9);set(Calendar.MINUTE,0);set(Calendar.SECOND,0)
                            }.timeInMillis
                            else->System.currentTimeMillis()+3600000
                        }
                        draft=Saved(kind,due=defaultDue,meta=ReminderMeta(template=spec.id,repeat=spec.defaultRepeat).toJson())
                    }
                    Chip("Add reminder",true){openReminder("general")}
                    Chip("Medicine",false){openReminder("medicine")}
                    Chip("Birthday",false){openReminder("birthday")}
                    Chip("Occasion",false){openReminder("occasion")}
                }else if(!loading){
                    Chip(if(ticket)"Import ticket" else "Photo",true){choose(if(ticket)arrayOf("image/*","application/pdf","text/*") else arrayOf("image/*"))}
                    if(!ticket)Chip("Document",false){choose(arrayOf("*/*"))}
                    Chip("Link",false){uri=null;draft=Saved(kind)}
                    if(ticket)Chip("Manual",false){uri=null;draft=Saved(kind,link="manual")}
                }
            }
        }
        if(reminder && Build.VERSION.SDK_INT>=31 && !exactAllowed)item{
            TextButton({
                val exactIntent=Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+c.packageName))
                val appInfoIntent=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+c.packageName))
                runCatching {c.startActivity(exactIntent)}
                    .onFailure {runCatching {c.startActivity(appInfoIntent)}}
            }){Text("Allow precise reminder times")}
        }
        if(loading)item{LinearProgressIndicator(Modifier.fillMaxWidth());Label("Reading on device…")}
        if(error!="")item{Label(error)}
        if(list.isEmpty() && search.isEmpty() && !loading)item {
            Label(when(kind){
                SPACE->"Save photos, documents and links here. Review the suggested description before saving."
                TICKETS->"Import a booking or event pass. Check the details and use the original ticket for entry."
                else->"Set a date and time for a local notification. Android may delay delivery in battery saver."
            })
        }
        if(items.any {it.kind==kind})item{OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),placeholder={Text("Find in "+kind)},singleLine=true,shape=RoundedCornerShape(22.dp))}
        items(list,key={it.id}){item->SavedCard(item){uri=null;draft=item}}
    }
    draft?.let {original->
        val existing=items.any {it.id==original.id}
        val linkMode=!reminder && uri==null && original.file.isBlank() && original.link!="manual" && (!existing || original.link!="")
        var link by remember(original){mutableStateOf(if(linkMode)original.link else "")}
        var title by remember(original){mutableStateOf(original.title)}
        var summary by remember(original){mutableStateOf(original.summary)}
        var details by remember(original){mutableStateOf(original.details)}
        var meta by remember(original){mutableStateOf(original.meta)}
        val initialReminderMeta=remember(original){if(reminder)ReminderMeta.fromJson(original.meta) else ReminderMeta()}
        var rTemplate by remember(original){mutableStateOf(initialReminderMeta.template)}
        var rRepeat by remember(original){mutableStateOf(initialReminderMeta.repeat)}
        var rExtra by remember(original){mutableStateOf(initialReminderMeta.extra)}
        var rActionApp by remember(original){mutableStateOf(initialReminderMeta.actionApp)}
        var rRecipientName by remember(original){mutableStateOf(initialReminderMeta.recipientName)}
        var rRecipient by remember(original){mutableStateOf(initialReminderMeta.recipient)}
        var rMessage by remember(original){mutableStateOf(initialReminderMeta.message)}
        val pickContact=rememberLauncherForActivityResult(StartActivityForResult()){res->
            val pickedUri=res.data?.data?:return@rememberLauncherForActivityResult
            runCatching {
                c.contentResolver.query(pickedUri,null,null,null,null)?.use {cur->
                    if(cur.moveToFirst()){
                        val nameIdx=cur.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                        val numIdx=cur.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                        val mailIdx=cur.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS)
                        if(nameIdx>=0)rRecipientName=cur.getString(nameIdx).orEmpty()
                        if(rActionApp=="email" && mailIdx>=0)rRecipient=cur.getString(mailIdx).orEmpty()
                        else if(numIdx>=0)rRecipient=cur.getString(numIdx).orEmpty()
                    }
                }
            }
        }
        val rSpec=templateSpec(rTemplate)
        var draftImgFile by remember(original){
            mutableStateOf(if(linkMode)runCatching {org.json.JSONObject(original.meta).optString("img")}.getOrDefault("") else "")
        }
        var due by remember(original){mutableLongStateOf(original.due)}
        var issue by remember(original){mutableStateOf("")}
        var deleting by remember(original){mutableStateOf(false)}
        var generating by remember(original){mutableStateOf(false)}
        var autoFetched by remember(original){mutableStateOf("")}
        val accent=when{
            reminder->rSpec.accent()
            ticket->if(lightMode.current)Color(0xff943817) else Color(0xffffb38b)
            else->green
        }
        val draftThumb by produceState<ImageBitmap?>(null,draftImgFile,meta){
            value=if(linkMode && draftImgFile.isNotBlank())withContext(Dispatchers.IO){runCatching {decodePreview(c.savedFile(draftImgFile))}.getOrNull()} else null
        }
        fun close(saved:Boolean=false){
            if(!saved && !existing && draftImgFile.isNotBlank()){
                runCatching {c.savedFile(draftImgFile).delete()}
            }
            draft=null;uri=null;changed()
        }
        fun runAi(forceUrl:Boolean=false){
            val reqLink=link
            val parsed=if(linkMode)webLink(reqLink) else null
            if(linkMode && parsed==null && !forceUrl){issue="Enter a valid HTTP or HTTPS address first.";return}
            issue=""
            generating=true
            scope.launch {
                val pair=withContext(Dispatchers.IO){
                    runCatching {
                        val info=when{
                            parsed!=null->c.describeLink(parsed,kind)
                            uri!=null->c.describe(uri!!,kind).also {meta=it.meta}.let {LinkInfo(it.title,it.summary,it.details,true)}
                            original.file.isNotBlank()->c.describe(c.privateUri(c.savedFile(original.file)),kind).also {meta=it.meta}.let {LinkInfo(it.title,it.summary,it.details,true)}
                            else->c.aiDescribeText(kind,title.ifBlank {kind},details.ifBlank {summary.ifBlank {title}}).let {
                                if(ticket)meta=parseTicketInfo(details.ifBlank {summary.ifBlank {title}},title).toJson()
                                LinkInfo(it.first,it.second,details,true)
                            }
                        }
                        val thumbName=if(linkMode && info.imageUrl.isNotBlank())c.downloadLinkImage(info.imageUrl,original.id) else ""
                        info to thumbName
                    }.getOrNull()
                }
                if(!linkMode || reqLink==link){
                    if(pair!=null){
                        val (generated,thumbName)=pair
                        if(title.isBlank() || linkMode || genericTitle(title))title=generated.title
                        if(generated.summary.isNotBlank())summary=generated.summary
                        if(generated.details.isNotBlank())details=generated.details
                        if(linkMode){
                            val mj=runCatching {org.json.JSONObject(meta)}.getOrDefault(org.json.JSONObject())
                            if(generated.price.isNotBlank())mj.put("price",generated.price)
                            if(generated.imageUrl.isNotBlank())mj.put("imgUrl",generated.imageUrl)
                            if(thumbName.isNotBlank()){
                                mj.put("img",thumbName)
                                draftImgFile=thumbName
                            }
                            meta=mj.toString()
                        }
                        if(parsed!=null && !generated.ok)issue="Could not fetch full page; saved URL info."
                    }else issue="Could not generate description."
                    generating=false
                }
            }
        }
        LaunchedEffect(link){
            if(!linkMode || existing)return@LaunchedEffect
            val parsed=webLink(link)?:return@LaunchedEffect
            val norm=parsed.toString()
            if(norm==autoFetched)return@LaunchedEffect
            delay(350)
            autoFetched=norm
            if(title.isBlank())title=parsed.host.orEmpty().removePrefix("www.")
            runAi(true)
        }
        Dialog(onDismissRequest={if(!loading && !generating)close()},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.48f)).imePadding().padding(horizontal=16.dp,vertical=24.dp),contentAlignment=Alignment.Center){
                Column(Modifier.fillMaxWidth().background(card,RoundedCornerShape(24.dp)).border(1.dp,accent.copy(.35f),RoundedCornerShape(24.dp)).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Box(Modifier.size(36.dp).background(accent.copy(.14f),RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center){
                            Icon(when{deleting->Icons.Outlined.DeleteOutline;ticket->Icons.Outlined.ConfirmationNumber;reminder->rSpec.icon;linkMode->Icons.Outlined.Link;else->Icons.Outlined.AutoAwesome},null,tint=accent,modifier=Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            Text(if(deleting)"Remove this item?" else if(existing)"Edit details" else if(reminder && rTemplate!="general")"New ${rSpec.label} reminder" else "Add to $kind",color=ink,fontSize=19.sp,fontWeight=FontWeight.Bold)
                            if(!deleting)Text(when{ticket->"Fill or verify ticket details";reminder->when(rTemplate){"medicine"->"Set dosage, timing & repeat";"birthday"->"Never miss a birthday (repeats yearly)";"occasion"->"Save special dates & celebration plans";else->"Set reminder title and time"};linkMode->"Paste a link for AI title & summary";else->"Review AI-generated details before saving"},color=muted,fontSize=12.sp)
                        }
                        IconButton({if(!loading && !generating)close()}){Icon(Icons.Outlined.Close,"Close",tint=muted)}
                    }
                    if(deleting){
                        Text("Only the saved item and its private copy will be removed.",color=muted,fontSize=14.sp)
                    }else{
                        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            if(linkMode)OutlinedTextField(link,{new->
                                link=new.take(2048)
                                if(!existing)webLink(link)?.let {url->
                                    if(title.isBlank())title=url.host.orEmpty().removePrefix("www.")
                                }
                            },Modifier.fillMaxWidth(),label={Text("Web address")},placeholder={Text("https://...")},singleLine=true,shape=RoundedCornerShape(14.dp))
                            if(linkMode && draftThumb!=null){
                                Image(
                                    draftThumb!!,
                                    "Link preview",
                                    Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(14.dp)).border(1.dp,accent.copy(.25f),RoundedCornerShape(14.dp)),
                                    contentScale=ContentScale.Crop
                                )
                            }
                            if(reminder){
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    reminderTemplates.forEach {tpl->
                                        val active=rTemplate==tpl.id
                                        val ta=tpl.accent()
                                        Row(
                                            Modifier.clip(CircleShape).background(if(active)ta else tile).border(1.dp,if(active)ta else muted.copy(.22f),CircleShape)
                                                .clickable{
                                                    rTemplate=tpl.id
                                                    if(!existing)rRepeat=tpl.defaultRepeat
                                                }.padding(horizontal=10.dp,vertical=6.dp),
                                            verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(5.dp)
                                        ){
                                            Icon(tpl.icon,null,tint=if(active && !lightMode.current)Color(0xff121212) else if(active)Color.White else ta,modifier=Modifier.size(14.dp))
                                            Text(tpl.label,fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=if(active && !lightMode.current)Color(0xff121212) else if(active)Color.White else ink)
                                        }
                                    }
                                }
                            }
                            OutlinedTextField(title,{title=it.take(160)},Modifier.fillMaxWidth(),label={Text(if(reminder)rSpec.titleLabel else "Title")},placeholder=if(reminder){{Text(rSpec.titlePlaceholder)}} else null,singleLine=true,shape=RoundedCornerShape(14.dp))
                            if(reminder && rSpec.extraLabel.isNotBlank()){
                                OutlinedTextField(rExtra,{rExtra=it.take(160)},Modifier.fillMaxWidth(),label={Text(rSpec.extraLabel)},placeholder={Text(rSpec.extraPlaceholder)},singleLine=true,shape=RoundedCornerShape(14.dp))
                                if(rSpec.quickChips.isNotEmpty())Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    rSpec.quickChips.forEach {tag->
                                        val added=rExtra.contains(tag,true)
                                        Text(
                                            tag,
                                            fontSize=11.sp,
                                            fontWeight=FontWeight.SemiBold,
                                            color=if(added)accent else muted,
                                            modifier=Modifier.clip(CircleShape).background(if(added)accent.copy(.16f) else tile).border(1.dp,if(added)accent.copy(.45f) else muted.copy(.2f),CircleShape)
                                                .clickable{
                                                    rExtra=if(rExtra.isBlank())tag else if(added)rExtra else "$rExtra · $tag".take(160)
                                                }.padding(horizontal=10.dp,vertical=5.dp)
                                        )
                                    }
                                }
                            }
                            OutlinedTextField(summary,{summary=it.take(600)},Modifier.fillMaxWidth(),label={Text(if(ticket)"Ticket details" else if(reminder)"Notes (optional)" else "Description")},minLines=if(reminder)2 else 3,maxLines=6,shape=RoundedCornerShape(14.dp))
                            if(!reminder){
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    OutlinedButton({runAi()},enabled=!generating && !loading,shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,accent.copy(.4f))){
                                        Icon(Icons.Outlined.AutoAwesome,null,tint=accent,modifier=Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if(generating)"Generating…" else "AI describe",color=accent,fontSize=13.sp)
                                    }
                                    if(generating){
                                        CircularProgressIndicator(Modifier.size(18.dp),color=accent,strokeWidth=2.dp)
                                        Text(if(linkMode)"Fetching page…" else "Analyzing…",color=muted,fontSize=12.sp)
                                    }
                                }
                            }
                            if(reminder){
                                OutlinedButton({
                                    val cal=Calendar.getInstance().apply {timeInMillis=due}
                                    DatePickerDialog(c,{_,y,m,d->
                                        TimePickerDialog(c,{_,hour,minute->
                                            cal.set(y,m,d,hour,minute,0);due=cal.timeInMillis
                                        },cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),android.text.format.DateFormat.is24HourFormat(c)).show()
                                    },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()
                                },Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,accent.copy(.4f))){
                                    Icon(Icons.Outlined.Schedule,null,tint=accent,modifier=Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(c.displayTime(due),color=accent)
                                }
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    Icon(Icons.Outlined.Repeat,null,tint=muted,modifier=Modifier.size(15.dp))
                                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                        listOf("none","daily","weekly","yearly").forEach {rep->
                                            val sel=rRepeat==rep
                                            Text(
                                                repeatLabel(rep),
                                                fontSize=12.sp,
                                                fontWeight=FontWeight.SemiBold,
                                                color=if(sel && !lightMode.current)Color(0xff121212) else if(sel)Color.White else muted,
                                                modifier=Modifier.clip(CircleShape).background(if(sel)accent else tile).clickable{rRepeat=rep}.padding(horizontal=10.dp,vertical=5.dp)
                                            )
                                        }
                                    }
                                }
                                if(existing && !original.done)TextButton({
                                    val next=nextOccurrence(original.due,rRepeat)
                                    val updatedMeta=ReminderMeta(rTemplate,rRepeat,rExtra.trim(),rActionApp,rRecipientName.trim(),rRecipient.trim(),rMessage.trim()).toJson()
                                    if(next!=null)c.saveItem(original.copy(due=next,done=false,meta=updatedMeta))
                                    else c.saveItem(original.copy(done=true))
                                    close()
                                }){Text(if(rRepeat!="none")"Mark done · schedule next" else "Mark complete",color=accent)}
                                HorizontalDivider(color=muted.copy(.14f))
                                Text("Auto-open app & message",color=ink,fontSize=13.sp,fontWeight=FontWeight.Bold)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    listOf("","whatsapp","sms","email").forEach {app->
                                        val sel=rActionApp==app
                                        Text(
                                            actionAppLabel(app),
                                            fontSize=12.sp,
                                            fontWeight=FontWeight.SemiBold,
                                            color=if(sel && !lightMode.current)Color(0xff121212) else if(sel)Color.White else muted,
                                            modifier=Modifier.clip(CircleShape).background(if(sel)accent else tile).clickable{
                                                rActionApp=app
                                                if(app.isNotBlank() && rMessage.isBlank()){
                                                    rMessage=when(rTemplate){
                                                        "birthday"->"Happy Birthday! Wishing you an amazing year ahead!"
                                                        "occasion"->"Warm wishes on this special day!"
                                                        else->""
                                                    }
                                                }
                                            }.padding(horizontal=10.dp,vertical=5.dp)
                                        )
                                    }
                                }
                                if(rActionApp.isNotBlank()){
                                    OutlinedButton({
                                        val pickUri=if(rActionApp=="email")android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI
                                            else android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                                        runCatching {pickContact.launch(Intent(Intent.ACTION_PICK,pickUri))}
                                            .onFailure {issue="Contact picker unavailable"}
                                    },Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,accent.copy(.35f))){
                                        Icon(Icons.Outlined.PersonSearch,null,tint=accent,modifier=Modifier.size(17.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if(rRecipientName.isNotBlank())"Contact: $rRecipientName" else "Pick contact",color=accent,fontSize=13.sp)
                                    }
                                    OutlinedTextField(rRecipient,{rRecipient=it.take(120)},Modifier.fillMaxWidth(),label={Text(if(rActionApp=="email")"Recipient email" else "Phone number (with country code)")},placeholder={Text(if(rActionApp=="email")"name@example.com" else "+91 9876543210")},singleLine=true,shape=RoundedCornerShape(14.dp))
                                    OutlinedTextField(rMessage,{rMessage=it.take(500)},Modifier.fillMaxWidth(),label={Text("Message to send")},placeholder={Text("Happy Birthday! Wishing you the best...")},minLines=2,maxLines=4,shape=RoundedCornerShape(14.dp))
                                    OutlinedButton({
                                        runCatching {c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
                                            .onFailure {runCatching {c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+c.packageName)))}}
                                    },Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,(if(autoSendAllowed)green else accent).copy(.45f))){
                                        Icon(if(autoSendAllowed)Icons.Outlined.CheckCircle else Icons.Outlined.TouchApp,null,tint=if(autoSendAllowed)green else accent,modifier=Modifier.size(17.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if(autoSendAllowed)"Auto-send enabled" else "Enable auto-send",color=if(autoSendAllowed)green else accent,fontSize=12.sp)
                                    }
                                    Text(
                                        if(autoSendAllowed)"When the alarm fires, ${actionAppLabel(rActionApp)} opens this chat and taps Send automatically."
                                        else "Turn on \"NeuroNest Auto-Send\" in Accessibility settings to tap Send automatically in WhatsApp, SMS, or Email. On Android 13+, first allow Restricted Settings in App info if greyed out.",
                                        color=muted,fontSize=11.sp,lineHeight=15.sp
                                    )
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xfffbbf24).copy(if(lightMode.current).16f else .12f))
                                            .border(1.dp,Color(0xfffbbf24).copy(.38f),RoundedCornerShape(12.dp))
                                            .padding(horizontal=10.dp,vertical=8.dp),
                                        verticalAlignment=Alignment.Top,
                                        horizontalArrangement=Arrangement.spacedBy(8.dp)
                                    ){
                                        Icon(Icons.Outlined.LockOpen,null,tint=if(lightMode.current)Color(0xffb45309) else Color(0xfffbbf24),modifier=Modifier.size(16.dp).padding(top=1.dp))
                                        Text(
                                            "Important: If ${actionAppLabel(rActionApp)} has an app lock (password, PIN, or fingerprint), please remove it so auto-send can work.",
                                            color=if(lightMode.current)Color(0xff78350f) else Color(0xfffde68a),
                                            fontSize=11.sp,
                                            lineHeight=15.sp,
                                            fontWeight=FontWeight.Medium
                                        )
                                    }
                                }
                                if(!c.channel().areNotificationsEnabled())Text("Notifications are disabled.",color=MaterialTheme.colorScheme.error,fontSize=13.sp)
                            }
                            if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error,fontSize=13.sp)
                        }
                    }
                    HorizontalDivider(color=muted.copy(.14f))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        if(existing && !deleting)TextButton({deleting=true}){Text("Delete",color=MaterialTheme.colorScheme.error)}
                        Spacer(Modifier.weight(1f))
                        TextButton({if(deleting)deleting=false else close()},enabled=!loading && !generating){Text("Cancel",color=muted)}
                        Button({
                            when{
                                deleting->{c.removeItem(original);close()}
                                linkMode && webLink(link)==null->issue="Enter an HTTP or HTTPS address."
                                title.isBlank()->issue="Add a title."
                                reminder && due<=System.currentTimeMillis()->issue="Choose a future date and time."
                                reminder && rActionApp.isNotBlank() && buildReminderActionUri(rActionApp,rRecipient,rMessage,title)==null->issue="Pick a valid recipient and enter a message for ${actionAppLabel(rActionApp)}."
                                else->{
                                    val finalMeta=when{
                                        reminder->ReminderMeta(rTemplate,rRepeat,rExtra.trim(),rActionApp,rRecipientName.trim(),rRecipient.trim(),rMessage.trim()).toJson()
                                        ticket && meta.isBlank()->parseTicketInfo(details.ifBlank {summary},title).toJson()
                                        else->meta
                                    }
                                    val value=original.copy(title=title.trim(),summary=summary.trim(),details=details.trim(),meta=finalMeta,due=due,done=false,link=if(linkMode)webLink(link).toString() else "")
                                    val source=uri
                                    loading=true
                                    scope.launch {
                                        try{
                                            val result=if(source==null)value else withContext(Dispatchers.IO){c.copyItem(source,value)}
                                            c.saveItem(result);close(saved=true)
                                        }catch(e:Exception){issue="Unable to save. Check access and the 150 MB file limit."}
                                        finally{loading=false}
                                    }
                                }
                            }
                        },enabled=!loading && !generating,shape=RoundedCornerShape(14.dp),colors=ButtonDefaults.buttonColors(containerColor=if(deleting)MaterialTheme.colorScheme.error else accent,contentColor=if(!deleting && !lightMode.current)Color(0xff121212) else Color.White)){
                            Text(if(deleting)"Remove" else if(loading)"Saving…" else "Save",fontWeight=FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
private fun genericTitle(s:String)=s.substringBeforeLast('.').trim().let {it.isBlank() || it.matches(Regex("""(?i)(?:img|dsc|pxl|screenshot|vid|doc|scan|file|photo|image|saved[-_ ]item|mvimg)?[-_ \d]+"""))}
