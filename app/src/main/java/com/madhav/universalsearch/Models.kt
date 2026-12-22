package com.madhav.universalsearch

import ai.onnxruntime.*
import android.content.Context
import java.nio.LongBuffer
import java.security.MessageDigest
import kotlin.math.*
import android.util.LruCache

private data class Piece(val id:Int,val first:Int,val last:Int)
private val basic=Regex("""[\p{L}\p{M}\p{N}]+|[^\s]""")
private class Encoder(ctx:Context,private val qa:Boolean){
    private val env=OrtEnvironment.getEnvironment()
    private val vocab=ctx.assets.open(if(qa)"qa.txt" else "vocab.txt").bufferedReader().useLines {
        it.withIndex().associate { token->token.value to token.index }
    }
    private val model=OrtSession.SessionOptions().use { options->
        options.setIntraOpNumThreads(2)
        options.setInterOpNumThreads(1)
        options.setMemoryPatternOptimization(false)
        options.setCPUArenaAllocator(false)
        val file=if(qa)"qa.onnx" else "semantic.onnx"
        env.createSession(ctx.assets.open(file).use {it.readBytes()},options)
    }
    private fun pieces(text:String,limit:Int):List<Piece>{
        val result=mutableListOf<Piece>()
        for(word in basic.findAll(text)){
            val value=if(qa)word.value else word.value.folded()
            var i=0
            val mark=result.size
            while(i<value.length){
                var j=min(value.length,i+32)
                var id:Int?=null
                while(j>i){
                    id=vocab[(if(i==0)"" else "##")+value.substring(i,j)]
                    if(id!=null)break
                    j--
                }
                if(id==null){
                    while(result.size>mark)result.removeAt(result.lastIndex)
                    result+=Piece(100,word.range.first,word.range.last+1)
                    break
                }
                result+=Piece(id,word.range.first+i,word.range.first+j)
                i=j
                if(result.size>=limit)return result
            }
            if(result.size>=limit)break
        }
        return result
    }
    private fun run(ids:List<Int>):List<FloatArray>{
        val inputs=mutableMapOf<String,OnnxTensor>()
        try{
            for(name in model.inputNames){
                val data=LongArray(ids.size){i->when(name){
                    "input_ids"->ids[i].toLong()
                    "attention_mask"->1L
                    else->0L
                }}
                inputs[name]=OnnxTensor.createTensor(env,LongBuffer.wrap(data),longArrayOf(1,ids.size.toLong()))
            }
            model.run(inputs).use { result->
                return (if(qa)listOf("start_logits","end_logits") else listOf("last_hidden_state")).map {
                    val buffer=(result.get(it).get() as OnnxTensor).floatBuffer
                    FloatArray(buffer.remaining()).also { a->buffer.get(a) }
                }
            }
        } finally {inputs.values.forEach {it.close()}}
    }
    fun vector(text:String):FloatArray{
        val states=run(listOf(101)+pieces(text,126).map {it.id}+102).first()
        val v=FloatArray(384)
        for(i in states.indices)v[i%384]+=states[i]
        val length=sqrt(v.sumOf {it.toDouble()*it}).toFloat().coerceAtLeast(1e-8f)
        for(i in v.indices)v[i]/=length
        return v
    }
    fun answer(query:String,body:String):String?{
        val q=pieces(query.replaceFirstChar {it.uppercase()}+"?",48)
        val tokens=pieces(body,220)
        val offset=q.size+2
        val (a,b)=run(listOf(101)+q.map {it.id}+102+tokens.map {it.id}+102)
        val start=a.indices.maxByOrNull {a[it]}!!-offset
        val end=b.indices.maxByOrNull {b[it]}!!-offset
        if(start !in tokens.indices || end !in tokens.indices || end !in start..start+30)return null
        fun probability(logits:FloatArray,i:Int)=1.0/logits.sumOf {exp((it-logits[i]).toDouble())}
        if(probability(a,start+offset)*probability(b,end+offset)<0.17)return null
        return body.substring(tokens[start].first,tokens[end].last).trim().trimEnd('.',',',';').takeIf {
            it.isNotBlank() && it.length<180 && !query.contains(it,true) && !it.contains('\n')
        }
    }
}

class Models private constructor(ctx:Context){
    private val embed by lazy {Encoder(ctx,false)}
    private val extract by lazy {Encoder(ctx,true)}
    private val vectors=LruCache<String,FloatArray>(3000)
    @Synchronized fun vector(text:String):FloatArray{
        val key=android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()),2)
        return vectors.get(key)?:embed.vector(text).also {vectors.put(key,it)}
    }
    @Synchronized fun answer(query:String,body:String)=extract.answer(query,body)
    companion object {
        private var instance:Models?=null
        @Synchronized fun get(c:Context)=instance?:Models(c.applicationContext).also {instance=it}
        @Synchronized fun clear(){instance?.vectors?.evictAll()}
    }
}
