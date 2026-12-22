package com.madhav.universalsearch

import android.content.*
import android.net.Uri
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

private val ice=Color(0xffa2f6ff)
private val mist=Color(0xffdde6ff)
private val white=Color.White
private val aliases=mapOf("wifi" to "wi-fi","wireless" to "wi-fi","brightness" to "display","volume" to "sound","gps" to "location","power" to "battery saver","flight" to "airplane mode","lock" to "security","internet" to "wi-fi","ringtone" to "sound")
private fun Context.apps()=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
    .filter { it.activityInfo.exported && it.activityInfo.packageName!=packageName }
    .distinctBy { it.activityInfo.packageName+"/"+it.activityInfo.name }
    .map { Hit(it.loadLabel(packageManager).toString().take(120),"Apps",Intent.makeMainActivity(ComponentName(it.activityInfo.packageName,it.activityInfo.name)),"App") }
    .sortedBy { it.title.folded() }

class MainActivity:ComponentActivity(){
    private val db by lazy { Library.get(this) }
    private var epoch by mutableIntStateOf(0)
    private val permission=registerForActivityResult(RequestMultiplePermissions()){ epoch++ }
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
        epoch++
        schedule()
        if(!prefs.getBoolean("pause",false))db.update()
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0),androidx.activity.SystemBarStyle.dark(0))
        setContent {
            val studio=remember { Studio() }
            MaterialTheme(colorScheme=darkColorScheme(primary=ice)){
                CompositionLocalProvider(LocalStudio provides studio){
                    Box(Modifier.fillMaxSize().background(Color(0xff15163a)).onSizeChanged { studio.size=it }.glass((-1).dp).pointerInput(Unit){
                        awaitPointerEventScope { while(true)studio.light=awaitPointerEvent(PointerEventPass.Initial).changes.first().position }
                    }){
                        Screen()
                    }
                }
            }
        }
    }

    @Composable private fun Screen(){
        var options by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        var tab by rememberSaveable { mutableStateOf(intent.getStringExtra("tab")?.takeIf { it in tabs }?:"All") }
        var submitted by rememberSaveable { mutableStateOf("") }
        var typedWeb by remember { mutableStateOf(false) }
        val manager=androidx.compose.ui.platform.LocalFocusManager.current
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
        var preview by remember(documentQuery,epoch){mutableStateOf<Finding?>(null)}
        var retry by remember {mutableIntStateOf(0)}
        var report by remember(documentQuery,retry,epoch){mutableStateOf(Report())}
        LaunchedEffect(documentQuery,options,epoch,retry,db.revision){
            if(documentQuery==null || options)return@LaunchedEffect
            report=Report()
            delay(600)
            report=try {
                lookup(documentQuery){report=it}
            } catch(e:CancellationException){throw e}
              catch(e:Exception){Report(skipped=1,running=false)}
        }
        fun launch(i:Intent){runCatching { startActivity(i) }.onFailure { note("Unavailable. Check access or install a compatible app.") }}
        fun open(h:Hit){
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
            if(options || tab=="Web")return@LaunchedEffect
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
        BackHandler(options || query.isNotEmpty() || tab!="All"){
            if(options)options=false else if(submitted.isNotEmpty())submitted="" else if(query.isNotEmpty())query="" else tab="All"
        }
        preview?.let { source->SourcePreview(source,{preview=null}){launch(view(source.uri))} }
        confirm?.let { (title,action)->AlertDialog(onDismissRequest={confirm=null},title={Text(title)},confirmButton={TextButton({confirm=null;action()}){Text("Continue")}},dismissButton={TextButton({confirm=null}){Text("Cancel")}}) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal=18.dp)){
            if(submitted.isNotBlank()){
                key(submitted){Results(submitted){submitted=""}}
                return@Column
            }
            Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                Text(if(options)"Sources" else if(tab=="Web")"Web" else "Universal",Modifier.weight(1f),color=white,fontSize=29.sp,fontWeight=FontWeight.SemiBold)
                Chip(if(options)"Done" else "Sources",false){options=!options}
            }
            if(options){
                val refresh=epoch
                val roots=remember(refresh){folders}
                val paused=prefs.getBoolean("pause",false)
                LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(bottom=24.dp)){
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
                }
            } else {
                Panel(30,Modifier.fillMaxWidth()){
                    Row(Modifier.padding(horizontal=17.dp).heightIn(min=62.dp),verticalAlignment=Alignment.CenterVertically){
                        Canvas(Modifier.size(22.dp)){
                            drawCircle(white,size.width*.33f,center*.8f,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                            drawLine(white,center*1.3f,center*1.95f,2.dp.toPx(),StrokeCap.Round)
                        }
                        BasicTextField(query,{query=it.take(180);submitted="";typedWeb=tab=="Web"},Modifier.padding(start=12.dp).weight(1f).focusRequester(focus),singleLine=true,
                            textStyle=MaterialTheme.typography.bodyLarge.copy(color=white,fontSize=18.sp),cursorBrush=SolidColor(ice),
                            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search,autoCorrectEnabled=false,keyboardType=KeyboardType.Text),
                            keyboardActions=KeyboardActions(onSearch={if(documentQuery!=null){manager.clearFocus();if(!report.running)retry++} else if(tab=="Web")searchWeb(query) else if(tab=="All" && !busy && hits.isEmpty() && q.isNotBlank()){manual=true;manager.clearFocus()} else if(!busy && q.isNotBlank())hits.firstOrNull()?.let{open(it)}}),
                            decorationBox={inner->Box{if(query.isEmpty())Text(if(tab=="Web")"Search Google" else "Search this device",color=mist);inner()}})
                        if(query.isNotEmpty())TextButton({query="";submitted="";typedWeb=false}){Text("Clear")}
                    }
                }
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
                    if(documentQuery!=null){
                        item {
                            if(report.note.isNotBlank())Label(report.note)
                            Label(if(report.running)"Reading documents…  ·  ${report.checked} checked" else "${report.checked} checked  ·  ${report.skipped} skipped or partial")
                            if(report.running)LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if(report.answers.size>1)item{Label("Multiple matches · check the source")}
                        items(report.answers){finding->
                            Panel(22,Modifier.fillMaxWidth()){
                                Column(Modifier.padding(16.dp)){
                                    Text(finding.proof.label,color=mist)
                                    if(finding.proof.answer.isNotEmpty())androidx.compose.foundation.text.selection.SelectionContainer {
                                        Text(finding.proof.answer,color=ice,fontWeight=FontWeight.Bold,fontSize=if(finding.proof.answer.length<22)26.sp else 18.sp)
                                    }
                                    finding.linked?.let { first->
                                        Text(first.proof.excerpt,color=white)
                                        Text(first.file+"  ·  "+first.where,color=mist,fontSize=13.sp)
                                        TextButton({manager.clearFocus();preview=first}){Text("View first source")}
                                    }
                                    Text(finding.proof.excerpt,color=white)
                                    Text(finding.file+"  ·  "+finding.where,color=mist,fontSize=13.sp)
                                    TextButton({manager.clearFocus();preview=finding}){Text(if(finding.linked!=null)"View second source" else "View source")}
                                }
                            }
                        }
                        if(!report.running && report.answers.isEmpty())item { Label("No matching passage found. Try fewer words or check file access.") }
                        if(tab!="Files" && !allFiles())item{Option("Search shared files","Allow"){fileAccess()}}
                        if(!report.running)item{Option("Check files again","Refresh"){retry++}}
                        item {Label("Meaning search runs on this device. Check possible answers against their sources.")}
                    } else if(q.isNotBlank() && tab=="All"){
                        item{Option("Search inside files","Check"){manual=true;manager.clearFocus()}}
                    }
                    if(documentQuery==null || hits.isNotEmpty())item { Label(if(busy)"Searching…" else if(query.isBlank())"Explore   /   "+db.status else if(hits.size==1)"1 match" else "${minOf(hits.size,limit)}${if(hits.size>limit)"+" else ""} matches") }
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
                                Text("↗",color=mist,fontSize=18.sp)
                            }
                        }
                    }
                    if(hits.size>limit)item { Chip("Show more",false){limit+=60} }
                }
            }
        }
    }
}

@Composable private fun Panel(radius:Int,modifier:Modifier,body:@Composable ()->Unit){
    val shape=RoundedCornerShape(radius.dp)
    Box(modifier.shadow(4.dp,shape).clip(shape).glass(radius.dp).border(1.dp,Brush.linearGradient(listOf(Color.White.copy(.55f),Color.White.copy(.09f),Color.White.copy(.34f))),shape)){body()}
}
@Composable private fun Chip(text:String,active:Boolean,click:()->Unit){
    Panel(24,Modifier.clickable(onClick=click)){
        Text(text,Modifier.background(if(active)ice else Color.Transparent).padding(horizontal=16.dp,vertical=11.dp),color=if(active)Color(0xff122140) else white,fontSize=14.sp,fontWeight=FontWeight.Medium)
    }
}
@Composable private fun Label(text:String){ Text(text,Modifier.padding(5.dp),color=mist,fontSize=14.sp) }
@Composable private fun Option(title:String,action:String,click:()->Unit){
    Panel(20,Modifier.fillMaxWidth().clickable(onClick=click)){
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){
            Text(title,Modifier.weight(1f),color=white)
            Text(action,color=ice,fontWeight=FontWeight.Bold)
        }
    }
}
