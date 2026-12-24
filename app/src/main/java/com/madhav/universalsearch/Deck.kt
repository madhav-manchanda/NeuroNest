package com.madhav.universalsearch

import android.content.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt
import java.util.Date
import java.text.SimpleDateFormat
import java.util.Locale

val lightMode=compositionLocalOf {false}
val ink @Composable get()=if(lightMode.current)Color(0xff1e1b18) else Color(0xffe8e1dc)
val muted @Composable get()=if(lightMode.current)Color(0xff59413b) else Color(0xffe0bfb7)
val green @Composable get()=if(lightMode.current)Color(0xff00a83e) else Color(0xff22f565)
val crimson @Composable get()=if(lightMode.current)Color(0xff9e0b16) else Color(0xffd91e2a)
val card @Composable get()=if(lightMode.current)Color(0xfffaf2ed) else Color(0xff161412)
val tile @Composable get()=if(lightMode.current)Color(0xfff4ece7) else Color(0xff1e1b18)
val tileHigh @Composable get()=if(lightMode.current)Color(0xffeee7e2) else Color(0xff282420)
val outlineVar @Composable get()=if(lightMode.current)Color(0xffe0bfb7) else Color(0xff59413b)
val dotFont=FontFamily(Font(R.font.doto))
val bodyFont=FontFamily(Font(R.font.instrumentsans))
val pages=listOf("Search",SPACE,TICKETS,REMIND)
private val navIcons=listOf(Icons.Outlined.Search,Icons.Outlined.Bookmarks,Icons.Outlined.ConfirmationNumber,Icons.Outlined.NotificationsNone)

@Composable fun RoundButton(icon:ImageVector,label:String,click:()->Unit){
    IconButton(click,Modifier.size(44.dp).background(tile,CircleShape)){Icon(icon,label,tint=muted,modifier=Modifier.size(22.dp))}
}
@Composable fun TopLine(title:String,go:(String)->Unit){
    Row(Modifier.fillMaxWidth().padding(top=16.dp,bottom=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Box(Modifier.size(10.dp).background(green,CircleShape))
        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Text(title,fontFamily=dotFont,fontWeight=FontWeight.SemiBold,fontSize=20.sp,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(title=="NeuroNest")Text(SimpleDateFormat("MMM d",Locale.getDefault()).format(Date()),fontFamily=dotFont,color=muted,fontSize=14.sp,maxLines=1)
        }
        RoundButton(Icons.Outlined.Settings,"Settings"){go("Sources")}
        Box(Modifier.size(44.dp).clip(CircleShape).background(crimson).clickable{go("Profile")},contentAlignment=Alignment.Center){
            Text("MM",fontFamily=bodyFont,color=Color.White,fontWeight=FontWeight.ExtraBold,fontSize=15.sp)
        }
    }
}
@Composable fun Dock(page:String,go:(String)->Unit){
    val density=LocalDensity.current
    val haptics=LocalHapticFeedback.current
    val scope=rememberCoroutineScope()
    Panel(40,Modifier.fillMaxWidth().padding(vertical=9.dp)){
        BoxWithConstraints(Modifier.padding(6.dp)){
            val w=maxWidth/4
            val wPx=with(density){w.toPx()}
            val maxPx=wPx*3f
            val targetPx=wPx*pages.indexOf(page).coerceAtLeast(0)
            val anim=remember {Animatable(targetPx)}
            var dragging by remember {mutableStateOf(false)}
            var lastX by remember {mutableFloatStateOf(targetPx)}
            LaunchedEffect(targetPx,dragging){
                if(!dragging)anim.animateTo(targetPx,spring(dampingRatio=0.48f,stiffness=320f))
            }
            val pos=with(density){anim.value.toDp()}
            val rawDelta=(anim.value-lastX)/wPx.coerceAtLeast(1f)
            val speed=(abs(rawDelta)*7f).coerceIn(0f,1f)
            val rawVel=(rawDelta*8f).coerceIn(-1f,1f)
            SideEffect {lastX=anim.value}
            val boost by animateFloatAsState(if(dragging)1f else speed,spring(dampingRatio=0.55f,stiffness=360f),label="Boost")
            val smoothVel by animateFloatAsState(rawVel,spring(dampingRatio=0.55f,stiffness=320f),label="Vel")
            val lensIdx=anim.value/wPx.coerceAtLeast(1f)
            val activeIdx=lensIdx.roundToInt().coerceIn(0,3)
            var lastHapticIdx by remember {mutableIntStateOf(activeIdx)}
            LaunchedEffect(activeIdx,dragging){
                if(activeIdx!=lastHapticIdx){
                    lastHapticIdx=activeIdx
                    if(dragging)haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            Box(Modifier.fillMaxWidth().pointerInput(wPx){
                detectHorizontalDragGestures(
                    onDragStart={offset->
                        dragging=true
                        val start=(offset.x-wPx/2f).coerceIn(0f,maxPx)
                        scope.launch {anim.snapTo(start)}
                    },
                    onHorizontalDrag={change,dragAmount->
                        change.consume()
                        val next=(anim.value+dragAmount).coerceIn(0f,maxPx)
                        scope.launch {anim.snapTo(next)}
                    },
                    onDragEnd={
                        dragging=false
                        val idx=(anim.value/wPx.coerceAtLeast(1f)).roundToInt().coerceIn(0,3)
                        go(pages[idx])
                        scope.launch {anim.animateTo(wPx*idx,spring(dampingRatio=0.45f,stiffness=300f))}
                    },
                    onDragCancel={
                        dragging=false
                        val idx=(anim.value/wPx.coerceAtLeast(1f)).roundToInt().coerceIn(0,3)
                        go(pages[idx])
                        scope.launch {anim.animateTo(wPx*idx,spring(dampingRatio=0.45f,stiffness=300f))}
                    }
                )
            }){
                // Glass pill body with elastic swipe stretch & dual-tone chromatic rim
                Box(Modifier.offset(x=pos).width(w).height(60.dp).graphicsLayer{
                    scaleX=1f+boost*.14f
                    scaleY=1f-boost*.06f
                    translationY=-boost*1.5.dp.toPx()
                }.clip(CircleShape).glass(32.dp)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(.24f+.12f*boost),Color.White.copy(.04f),Color.Transparent)))
                    .border(
                        width=(1f+boost*.5f).dp,
                        brush=Brush.horizontalGradient(listOf(
                            androidx.compose.ui.graphics.lerp(ink.copy(.28f),crimson.copy(.55f),boost),
                            ink.copy(.42f+.20f*boost),
                            androidx.compose.ui.graphics.lerp(ink.copy(.28f),green.copy(.55f),boost)
                        )),
                        shape=CircleShape
                    ))
                // Refracted icon row with continuous lens proximity + per-icon selection choreography
                Row(Modifier.navLens(pos,w,boost,smoothVel)){
                    pages.forEachIndexed { i,label->
                        val selected=if(dragging)i==activeIdx else label==page
                        val proximity=(1f-abs(lensIdx-i)).coerceIn(0f,1f)
                        val color=androidx.compose.ui.graphics.lerp(muted,ink,proximity)
                        // One-shot playful icon animation whenever the pill lands on or swipes onto this icon
                        val pop=remember {Animatable(0f)}
                        val tilt=remember {Animatable(0f)}
                        val bounceY=remember {Animatable(0f)}
                        val tear=remember {Animatable(0f)}
                        LaunchedEffect(selected){
                            if(!selected){
                                // Smoothly reset all icon animations if deselected mid-flight (fast swipe/tap)
                                launch {pop.animateTo(0f,spring(dampingRatio=0.72f,stiffness=520f))}
                                launch {bounceY.animateTo(0f,spring(dampingRatio=0.72f,stiffness=520f))}
                                launch {tear.animateTo(0f,spring(dampingRatio=0.68f,stiffness=480f))}
                                launch {
                                    if(i==0 && tilt.value>180f){
                                        tilt.animateTo(360f,tween(180,easing=FastOutSlowInEasing))
                                        tilt.snapTo(0f)
                                    }else{
                                        tilt.animateTo(0f,spring(dampingRatio=0.72f,stiffness=520f))
                                    }
                                }
                                return@LaunchedEffect
                            }
                            pop.snapTo(0f);tilt.snapTo(0f);bounceY.snapTo(0f);tear.snapTo(0f)
                            launch {
                                pop.animateTo(1f,spring(dampingRatio=0.42f,stiffness=420f))
                                pop.animateTo(0f,spring(dampingRatio=0.65f,stiffness=300f))
                            }
                            launch {
                                when(i){
                                    0->{
                                        tilt.animateTo(360f,tween(520,easing=FastOutSlowInEasing))
                                        tilt.snapTo(0f)
                                    }
                                    1->bounceY.animateTo(0f,keyframes {
                                        durationMillis=380
                                        0f at 0
                                        -7f at 110
                                        2f at 230
                                        0f at 380
                                    })
                                    2->{
                                        tear.animateTo(1f,tween(160,easing=FastOutSlowInEasing))
                                        kotlinx.coroutines.delay(110)
                                        tear.animateTo(0f,spring(dampingRatio=0.55f,stiffness=340f))
                                    }
                                    else->tilt.animateTo(0f,keyframes {
                                        durationMillis=500
                                        0f at 0
                                        -22f at 80
                                        18f at 175
                                        -12f at 270
                                        6f at 365
                                        0f at 500
                                    })
                                }
                            }
                        }
                        val iconScale=1f+proximity*(.14f+.08f*boost)+pop.value*.18f
                        val iconLift=-proximity*2.dp.value+bounceY.value
                        val iconTilt=tilt.value+smoothVel*8f*proximity
                        Column(
                            Modifier.width(w).height(60.dp).clickable{
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                go(label)
                            },
                            horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.Center
                        ){
                            if(i==2){
                                val t=tear.value
                                Box(
                                    Modifier.size(22.dp).graphicsLayer{
                                        scaleX=iconScale
                                        scaleY=iconScale
                                        translationY=iconLift.dp.toPx()
                                        rotationZ=smoothVel*8f*proximity
                                    },
                                    contentAlignment=Alignment.Center
                                ){
                                    // Left ticket half (pivots open from top center down)
                                    Icon(
                                        navIcons[i],
                                        null,
                                        tint=color,
                                        modifier=Modifier.fillMaxSize().graphicsLayer{
                                            transformOrigin=TransformOrigin(0.5f,0.9f)
                                            translationX=-1.6.dp.toPx()*t
                                            translationY=-1.2.dp.toPx()*t
                                            rotationZ=-18f*t
                                        }.drawWithContent {
                                            clipRect(right=size.width*0.5f){this@drawWithContent.drawContent()}
                                        }
                                    )
                                    // Right ticket half (mirrors outward from top center)
                                    Icon(
                                        navIcons[i],
                                        null,
                                        tint=color,
                                        modifier=Modifier.fillMaxSize().graphicsLayer{
                                            transformOrigin=TransformOrigin(0.5f,0.9f)
                                            translationX=1.6.dp.toPx()*t
                                            translationY=-1.2.dp.toPx()*t
                                            rotationZ=18f*t
                                        }.drawWithContent {
                                            clipRect(left=size.width*0.5f){this@drawWithContent.drawContent()}
                                        }
                                    )
                                    // Subtle vertical dashed tear-seam flash down the middle
                                    if(t>0.06f){
                                        Canvas(Modifier.fillMaxSize()){
                                            val x=size.width*0.5f
                                            drawLine(
                                                color.copy(alpha=(t*0.85f).coerceIn(0f,1f)),
                                                Offset(x,size.height*0.14f),
                                                Offset(x,size.height*0.86f),
                                                strokeWidth=1.2.dp.toPx(),
                                                pathEffect=PathEffect.dashPathEffect(floatArrayOf(4f,4f))
                                            )
                                        }
                                    }
                                }
                            }else{
                                Icon(
                                    navIcons[i],
                                    null,
                                    tint=color,
                                    modifier=Modifier.size(22.dp).graphicsLayer{
                                        scaleX=iconScale
                                        scaleY=iconScale
                                        translationY=iconLift.dp.toPx()
                                        rotationZ=iconTilt
                                    }
                                )
                            }
                            Text(
                                when(label){SPACE->"Space";REMIND->"Alerts";else->label},
                                fontSize=11.sp,
                                lineHeight=15.sp,
                                color=color,
                                maxLines=1,
                                fontWeight=if(selected)FontWeight.Bold else FontWeight.SemiBold,
                                modifier=Modifier.graphicsLayer{
                                    val ts=1f+proximity*.06f
                                    scaleX=ts;scaleY=ts
                                    translationY=-proximity*.6.dp.toPx()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun BoxCard(m:Modifier,body:@Composable ColumnScope.()->Unit){
    val shape=RoundedCornerShape(20.dp)
    Column(m.clip(shape).background(card).border(1.dp,outlineVar.copy(.3f),shape).padding(12.dp),content=body)
}
@Composable private fun Title(text:String,icon:ImageVector,tint:Color=muted){
    Row(verticalAlignment=Alignment.CenterVertically){
        Text(text,Modifier.weight(1f),fontSize=13.sp,color=tint,fontWeight=FontWeight.Bold)
        Icon(icon,null,tint=tint,modifier=Modifier.size(18.dp))
    }
}
@Composable fun Deck(status:String,history:List<String>,pins:List<Hit>,go:(String)->Unit,paste:()->Unit,run:(String)->Unit,remove:(String)->Unit,open:(Hit)->Unit,pickPin:()->Unit,unpin:(String)->Unit){
    val scroll=rememberScrollState()
    var recent by remember {mutableStateOf(false)}
    LaunchedEffect(recent){if(recent){scroll.animateScrollTo(scroll.maxValue);recent=false}}
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top=4.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(24.dp)){
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("Quick launch",Modifier.weight(1f),fontFamily=dotFont,color=ink,fontWeight=FontWeight.SemiBold,fontSize=20.sp)
                Text("6 sources",color=muted,fontSize=13.sp,fontWeight=FontWeight.Medium)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                val icons=listOf(Icons.Outlined.History,Icons.Outlined.Download,Icons.Outlined.Description,Icons.Outlined.PhotoLibrary,Icons.Outlined.Contacts,Icons.Outlined.Settings)
                val tints=listOf(crimson,green,crimson,green,crimson,muted)
                listOf("Recent","Downloads","Docs","Photos","Contacts","Settings").forEachIndexed {i,name->
                    Column(Modifier.width(80.dp).clickable{if(i==0)recent=true else go(name)},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Box(Modifier.size(56.dp).background(tile,RoundedCornerShape(16.dp)).border(1.dp,outlineVar.copy(.3f),RoundedCornerShape(16.dp)),contentAlignment=Alignment.Center){
                            Icon(icons[i],null,Modifier.size(26.dp),tint=tints[i])
                        }
                        Text(name,color=muted,fontSize=13.sp,maxLines=1)
                    }
                }
            }
        }
        Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)){
            BoxCard(Modifier.weight(7f).fillMaxHeight()){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Pinned",Modifier.weight(1f),fontSize=13.sp,color=crimson,fontWeight=FontWeight.Bold)
                    Icon(Icons.Outlined.PushPin,null,tint=muted,modifier=Modifier.size(18.dp))
                }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    repeat(if(pins.isEmpty())1 else 2){ i->
                        val pin=pins.getOrNull(i)
                        Row(
                            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(tile)
                                .clickable{if(pin==null)pickPin() else open(pin)}.padding(12.dp),
                            verticalAlignment=Alignment.CenterVertically
                        ){
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.Center){
                                if(pin==null && pins.isEmpty()){Icon(Icons.Outlined.AddCircleOutline,null,tint=muted);Spacer(Modifier.height(6.dp))}
                                Text(pin?.title?:"Pin a file",color=ink,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=15.sp)
                                Text(pin?.detail?:"Choose doc or photo",color=muted,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            if(pin!=null){
                                val pinUri=pin.intent.dataString
                                if(pinUri!=null)Box(
                                    Modifier.size(26.dp).clip(CircleShape).clickable{unpin(pinUri)},
                                    contentAlignment=Alignment.Center
                                ){Icon(Icons.Outlined.Close,"Unpin",tint=muted,modifier=Modifier.size(15.dp))}
                            }
                        }
                    }
                }
            }
            Column(Modifier.weight(5f),verticalArrangement=Arrangement.spacedBy(12.dp)){
                BoxCard(Modifier.fillMaxWidth().weight(1f).clickable{paste()}){
                    Title("Clipboard",Icons.Outlined.ContentPaste,green)
                    Spacer(Modifier.height(12.dp))
                    Text("Paste text",color=ink,fontWeight=FontWeight.Bold,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text("Tap to search",color=muted,fontSize=12.sp,fontWeight=FontWeight.Medium)
                }
                BoxCard(Modifier.fillMaxWidth().clickable{go("Sources")}){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            Text("Index",color=muted,fontWeight=FontWeight.Bold,fontSize=13.sp)
                            Text(if(status.contains("indexed"))status.substringBefore(" ") else if(status.startsWith("Updating"))status.substringAfter("· ","…") else status.substringBefore(" "),fontFamily=dotFont,fontWeight=FontWeight.SemiBold,fontSize=20.sp,maxLines=1,color=ink)
                        }
                        if(status.contains("Updating"))CircularProgressIndicator(Modifier.size(20.dp),color=green,strokeWidth=2.dp)
                        else Icon(if(status.contains("indexed"))Icons.Outlined.CheckCircle else Icons.Outlined.Info,null,tint=if(status.contains("indexed"))green else muted,modifier=Modifier.size(24.dp))
                    }
                }
            }
        }
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("Recent searches",Modifier.weight(1f),fontFamily=dotFont,color=ink,fontWeight=FontWeight.SemiBold,fontSize=20.sp)
                if(history.isNotEmpty())Text("Clear",Modifier.clickable{remove("")}.padding(horizontal=8.dp,vertical=4.dp),color=crimson,fontSize=13.sp,fontWeight=FontWeight.Medium)
            }
            BoxCard(Modifier.fillMaxWidth()){
                if(history.isEmpty())Text("No recent searches",Modifier.padding(vertical=6.dp),color=muted,fontSize=14.sp)
                history.forEachIndexed { i,text->
                    if(i>0)HorizontalDivider(color=outlineVar.copy(.25f))
                    Row(Modifier.fillMaxWidth().clickable {run(text)}.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Icon(Icons.Outlined.History,null,tint=muted,modifier=Modifier.size(22.dp))
                        Text(text,Modifier.weight(1f),color=ink,fontSize=15.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        IconButton({remove(text)},Modifier.size(36.dp)){Icon(Icons.Outlined.Close,"Remove search",tint=muted,modifier=Modifier.size(18.dp))}
                    }
                }
            }
        }
    }
}
