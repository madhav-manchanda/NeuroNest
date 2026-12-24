package com.madhav.universalsearch

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

data class QuickResult(val title:String,val detail:String)
suspend fun Context.quickResults(input:String):List<QuickResult> = withContext(Dispatchers.IO){
    val q=input.folded()
    if(q.isBlank())return@withContext emptyList()
    val saved=savedItems().filter{it.matches(q)}.map {QuickResult(it.title,it.summary.ifBlank {it.kind})}
    val local=Library.get(this@quickResults).search(q,"All",8).map {QuickResult(it.title,it.detail)}
    val reports=if(q.length>=3)lookup(DocumentQuery(q)){}.answers.take(5).map {
        QuickResult(it.proof.answer.ifBlank {it.proof.label},it.proof.excerpt+"\n"+it.file+" · "+it.where)
    } else emptyList()
    val apps=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
        .map {it.loadLabel(packageManager).toString()}.filter {it.contains(q,true)}.map {QuickResult(it,"Installed app")}
    (reports+saved+local+apps).distinct().take(12)
}

class QuickSearch:ComponentActivity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xff62ec8a))){
                var query by remember {mutableStateOf("")}
                var rows by remember {mutableStateOf(emptyList<QuickResult>())}
                var busy by remember {mutableStateOf(false)}
                var problem by remember {mutableStateOf(false)}
                val manager=LocalFocusManager.current
                val focus=remember {FocusRequester()}
                val speech=rememberLauncherForActivityResult(StartActivityForResult()){r->
                    r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {query=it.take(180)}
                }
                fun speak(){
                    runCatching {
                        speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                    }.onFailure {Toast.makeText(this@QuickSearch,"Voice recognition unavailable",Toast.LENGTH_SHORT).show()}
                }
                LaunchedEffect(Unit){
                    if(intent.getBooleanExtra("voice",false))speak() else focus.requestFocus()
                }
                LaunchedEffect(query){
                    busy=query.isNotBlank();rows=emptyList();problem=false
                    if(!busy)return@LaunchedEffect
                    delay(220)
                    rows=try {quickResults(query)}catch(e:CancellationException){throw e}catch(e:Exception){problem=true;emptyList()}
                    busy=false
                }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(.24f)).safeDrawingPadding().imePadding().padding(horizontal=14.dp,vertical=28.dp)){
                    Box(Modifier.matchParentSize().clickable{finish()})
                    Surface(shape=RoundedCornerShape(25.dp),color=Color(0xf51e1b18),border=BorderStroke(1.dp,Color.White.copy(.32f))){
                        Column(Modifier.fillMaxWidth().heightIn(max=490.dp).padding(14.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Icon(Icons.Outlined.Search,null)
                                BasicTextField(query,{query=it.take(180)},Modifier.weight(1f).padding(horizontal=12.dp).focusRequester(focus),singleLine=true,textStyle=MaterialTheme.typography.bodyLarge.copy(color=Color.White),cursorBrush=SolidColor(green),
                                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),keyboardActions=KeyboardActions(onSearch={manager.clearFocus()}),
                                    decorationBox={field->Box{if(query.isEmpty())Text("Search this device",color=muted);field()}})
                                IconButton({speak()}){Icon(Icons.Outlined.Mic,"Voice search")}
                                IconButton({finish()}){Icon(Icons.Outlined.Close,"Dismiss")}
                            }
                            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                            else if(query.isBlank())Label("Find documents, saved items and apps")
                            else if(rows.isEmpty())Label(if(problem)"Index unavailable" else "No matches")
                            LazyColumn {items(rows){r->
                                HorizontalDivider(color=Color.White.copy(.15f))
                                SelectionContainerRow(r)
                            }}
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun SelectionContainerRow(row:QuickResult){
    androidx.compose.foundation.text.selection.SelectionContainer{
        Column(Modifier.padding(vertical=10.dp)){
            Text(row.title,color=green,fontSize=18.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
            Text(row.detail,color=ink,fontSize=14.sp)
        }
    }
}
