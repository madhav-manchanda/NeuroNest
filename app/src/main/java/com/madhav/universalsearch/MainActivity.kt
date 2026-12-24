package com.madhav.universalsearch

import android.content.*
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusChanged
import android.speech.RecognizerIntent
import org.json.JSONArray
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.*

private val ice @Composable get()=green
private val mist @Composable get()=muted
private val white @Composable get()=ink
private val aliases=mapOf("wifi" to "wi-fi","wireless" to "wi-fi","brightness" to "display","volume" to "sound","gps" to "location","power" to "battery saver","flight" to "airplane mode","lock" to "security","internet" to "wi-fi","ringtone" to "sound")
private fun Context.apps()=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
    .filter { it.activityInfo.exported && it.activityInfo.packageName!=packageName }
    .distinctBy { it.activityInfo.packageName+"/"+it.activityInfo.name }
    .map { Hit(it.loadLabel(packageManager).toString().take(120),"Apps",Intent.makeMainActivity(ComponentName(it.activityInfo.packageName,it.activityInfo.name)),"App") }
    .sortedBy { it.title.folded() }

class MainActivity:ComponentActivity(){
    private var light by mutableStateOf(false)
    private var promptAllFiles by mutableStateOf(false)
    private var batterySaverOn by mutableStateOf(false)
    private var activeRefreshHz by mutableStateOf(60f)
    private val batterySaverReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){
            batterySaverOn=isBatterySaverActive()
            activeRefreshHz=applyRefreshRate()
            epoch++
        }
    }
    private val db by lazy { Library.get(this) }
    private var epoch by mutableIntStateOf(0)
    private val permission=registerForActivityResult(RequestMultiplePermissions()){
        epoch++
        if(!prefs.getBoolean("pause",false))db.update()
    }
    private val startupPermissions=registerForActivityResult(RequestMultiplePermissions()){
        epoch++
        if(!prefs.getBoolean("pause",false))db.update()
        if(android.os.Build.VERSION.SDK_INT>=30 && !allFiles() && !prefs.getBoolean("askedAllFiles",false)){
            prefs.edit().putBoolean("askedAllFiles",true).apply()
            promptAllFiles=true
        }
    }
    private val notificationPermission=registerForActivityResult(RequestPermission()){ granted->
        epoch++
        if(!granted)note("Notifications disabled. You can allow them in Settings.")
    }
    private fun notificationsAllowed():Boolean =
        android.os.Build.VERSION.SDK_INT<33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==android.content.pm.PackageManager.PERMISSION_GRANTED
    private fun requiredStartupPermissions():Array<String>{
        val list=mutableListOf(
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.READ_CALENDAR
        )
        if(android.os.Build.VERSION.SDK_INT>=33){
            list+=android.Manifest.permission.READ_MEDIA_IMAGES
            list+=android.Manifest.permission.READ_MEDIA_VIDEO
            list+=android.Manifest.permission.READ_MEDIA_AUDIO
            list+=android.Manifest.permission.POST_NOTIFICATIONS
            if(android.os.Build.VERSION.SDK_INT>=34){
                list+=android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            }
        }else{
            list+=android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return list.filter {
            checkSelfPermission(it)!=android.content.pm.PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
    }
    private fun requestStartupPermissionsIfNeeded(){
        // Requests every runtime permission except Accessibility and Precise reminder times.
        if(prefs.getBoolean("askedStartupPermissions",false)){
            if(android.os.Build.VERSION.SDK_INT>=30 && !allFiles() && !prefs.getBoolean("askedAllFiles",false)){
                prefs.edit().putBoolean("askedAllFiles",true).apply()
                promptAllFiles=true
            }
            return
        }
        val missing=requiredStartupPermissions()
        prefs.edit()
            .putBoolean("askedStartupPermissions",true)
            .putBoolean("askedNotifications",true)
            .putBoolean("askedPhotos",true)
            .putBoolean("askedVideos",true)
            .apply()
        if(missing.isNotEmpty()){
            runCatching {startupPermissions.launch(missing)}
        }else if(android.os.Build.VERSION.SDK_INT>=30 && !allFiles() && !prefs.getBoolean("askedAllFiles",false)){
            prefs.edit().putBoolean("askedAllFiles",true).apply()
            promptAllFiles=true
        }
    }
    private fun triggerAutoUpdateCheck(){
        if(prefs.getBoolean("autoUpdate",true)){
            Thread {runCatching {checkForAppUpdate(notify=true,force=false)}}.start()
        }
    }
    private val picker=registerForActivityResult(OpenDocumentTree()){ tree->
        if(tree!=null)runCatching {
            contentResolver.takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION)
            epoch++
            db.update()
        }.onFailure { note("Unable to keep access to this folder") }
    }
    private fun note(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    override fun onResume(){
        super.onResume()
        batterySaverOn=isBatterySaverActive()
        activeRefreshHz=applyRefreshRate()
        epoch++
        if(!loadConsent().accepted)return
        requestStartupPermissionsIfNeeded()
        schedule()
        scheduleUpdateCheck()
        if(!prefs.getBoolean("pause",false))db.refreshIfNeeded()
        triggerAutoUpdateCheck()
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        batterySaverOn=isBatterySaverActive()
        activeRefreshHz=applyRefreshRate()
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                batterySaverReceiver,
                IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        light=prefs.getBoolean("light",false)
        val initialBars=if(light)androidx.activity.SystemBarStyle.light(0,0) else androidx.activity.SystemBarStyle.dark(0)
        enableEdgeToEdge(initialBars,initialBars)
        setContent {
            val studio=remember { Studio() }
            MaterialTheme(colorScheme=if(light)lightColorScheme(primary=Color(0xff9e0b16)) else darkColorScheme(primary=Color(0xff22f565))){
                CompositionLocalProvider(LocalStudio provides studio,lightMode provides light,LocalTextStyle provides LocalTextStyle.current.copy(fontFamily=bodyFont)){
                    Box(Modifier.fillMaxSize().background(if(light)Color(0xfffff8f4) else Color.Black).onSizeChanged { studio.size=it }.pointerInput(Unit){
                        awaitPointerEventScope { while(true)studio.light=awaitPointerEvent(PointerEventPass.Initial).changes.first().position }
                    }){
                        var consent by remember { mutableStateOf(loadConsent()) }
                        if(!consent.accepted){
                            OnboardingConsentScreen(
                                readOnly=false,
                                onAccept={
                                    saveConsentAccepted()
                                    consent=loadConsent()
                                    requestStartupPermissionsIfNeeded()
                                    schedule()
                                    scheduleUpdateCheck()
                                    if(!prefs.getBoolean("pause",false))db.refreshIfNeeded()
                                    triggerAutoUpdateCheck()
                                }
                            )
                        }else{
                            Screen()
                        }
                        if(promptAllFiles && android.os.Build.VERSION.SDK_INT>=30){
                            AlertDialog(
                                onDismissRequest={promptAllFiles=false},
                                title={Text("Allow all files access?")},
                                text={Text("This lets NeuroNest search PDFs, documents, and files across your device storage. Indexing stays local on your phone. You can skip this and pick folders later in Settings.")},
                                confirmButton={
                                    TextButton({
                                        promptAllFiles=false
                                        runCatching {
                                            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:$packageName")))
                                        }.onFailure {note("Open Settings to allow file access")}
                                    }){Text("Allow")}
                                },
                                dismissButton={TextButton({promptAllFiles=false}){Text("Not now")}}
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy(){
        runCatching {unregisterReceiver(batterySaverReceiver)}
        super.onDestroy()
    }

    @Composable private fun Screen(){
        var options by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        var tab by rememberSaveable { mutableStateOf(intent.getStringExtra("tab")?.takeIf { it in tabs }?:"All") }
        var page by rememberSaveable { mutableStateOf(if(intent.getStringExtra("section")==REMIND)REMIND else "Search") }
        var selectedSaved by remember {mutableStateOf<Saved?>(null)}
        var savedVersion by remember {mutableIntStateOf(0)}
        var profileEpoch by remember {mutableIntStateOf(0)}
        val userProfile=remember(profileEpoch,epoch){loadProfile()}
        val userAvatar by produceState<ImageBitmap?>(null,userProfile.avatarStamp,profileEpoch){
            value=if(userProfile.avatarStamp>0L)withContext(Dispatchers.IO){decodeProfileAvatar()} else null
        }
        val avatarScope=rememberCoroutineScope()
        val avatarPicker=rememberLauncherForActivityResult(OpenDocument()){selected->
            if(selected!=null){
                avatarScope.launch {
                    val ok=withContext(Dispatchers.IO){saveProfileAvatar(selected)}
                    if(ok){
                        profileEpoch++
                        note("Profile photo updated")
                    }else note("Could not load that image")
                }
            }
        }
        val personal=remember(savedVersion,epoch){savedItems()}
        var focused by remember {mutableStateOf(false)}
        val manager=androidx.compose.ui.platform.LocalFocusManager.current
        val keyboardOpen=WindowInsets.ime.getBottom(LocalDensity.current)>0
        LaunchedEffect(keyboardOpen){if(!keyboardOpen && focused && query.isBlank())manager.clearFocus()}
        val speech=rememberLauncherForActivityResult(StartActivityForResult()){r->
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {query=it.take(180)}
        }
        fun strings(key:String):List<String>{
            val values=JSONArray(prefs.getString(key,"[]")?:"[]")
            return List(values.length()){values.getString(it)}
        }
        var recents by remember {mutableStateOf(strings("recent"))}
        var pinned by remember {mutableStateOf(strings("pins"))}
        fun saveList(key:String,items:List<String>){prefs.edit().putString(key,JSONArray(items).toString()).apply()}
        val pinPicker=rememberLauncherForActivityResult(OpenDocument()){selected->
            if(selected!=null){
                runCatching {contentResolver.takePersistableUriPermission(selected,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                val key=selected.toString()
                pinned=(listOf(key)+pinned).distinct().take(2)
                saveList("pins",pinned)
            }
        }
        fun launchPinPicker(){
            runCatching {pinPicker.launch(arrayOf("*/*"))}
                .onFailure {note("File picker unavailable")}
        }
        fun record(){
            if(query.isBlank() || tab=="Web" || !prefs.getBoolean("history",true))return
            recents=(listOf(query)+recents).distinct().take(8)
            saveList("recent",recents)
        }
        val pins by produceState(emptyList<Hit>(),pinned,db.revision,epoch){
            value=if(pinned.isEmpty())emptyList() else withContext(Dispatchers.IO){
                val indexed=db.search("","Files",Int.MAX_VALUE).associateBy {it.intent.dataString}
                pinned.mapNotNull {raw->
                    indexed[raw] ?: runCatching {
                        val u=Uri.parse(raw)
                        val name=contentResolver.query(u,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)
                            ?.use {if(it.moveToFirst())it.getString(0) else null}
                            ?.takeIf {it.isNotBlank()}
                            ?:u.lastPathSegment?.substringAfterLast('/')
                            ?:"Pinned file"
                        val mime=contentResolver.getType(u).orEmpty()
                        val detail=when{
                            mime.startsWith("image/")->"Photo"
                            mime=="application/pdf"->"PDF document"
                            mime.isNotBlank()->mime.substringAfter('/').uppercase()
                            else->"File"
                        }
                        Hit(name,"Files",view(u),detail)
                    }.getOrNull()
                }
            }
        }
        var submitted by rememberSaveable { mutableStateOf("") }
        var typedWeb by remember { mutableStateOf(false) }
        fun searchWeb(text:String){
            if(text.isBlank())return
            submitted=text.trim()
            query=submitted
            tab="Web"
            typedWeb=false
            manager.clearFocus()
        }
        var confirm by remember { mutableStateOf<Pair<String,()->Unit>?>(null) }
        val focus=remember { FocusRequester() }
        val list=rememberLazyListState()
        var limit by remember { mutableIntStateOf(60) }
        var hits by remember { mutableStateOf(emptyList<Hit>()) }
        var busy by remember { mutableStateOf(true) }
        val apps by produceState(emptyList<Hit>(),epoch){ value=withContext(Dispatchers.IO){runCatching { apps() }.getOrDefault(emptyList())} }
        val q=query.folded().take(180)
        var manual by remember(q,tab){mutableStateOf(false)}
        val documentQuery=remember(q,tab,manual){
            if((tab=="All" || tab=="Files") && q.isNotBlank())
                DocumentQuery(q).takeIf {tab=="Files" || manual || it.question || it.roll!=null || it.tokens.size>=2}
            else null
        }
        DisposableEffect(Unit){
            val handler=android.os.Handler(android.os.Looper.getMainLooper())
            val change=Runnable {if(!prefs.getBoolean("pause",false) && !db.status.startsWith("Updating"))db.update()}
            val observer=object:android.database.ContentObserver(handler){
                override fun onChange(selfChange:Boolean){handler.removeCallbacks(change);handler.postDelayed(change,1800)}
            }
            runCatching { contentResolver.registerContentObserver(android.provider.MediaStore.Files.getContentUri("external"),true,observer) }
            onDispose{handler.removeCallbacks(change);contentResolver.unregisterContentObserver(observer)}
        }
        var preview by remember(documentQuery,epoch){mutableStateOf<Finding?>(null)}
        var retry by remember {mutableIntStateOf(0)}
        var report by remember(documentQuery,retry,epoch){mutableStateOf(Report())}
        LaunchedEffect(documentQuery,options,epoch,retry,db.revision){
            if(documentQuery==null || options)return@LaunchedEffect
            report=Report()
            delay(if(documentQuery.roll!=null)90 else 175)
            report=try {
                lookup(documentQuery){report=it}
            } catch(e:CancellationException){throw e}
              catch(e:Exception){Report(skipped=1,running=false)}
        }
        fun launch(i:Intent){runCatching { startActivity(i) }.onFailure { note("Unavailable. Check access or install a compatible app.") }}
        fun open(h:Hit){
            record()
            if(h.kind=="Actions")confirm="Open ${h.title} settings?" to { launch(h.intent) }
            else launch(h.intent)
        }
        fun fileAccess(){
            if(android.os.Build.VERSION.SDK_INT>=30){
                confirm="Allow access to all shared files? Android grants broad read and write access. Search indexes names and text excerpts on this phone. You can also choose individual folders in Sources." to {
                    launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:$packageName")))
                }
            } else picker.launch(null)
        }
        fun set(key:String,value:Boolean){
            prefs.edit().putBoolean(key,value).apply()
            epoch++
            schedule()
            if(key!="suggest")db.update()
        }
        LaunchedEffect(q,tab){limit=60;list.scrollToItem(0)}
        LaunchedEffect(q,tab,apps,db.revision,epoch,limit,options){
            hits=emptyList()
            busy=true
            if(options || tab=="Web" || (tab=="All" && q.isEmpty())){busy=false;return@LaunchedEffect}
            delay(100)
            val pool=apps
            val max=limit
            val filter=tab
            hits=try { withContext(Dispatchers.IO){
                val direct=pool+controls.map { Hit(it.key,"Actions",Intent(it.value),"System settings") }
                val tokens=q.split(" ")
                val ranked=direct.filter { hit->
                    (filter=="All" || hit.kind==filter) && tokens.all { token ->
                        hit.title.folded().contains(token) || (hit.kind=="Actions" && aliases[token]==hit.title.lowercase())
                    }
                }.sortedBy { if(it.title.folded().startsWith(q))0 else 1 }
                val local=if(filter=="Apps" || filter=="Actions")emptyList() else db.search(q,filter,max+1)
                (ranked+local).sortedBy { if(q.isEmpty())0 else if(it.title.folded()==q)0 else if(it.title.folded().startsWith(q))1 else 2 }.take(max+1)
            } } catch(e:CancellationException){throw e} catch(e:Exception){note("Search interrupted. Try updating the index.");emptyList()}
            busy=false
        }
        LaunchedEffect(Unit){if(intent.hasExtra("tab")&&!options && submitted.isBlank())focus.requestFocus()}
        fun go(dest:String){
            manager.clearFocus()
            page=if(dest in pages || dest in listOf("Widgets","Profile"))dest else "Search"
            selectedSaved=null
            options=dest=="Sources"
            query="";submitted="";typedWeb=false
            tab=when(dest){
                "Docs"->"Files"
                "Photos"->"Media"
                "Contacts"->"People"
                "Actions"->"Actions"
                else->"All"
            }
            if(dest=="Downloads")launch(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
            if(dest=="Settings")launch(Intent(Settings.ACTION_SETTINGS))
        }
        BackHandler(page!="Search" || options || focused || query.isNotEmpty() || tab!="All"){
            if(page!="Search" || options){go("Search");return@BackHandler}
            if(focused && query.isEmpty()){manager.clearFocus();return@BackHandler}
            if(options)options=false else if(submitted.isNotEmpty())submitted="" else if(query.isNotEmpty())query="" else tab="All"
        }
        preview?.let { source->SourcePreview(source,{preview=null}){launch(view(source.uri))} }
        confirm?.let { (title,action)->AlertDialog(onDismissRequest={confirm=null},title={Text(title)},confirmButton={TextButton({confirm=null;action()}){Text("Continue")}},dismissButton={TextButton({confirm=null}){Text("Cancel")}}) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal=16.dp)){
            if(submitted.isNotBlank()){
                key(submitted){Results(submitted){submitted=""}}
                return@Column
            }
            TopLine(if(options)"Settings" else if(page=="Search")"NeuroNest" else page,::go,userProfile.name,userAvatar)
            Column(Modifier.weight(1f)){
            if(page in listOf(SPACE,TICKETS,REMIND)){
                key(page){CollectionPage(page,personal,selectedSaved){savedVersion++;selectedSaved=null}}
            }else if(page=="Profile"){
                ProfilePage(
                    profile=userProfile,
                    avatar=userAvatar,
                    onSaveName={newName->
                        saveProfileName(newName)
                        profileEpoch++
                    },
                    onPickPhoto={
                        runCatching {avatarPicker.launch(arrayOf("image/*"))}
                            .onFailure {note("Photo picker unavailable")}
                    },
                    onRemovePhoto={
                        removeProfileAvatar()
                        profileEpoch++
                        note("Profile photo removed")
                    }
                )
            }else if(page=="Widgets"){
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Label("Tap NeuroNest for results over your home screen. Choose the separate shortcut below.")
                    tabs.drop(1).forEach {t->
                        val current=remember(epoch){prefs.getString("shortcut","Actions")}
                        Option(t,if(t==current)"Selected" else "Choose"){prefs.edit().putString("shortcut",t).apply();refreshWidgets();epoch++}
                    }
                    Option("Add search widget","Add"){
                        val wm=android.appwidget.AppWidgetManager.getInstance(this@MainActivity)
                        if(wm.isRequestPinAppWidgetSupported)wm.requestPinAppWidget(ComponentName(this@MainActivity,SearchWidget::class.java),null,null)
                        else note("Use Widgets on your home screen")
                    }
                }
            }else if(options){
                val refresh=epoch
                val roots=remember(refresh){folders}
                val paused=prefs.getBoolean("pause",false)
                LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=24.dp)){
                    item { Label("App & controls") }
                    item { Option("Actions","Device controls"){go("Actions")} }
                    item { Option("Widgets","Home screen"){go("Widgets")} }
                    item { Option("Profile",userProfile.name.ifBlank {"Set name"}){go("Profile")} }
                    item {
                        val historyOn=remember(refresh){prefs.getBoolean("history",true)}
                        Option("Recent searches",if(historyOn)"On" else "Off"){
                            val next=!historyOn
                            prefs.edit().putBoolean("history",next).apply()
                            if(!next){recents=emptyList();saveList("recent",recents)}
                            epoch++
                        }
                    }
                    item {
                        Option("Pinned files",if(pinned.isEmpty())"None" else "Clear"){
                            if(pinned.isNotEmpty()){
                                pinned=emptyList();saveList("pins",pinned)
                                note("Pinned files cleared")
                            }
                        }
                    }
                    item { Label("Display refresh rate") }
                    item {
                        val selectedMode=remember(refresh){prefs.getString("refreshMode",REFRESH_MODE_AUTO)?:REFRESH_MODE_AUTO}
                        val autoDrop30=remember(refresh){prefs.getBoolean("batterySaver30fps",true)}
                        val optionsList=remember {buildRefreshOptions(supportedRefreshRatesHz())}
                        val statusText=if(batterySaverOn && autoDrop30)"Battery saver active · capped at 30 fps"
                            else "Target: ${activeRefreshHz.toInt()} Hz"
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Label(statusText)
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                optionsList.forEach { opt->
                                    Chip(opt.label,selectedMode==opt.id){
                                        prefs.edit().putString("refreshMode",opt.id).apply()
                                        activeRefreshHz=applyRefreshRate(opt.id,autoDrop30)
                                        epoch++
                                    }
                                }
                            }
                            Option("Battery saver 30 fps",if(autoDrop30)"Auto" else "Off"){
                                val next=!autoDrop30
                                prefs.edit().putBoolean("batterySaver30fps",next).apply()
                                activeRefreshHz=applyRefreshRate(selectedMode,next)
                                epoch++
                            }
                        }
                    }
                    item { Label("On this device  ·  "+db.status) }
                    item { Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Chip(if(paused)"Resume" else "Pause",false){set("pause",!paused)}
                        Chip("Rebuild",false){prefs.edit().putBoolean("pause",false).apply();schedule();db.update(true){db.update()};epoch++}
                        Chip("Clear",false){confirm="Clear the local index and pause updates?" to {set("pause",true);db.update(true)}}
                    }}
                    items(sources.keys.toList()){ key->
                        val on=remember(refresh){allowed(key)}
                        Option(key,if(on)"Enabled" else "Off"){
                            if(!on && !granted(key)){
                                prefs.edit().putBoolean("asked$key",true).apply()
                                val request=mutableListOf(sources.getValue(key))
                                if(android.os.Build.VERSION.SDK_INT>=34 && key in listOf("Photos","Videos"))request+=android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                                permission.launch(request.toTypedArray())
                            }
                            set(key,!on)
                        }
                    }
                    if(android.os.Build.VERSION.SDK_INT>=31)item {
                        val exact=remember(refresh){runCatching {getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms()==true}.getOrDefault(false)}
                        Option("Precise reminder times",if(exact)"Allowed" else "Allow"){
                            runCatching {startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName")))}
                                .onFailure {launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}
                        }
                    }
                    item {
                        val autoSendOn=remember(refresh){AutoSendService.isEnabled(this@MainActivity)}
                        Option("Auto-send messages",if(autoSendOn)"Enabled" else "Enable"){
                            runCatching {startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
                                .onFailure {launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}
                        }
                    }
                    item {
                        val notifOn=remember(refresh){notificationsAllowed()}
                        Option("Notifications",if(notifOn)"Allowed" else "Allow"){
                            if(android.os.Build.VERSION.SDK_INT>=33 && !notifOn && !prefs.getBoolean("askedNotifications",false)){
                                prefs.edit().putBoolean("askedNotifications",true).apply()
                                runCatching {notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)}
                            }else{
                                runCatching {
                                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
                                }.onFailure {launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}
                            }
                        }
                    }
                    item { Label("Updates  ·  v${remember {currentVersionName()}}  ·  every $UPDATE_INTERVAL_DAYS days") }
                    item {
                        val autoUpd=remember(refresh){prefs.getBoolean("autoUpdate",true)}
                        Option("Auto-check for updates",if(autoUpd)"Every $UPDATE_INTERVAL_DAYS days" else "Off"){
                            prefs.edit().putBoolean("autoUpdate",!autoUpd).apply()
                            scheduleUpdateCheck()
                            epoch++
                        }
                    }
                    item {
                        var checkingUpd by remember {mutableStateOf(false)}
                        var foundUpd by remember {mutableStateOf<UpdateInfo?>(null)}
                        val cachedUpd=remember(refresh){storedUpdate()}
                        val activeUpd=foundUpd?:cachedUpd
                        val scope=rememberCoroutineScope()
                        Option(
                            if(activeUpd?.hasUpdate==true)"Update available · v${activeUpd.version}" else "Check for updates",
                            if(checkingUpd)"Checking…" else if(activeUpd?.hasUpdate==true)"Download" else "Check"
                        ){
                            if(activeUpd?.hasUpdate==true){
                                launch(Intent(Intent.ACTION_VIEW,Uri.parse(activeUpd.downloadUrl)))
                            }else if(!checkingUpd){
                                checkingUpd=true
                                scope.launch {
                                    val res=withContext(Dispatchers.IO){checkForAppUpdate(notify=true,force=true)}
                                    checkingUpd=false
                                    res.onSuccess {info->
                                        foundUpd=info
                                        if(info.hasUpdate){
                                            note("Update v${info.version} available")
                                        }else{
                                            note("You're on the latest version (v${currentVersionName()})")
                                        }
                                    }.onFailure {
                                        note("Could not check updates right now")
                                    }
                                    epoch++
                                }
                            }
                        }
                    }
                    item { Option("Android permissions","Manage"){launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))} }
                    item { Label("Folders  ·  names and text excerpts") }
                    if(android.os.Build.VERSION.SDK_INT>=30)item {Option("All files access",if(remember(refresh){allFiles()})"Manage" else "Allow"){fileAccess()} }
                    items(roots){ tree->Option(tree.lastPathSegment.orEmpty(),"Remove"){
                        runCatching {contentResolver.releasePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                        epoch++;db.update()
                    }}
                    item { Option("Choose a folder","Add"){runCatching{picker.launch(null)}.onFailure {note("Folder picker unavailable")}} }
                    item { Label("Photo text requires photo access. Recognition runs locally and may use extra battery.") }
                    item { Option("Read photo text",if(remember(refresh){prefs.getBoolean("ocr",false)})"Enabled" else "Off"){set("ocr",!prefs.getBoolean("ocr",false))} }
                    item { Label("Online suggestions send what you type in Web to Google. Device searches stay local until you tap Search the web.") }
                    item { val on=remember(refresh){prefs.getBoolean("suggest",true)}
                        Option("Online suggestions in Web",if(on)"Enabled" else "Off"){set("suggest",!on)}
                    }
                    item { Label("Home screen widget shortcut") }
                    item { Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        tabs.drop(1).forEach { name->Chip(name,remember(refresh){prefs.getString("shortcut","Actions")}==name){
                            prefs.edit().putString("shortcut",name).apply();refreshWidgets();epoch++
                        }}
                    }}
                    item {
                        val verName=remember {currentVersionName()}
                        val verCode=remember {
                            runCatching {
                                val info=packageManager.getPackageInfo(packageName,0)
                                if(android.os.Build.VERSION.SDK_INT>=28)info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
                            }.getOrDefault(0L)
                        }
                        var showCredits by remember {mutableStateOf(false)}
                        var showConsent by remember {mutableStateOf(false)}
                        val consentInfo=remember(refresh){loadConsent()}
                        if(showConsent){
                            androidx.compose.ui.window.Dialog(
                                onDismissRequest={showConsent=false},
                                properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)
                            ){
                                OnboardingConsentScreen(
                                    readOnly=true,
                                    acceptedAt=consentInfo.acceptedAt,
                                    onClose={showConsent=false}
                                )
                            }
                        }
                        if(showCredits){
                            val modelNotes=remember {
                                runCatching {assets.open("MODELS.txt").bufferedReader().use {it.readText()}}.getOrDefault("See repository LICENSE and assets/MODELS.txt.")
                            }
                            AlertDialog(
                                onDismissRequest={showCredits=false},
                                title={Text("Licenses & Credits")},
                                text={
                                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                        Text("NeuroNest v$verName (build $verCode)",fontWeight=FontWeight.Bold)
                                        Text("Released under the MIT License.\nCopyright (c) 2026 NeuroNest contributors.")
                                        HorizontalDivider()
                                        Text(modelNotes,fontSize=12.sp)
                                        Text("Fonts: Doto & Instrument Sans (SIL Open Font License 1.1).",fontSize=12.sp)
                                        Text("Google ML Kit Text Recognition & Image Labeling.",fontSize=12.sp)
                                    }
                                },
                                confirmButton={TextButton({showCredits=false}){Text("Close")}}
                            )
                        }
                        Column(verticalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.padding(top=6.dp)){
                            Label("About app")
                            Panel(22,Modifier.fillMaxWidth()){
                                Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                                    Image(
                                        painter=androidx.compose.ui.res.painterResource(R.drawable.mark),
                                        contentDescription="NeuroNest",
                                        modifier=Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
                                    )
                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                        Text("NeuroNest",color=white,fontFamily=dotFont,fontSize=19.sp,fontWeight=FontWeight.SemiBold)
                                        Text("Version $verName · Build $verCode",color=ice,fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                                        Text("Private, on-device universal search, Mind Space, tickets & reminders.",color=mist,fontSize=12.sp,lineHeight=16.sp)
                                    }
                                }
                            }
                            Option("Source code","GitHub"){launch(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/$UPDATE_REPO")))}
                            Option("Release notes","View"){launch(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/$UPDATE_REPO/releases")))}
                            Option("Report an issue","Open"){launch(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/$UPDATE_REPO/issues")))}
                            Option("Open-source licenses","Credits"){showCredits=true}
                            Option("Privacy & terms",if(consentInfo.accepted)"Agreed ✓" else "Review"){showConsent=true}
                            if(consentInfo.accepted && consentInfo.acceptedAt>0L){
                                Label("You agreed on ${displayTime(consentInfo.acceptedAt)} that data stays local, permissions are granted by you, and the owner is not responsible.")
                            }
                            Option("License","MIT"){launch(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/$UPDATE_REPO/blob/main/LICENSE")))}
                        }
                    }
                }
            } else {
                val ocrOn=remember(epoch){prefs.getBoolean("ocr",false)}
                var ocrHintDismissed by remember {mutableStateOf(false)}
                val showOcrHint=!ocrOn && !ocrHintDismissed && tab!="Web" && (focused || query.isNotBlank())
                Panel(32,Modifier.fillMaxWidth().padding(bottom=if(showOcrHint)8.dp else 16.dp)){
                    Row(Modifier.padding(horizontal=16.dp,vertical=8.dp).heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically){
                        Icon(Icons.Outlined.Search,null,Modifier.size(24.dp),tint=ink)
                        BasicTextField(query,{query=it.take(180);submitted="";typedWeb=tab=="Web"},Modifier.padding(start=12.dp).weight(1f).onFocusChanged{focused=it.isFocused}.focusRequester(focus),singleLine=true,
                            textStyle=MaterialTheme.typography.bodyLarge.copy(fontFamily=dotFont,color=white,fontSize=16.sp),cursorBrush=SolidColor(ice),
                            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search,autoCorrectEnabled=false,keyboardType=KeyboardType.Text),
                            keyboardActions=KeyboardActions(onSearch={record();if(documentQuery!=null){manager.clearFocus();if(!report.running && report.answers.isEmpty())retry++} else if(tab=="Web")searchWeb(query) else if(tab=="All" && !busy && hits.isEmpty() && q.isNotBlank()){manual=true;manager.clearFocus()} else if(!busy && q.isNotBlank())hits.firstOrNull()?.let{open(it)}}),
                            decorationBox={inner->Box{if(query.isEmpty())Text(if(tab=="Web")"Search Google" else "Search apps, files...",fontFamily=dotFont,color=mist.copy(.75f),fontSize=16.sp);inner()}})
                        if(query.isNotEmpty())IconButton({query="";submitted="";typedWeb=false},Modifier.size(36.dp)){Icon(Icons.Outlined.Close,"Clear",tint=muted,modifier=Modifier.size(20.dp))}
                        else IconButton({
                            runCatching {speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))}.onFailure {note("Voice recognition unavailable")}
                        },Modifier.size(40.dp).background(tileHigh,androidx.compose.foundation.shape.CircleShape)){Icon(Icons.Outlined.Mic,"Voice search",tint=muted,modifier=Modifier.size(22.dp))}
                    }
                }
                if(showOcrHint){
                    Row(
                        Modifier.fillMaxWidth().padding(bottom=8.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(card)
                            .border(1.dp,ice.copy(.30f),RoundedCornerShape(16.dp))
                            .padding(start=12.dp,end=6.dp,top=6.dp,bottom=6.dp),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(8.dp)
                    ){
                        Icon(Icons.Outlined.DocumentScanner,null,tint=ice,modifier=Modifier.size(18.dp))
                        Text(
                            "Read photo text is off. Enable to search text inside photos.",
                            color=mist,
                            fontSize=12.sp,
                            lineHeight=16.sp,
                            modifier=Modifier.weight(1f)
                        )
                        TextButton({
                            val photoKey=if(android.os.Build.VERSION.SDK_INT>=33)"Photos" else "Media"
                            if(!granted(photoKey)){
                                prefs.edit().putBoolean("asked$photoKey",true).apply()
                                val req=mutableListOf(sources.getValue(photoKey))
                                if(android.os.Build.VERSION.SDK_INT>=34)req+=android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                                permission.launch(req.toTypedArray())
                            }
                            set("ocr",true)
                            note("Read photo text enabled")
                        },contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp)){
                            Text("Enable",color=ice,fontWeight=FontWeight.Bold,fontSize=12.sp)
                        }
                        IconButton({ocrHintDismissed=true},Modifier.size(28.dp)){
                            Icon(Icons.Outlined.Close,"Dismiss",tint=muted,modifier=Modifier.size(15.dp))
                        }
                    }
                }
                if(query.isBlank() && tab=="All" && !keyboardOpen){
                    Deck(db.status,recents,pins,::go,{
                        val clip=getSystemService(ClipboardManager::class.java).primaryClip
                        val value=if(clip!=null && clip.itemCount>0)clip.getItemAt(0).text?.toString() else null
                        if(!value.isNullOrBlank())query=value.take(180) else note("No text to paste")
                    },{query=it},{recents=if(it.isBlank())emptyList() else recents-it;saveList("recent",recents)},::open,::launchPinPicker,{uriStr->
                        pinned=pinned-uriStr
                        saveList("pins",pinned)
                    })
                }else{
                Row(Modifier.padding(top=12.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    tabs.forEach { name-> Chip(name,name==tab){tab=name;submitted="";typedWeb=false;if(name=="Web")focus.requestFocus()} }
                }
                if(tab=="Web"){
                    run {
                        val online=prefs.getBoolean("suggest",true)
                        val ideas=suggestions(query.trim(),typedWeb && online)
                        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(vertical=12.dp)){
                            if(q.isNotBlank())item { Option("Search Google","Search"){searchWeb(query)} }
                            item {Label(if(online)"Suggestions  ·  typing here uses Google" else "Suggested searches")}
                            items(ideas){ idea->Option(idea,"Search"){searchWeb(idea)} }
                        }
                    }
                } else LazyColumn(state=list,verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=14.dp)){
                    if(q.isNotBlank() && tab=="All")items(personal.filter{it.matches(q)}.take(6)){v->SavedCard(v){go(v.kind);selectedSaved=v}}
                    if(documentQuery!=null){
                        item {
                            if(report.note.isNotBlank())Label(report.note)
                            val hasLive=report.answers.any {it.file=="Contacts" || it.file=="Calendar"}
                            Label(if(report.running)"Searching your device…" else if(report.skipped>0)"Index unavailable" else if(db.status.startsWith("Updating") && report.answers.isEmpty())"Index updating  ·  "+db.status.substringAfter("·","").trim() else if(hasLive)"From your device" else "From your documents")
                            if(report.running)LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        val displayAnswers=if(report.answers.any {it.proof.answer.isNotBlank()})report.answers.filter {it.proof.answer.isNotBlank()} else report.answers
                        if(displayAnswers.size>1)item{Label("Multiple matches · check the source")}
                        items(displayAnswers){finding->
                            Panel(22,Modifier.fillMaxWidth()){
                                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                    Text(finding.proof.label,color=if(finding.proof.answer.isNotBlank())ice else mist,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                                    if(finding.proof.answer.isNotEmpty())androidx.compose.foundation.text.selection.SelectionContainer {
                                        Text(finding.proof.answer,color=ice,fontWeight=FontWeight.Bold,fontSize=if(finding.proof.answer.length<22)26.sp else 18.sp)
                                    }
                                    finding.linked?.let { first->
                                        Text(first.proof.excerpt.replace("\t","  ·  "),color=white)
                                        Text(first.file+"  ·  "+first.where,color=mist,fontSize=13.sp)
                                        TextButton({record();manager.clearFocus();preview=first}){Text("View first source")}
                                    }
                                    Text(finding.proof.excerpt.replace("\t","  ·  "),color=white,maxLines=5,overflow=TextOverflow.Ellipsis)
                                    Text(finding.file+"  ·  "+finding.where,color=mist,fontSize=13.sp)
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                        if(finding.file=="Contacts" && finding.proof.label=="Phone number" && finding.proof.answer.isNotBlank()){
                                            TextButton({
                                                record();manager.clearFocus()
                                                launch(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+Uri.encode(finding.proof.answer))))
                                            }){Text("Call")}
                                        }
                                        if(finding.file=="Contacts" && finding.proof.label=="Email address" && finding.proof.answer.isNotBlank()){
                                            TextButton({
                                                record();manager.clearFocus()
                                                launch(Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:"+Uri.encode(finding.proof.answer))))
                                            }){Text("Email")}
                                        }
                                        TextButton({
                                            record();manager.clearFocus()
                                            if(finding.file=="Contacts" || finding.file=="Calendar")launch(Intent(Intent.ACTION_VIEW,finding.uri))
                                            else preview=finding
                                        }){Text(when{
                                            finding.linked!=null->"View second source"
                                            finding.file=="Contacts"->"Open contact"
                                            finding.file=="Calendar"->"Open event"
                                            else->"View source"
                                        })}
                                    }
                                }
                            }
                        }
                        if(!report.running && report.answers.isEmpty())item { Label(if(db.status.startsWith("Updating"))"Still indexing documents. Results will appear automatically." else "No matching passage found. Try fewer words or check file access.") }
                        if(tab!="Files" && !allFiles())item{Option("Search shared files","Allow"){fileAccess()}}
                        if(!report.running && !db.status.startsWith("Updating") && report.answers.isEmpty())item{Option("Document access","Sources"){go("Sources")}}
                        item {Label("Meaning search runs on this device. Check possible answers against their sources.")}
                    } else if(q.isNotBlank() && tab=="All"){
                        item{Option("Search inside files","Check"){manual=true;manager.clearFocus()}}
                    }
                    if(query.isBlank() && tab=="All")item {Label("Type to search this device or select Web.")} else if(documentQuery==null || hits.isNotEmpty())item { Label(if(busy)"Searching…" else if(query.isBlank())"Explore   /   "+db.status else if(hits.size==1)"1 match" else "${minOf(hits.size,limit)}${if(hits.size>limit)"+" else ""} matches") }
                    if(tab=="Files" && !allFiles())item{Option("Search shared files","Allow"){fileAccess()}}
                    if(q.isNotBlank() && tab=="All"){
                        item { Option("Search the web","Google"){searchWeb(query)} }
                        if(documentQuery==null && !busy && hits.isEmpty())item {
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                suggestions(query.trim(),false).forEach { idea->Chip(idea,false){searchWeb(idea)} }
                            }
                        }
                    }
                    if(documentQuery==null && !busy && hits.isEmpty() && tab!="All")item { Option("No matches · check sources","Manage"){options=true} }
                    items(hits.take(limit)){ hit->
                        Panel(23,Modifier.fillMaxWidth().clickable {open(hit)}){
                            Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                                val icon by produceState<ImageBitmap?>(null,hit.intent.component){
                                    value=null
                                    if(hit.kind=="Apps")value=withContext(Dispatchers.IO){runCatching{packageManager.getActivityIcon(hit.intent).toBitmap(112,112).asImageBitmap()}.getOrNull()}
                                }
                                Box(Modifier.size(42.dp).background(Color.White.copy(.11f),RoundedCornerShape(15.dp)),contentAlignment=Alignment.Center){
                                    icon?.let { Image(it,null,Modifier.fillMaxSize()) }?:Text(hit.title.take(1).uppercase(),color=white,fontSize=20.sp)
                                }
                                Column(Modifier.weight(1f).padding(horizontal=13.dp)){
                                    Text(hit.title,color=white,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                                    Text(hit.detail,color=mist,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                                }
                                if(hit.kind=="Files")IconButton({
                                    val id=hit.intent.dataString?:return@IconButton
                                    pinned=if(id in pinned)pinned-id else (listOf(id)+pinned).take(2)
                                    saveList("pins",pinned)
                                }){Icon(Icons.Outlined.PushPin,"Pin file",tint=if(hit.intent.dataString in pinned)green else muted)}
                                else Text("↗",color=mist,fontSize=18.sp)
                            }
                        }
                    }
                    if(hits.size>limit)item { Chip("Show more",false){limit+=60} }
                }
                }
            }
            }
            if(WindowInsets.ime.getBottom(LocalDensity.current)==0)Dock(if(options || page !in pages)"Search" else page,::go)
        }
    }
}

@Composable fun Panel(radius:Int,modifier:Modifier,body:@Composable ()->Unit){
    val shape=RoundedCornerShape(radius.dp)
    Box(modifier.shadow(4.dp,shape).clip(shape).glass(radius.dp).border(1.dp,Brush.linearGradient(listOf(Color.White.copy(.55f),Color.White.copy(.09f),Color.White.copy(.34f))),shape)){body()}
}
@Composable fun Chip(text:String,active:Boolean,click:()->Unit){
    Panel(24,Modifier.clickable(onClick=click)){
        Text(text,Modifier.background(if(active)ice else Color.Transparent).padding(horizontal=16.dp,vertical=11.dp),color=if(active && !lightMode.current)Color(0xff122140) else white,fontSize=14.sp,fontWeight=FontWeight.Medium)
    }
}
@Composable fun Label(text:String){ Text(text,Modifier.padding(5.dp),color=mist,fontSize=14.sp) }
@Composable private fun Option(title:String,action:String,click:()->Unit){
    Panel(20,Modifier.fillMaxWidth().clickable(onClick=click)){
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){
            Text(title,Modifier.weight(1f),color=white)
            Text(action,color=ice,fontWeight=FontWeight.Bold)
        }
    }
}
