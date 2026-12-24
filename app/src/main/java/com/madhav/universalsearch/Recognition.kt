package com.madhav.universalsearch

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.*

fun Context.scaledImage(uri:Uri):Bitmap {
    if(Build.VERSION.SDK_INT>=28){
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)){decoder,info,_->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val ratio=min(1f,2350f/max(info.size.width,info.size.height))
            decoder.setTargetSize(max(1,(info.size.width*ratio).roundToInt()),max(1,(info.size.height*ratio).roundToInt()))
        }
    }
    val opts=BitmapFactory.Options().apply {inJustDecodeBounds=true}
    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,opts) }
    while(max(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>2600)opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
    opts.inJustDecodeBounds=false
    return checkNotNull(contentResolver.openInputStream(uri)?.use {BitmapFactory.decodeStream(it,null,opts)})
}

private fun Text.rows():List<String>{
    val lines=textBlocks.flatMap {it.lines}.sortedBy{it.boundingBox?.centerY()}
    val groups=mutableListOf<MutableList<Text.Line>>()
    for(line in lines){
        val box=line.boundingBox?:continue
        val last=groups.lastOrNull()?.firstOrNull()?.boundingBox
        if(last==null || abs(box.centerY()-last.centerY())>max(3f,min(last.height(),box.height())*.54f))groups.add(mutableListOf())
        groups.last().add(line)
    }
    return groups.map {g->g.sortedBy{it.boundingBox?.left}.joinToString("\t"){it.text.trim()}}
}

fun TextRecognizer.readPage(bitmap:Bitmap):List<String>{
    fun scan(b:Bitmap)=Tasks.await(process(InputImage.fromBitmap(b,0)))
    val normal=scan(bitmap)
    val lines=normal.textBlocks.flatMap {it.lines}
    if(lines.size>=3 && lines.map {it.confidence.toDouble()}.average().let {it==0.0 || it>.65})return normal.rows()
    val scale=min(1.35f,1900f/max(bitmap.width,bitmap.height))
    val adjusted=Bitmap.createBitmap(max(1,(bitmap.width*scale).toInt()),max(1,(bitmap.height*scale).toInt()),Bitmap.Config.ARGB_8888)
    try{
        val matrix=ColorMatrix().apply {setSaturation(0f);postConcat(ColorMatrix(floatArrayOf(1.42f,0f,0f,0f,-50f,0f,1.42f,0f,0f,-50f,0f,0f,1.42f,0f,-50f,0f,0f,0f,1f,0f)))}
        Canvas(adjusted).drawBitmap(bitmap,null,Rect(0,0,adjusted.width,adjusted.height),Paint(Paint.FILTER_BITMAP_FLAG).apply{colorFilter=ColorMatrixColorFilter(matrix)})
        val retry=scan(adjusted)
        fun quality(t:Text)=t.textBlocks.flatMap{it.lines}.sumOf {line->line.text.count {it.isLetterOrDigit()}*max(0.25,line.confidence.toDouble())}
        return (if(quality(retry)>quality(normal)*1.05)retry else normal).rows()
    }finally{adjusted.recycle()}
}
fun Context.photoText(uri:Uri):String{
    val reader=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val image=scaledImage(uri)
    return try {reader.readPage(image).joinToString("\n")}finally{reader.close();image.recycle()}
}
