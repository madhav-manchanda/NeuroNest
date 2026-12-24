package com.madhav.universalsearch

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*

@Composable fun Attachment(item:Saved,close:()->Unit){
    val c=LocalContext.current
    var index by remember {mutableIntStateOf(0)}
    var pages by remember {mutableIntStateOf(1)}
    var error by remember {mutableStateOf(false)}
    val bitmap by produceState<Bitmap?>(null,index){
        value=null
        var count=1
        val result=withContext(Dispatchers.IO){
            runCatching {
                val file=c.savedFile(item.file)
                if(item.file.endsWith(".pdf"))PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use {pdf->
                    count=pdf.pageCount
                    pdf.openPage(index).use {page->
                        val scale=2300f/maxOf(page.width,page.height)
                        Bitmap.createBitmap(maxOf(1,(page.width*scale).toInt()),maxOf(1,(page.height*scale).toInt()),Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(android.graphics.Color.WHITE)
                            page.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }else c.scaledImage(c.privateUri(file))
            }.getOrNull()
        }
        pages=count;error=result==null;value=result
    }
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)){
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(item.title,Modifier.weight(1f).padding(12.dp),color=Color.White,maxLines=1)
                TextButton(close){Text("Done",color=Color.White)}
            }
            Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){
                var scale by remember(index){mutableFloatStateOf(1f)}
                var offset by remember(index){mutableStateOf(Offset.Zero)}
                val transform=rememberTransformableState {zoom,pan,_->
                    scale=(scale*zoom).coerceIn(1f,5f)
                    offset=if(scale<=1f)Offset.Zero else offset+pan
                }
                if(error)Text("Preview unavailable",color=Color.White)
                else bitmap?.let {Image(it.asImageBitmap(),item.title,Modifier.fillMaxSize().graphicsLayer{
                    scaleX=scale;scaleY=scale
                    translationX=offset.x.coerceIn(-size.width*(scale-1)/2,size.width*(scale-1)/2)
                    translationY=offset.y.coerceIn(-size.height*(scale-1)/2,size.height*(scale-1)/2)
                }.transformable(transform))}?:CircularProgressIndicator()
            }
            if(pages>1)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                TextButton({index--},enabled=index>0){Text("Previous",color=Color.White)}
                Text("${index+1} / $pages",color=Color.White)
                TextButton({index++},enabled=index<pages-1){Text("Next",color=Color.White)}
            }
        }
    }
}
