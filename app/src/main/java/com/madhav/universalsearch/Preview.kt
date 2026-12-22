package com.madhav.universalsearch

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
fun SourcePreview(source:Finding,close:()->Unit,open:()->Unit){
    val ctx=LocalContext.current
    val page=source.where.substringAfter("Page ","").substringBefore(" ").toIntOrNull()
    val bitmap by produceState<Bitmap?>(null,source){
        if(page!=null)value=withContext(Dispatchers.IO){
            runCatching {
                ctx.contentResolver.openFileDescriptor(source.uri,"r")?.use {fd->
                    PdfRenderer(fd).use {pdf->
                        pdf.openPage(page-1).use {p->
                            val scale=1300f/maxOf(p.width,p.height)
                            Bitmap.createBitmap((p.width*scale).toInt(),(p.height*scale).toInt(),Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE)
                                p.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            }.getOrNull()
        }
    }
    val external=remember(source){view(source.uri).resolveActivity(ctx.packageManager)!=null}
    AlertDialog(onDismissRequest=close,title={Text(source.file,maxLines=3)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(source.where,color=MaterialTheme.colorScheme.primary)
            SelectionContainer {Text(source.proof.original.replace("\t","  |  "))}
            bitmap?.let {Image(it.asImageBitmap(),"Source page",Modifier.fillMaxWidth())}
        }
    },confirmButton={TextButton(close){Text("Done")}},dismissButton={if(external)TextButton(open){Text("Open file")}})
}
