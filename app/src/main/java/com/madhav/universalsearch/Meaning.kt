package com.madhav.universalsearch

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

private val entity=Regex("""\b(?:[A-Z][a-zA-Z]{2,}|[A-Za-z]{1,12}[-_]?\d{2,}[A-Za-z0-9-]*)\b""")
private val generic=setOf("the","this","there","here","project","student","subject","name","employee","address","school","company","team","group","date","number","roll","class","contact","phone","email","office","location","invoice","department","customer","manager","status","price","total","notes","meeting","amount","detail","details","code","room","venue","event","file","city","owner","payment","order","delivery","work","product","schedule","deadline","account","place","amount","based","start","end","time","cost","training","club","center","centre","store","hospital","hotel","university","college","stadium","park","road","street","january","february","march","april","may","june","july","august","september","october","november","december")
private fun dot(a:FloatArray,b:FloatArray):Float {
    var sum=0f
    for(i in a.indices)sum+=a[i]*b[i]
    return sum
}
private data class Part(val source:Finding,val words:Set<String>,val entities:Set<String>,val overlap:Int,var score:Float=0f){
    val text get()=source.proof.original
}
private data class Link(val a:Part,val b:Part,val via:String,val score:Float)

class Meaning(private val query:DocumentQuery){
    private val parts=mutableListOf<Part>()
    private val anchors=mutableListOf<Part>()
    var limited=false
        private set
    fun add(uri:Uri,file:String,location:String,line:Int,text:String){
        if(text.isBlank())return
        var start=0
        while(start<text.length){
            val chunk=text.substring(start,minOf(start+450,text.length)).trim()
            if(chunk.length>=3){
                val tokens=terms(chunk)
                val hits=query.tokens.count {tokenMatches(tokens,it)}
                val entities=entity.findAll(chunk).map {it.value.folded()}.filter {it !in generic && it !in query.tokens}.toSet()
                val evidence=Evidence("",chunk,line,chunk,"Related passage")
                val part=Part(Finding(file,uri,location,evidence),tokens,entities,hits)
                if(parts.size<240)parts+=part
                else {
                    limited=true
                    if(hits>0 && anchors.size<120)anchors+=part
                }
            }
            if(start+450>=text.length)break
            start+=370
        }
    }
    suspend fun search(ctx:Context,existing:List<Finding>):List<Finding>{
        if(parts.isEmpty() || query.tokens.isEmpty())return emptyList()
        val model=Models.get(ctx)
        val q=model.vector(query.text)
        val all=(parts+anchors).distinctBy {it.source.uri to it.text}
        for(p in all){
            coroutineContext.ensureActive()
            p.score=dot(q,model.vector(p.text))
        }
        val expectsDigits=query.tokens.any {it in setOf("number","registration","roll","enrollment","id","code","phone","pin")}
        val queryEntities=query.tokens.filterNot {
            it in generic || it in institutionTerms || it in setOf("number","details","detail","id","roll","registration","enrollment","code","phone","email")
        }.toSet()
        // A name alone can dominate cosine similarity. Check the requested fact separately.
        fun supports(subject:Part,passage:Part):Boolean {
            val docWords=passage.words+terms(subject.source.file.substringBeforeLast('.'))
            val strictEntity=query.roll!=null || expectsDigits || passage.score<0.44f
            if(strictEntity && queryEntities.isNotEmpty() && queryEntities.none {tokenMatches(docWords,it)})return false
            val names=entity.findAll(subject.text).map {it.value.folded()}.filter {it !in generic}.toSet()
            val matchedNames=names.filter {n->query.tokens.any {q->q==n || (q.length>=4 && q.endsWith("s") && !q.endsWith("ss") && q.dropLast(1)==n)}}.toSet()
            if(matchedNames.isEmpty())return true
            val rest=(query.tokens-matchedNames).filterNot {q->q in institutionTerms && docWords.any {it in institutionHints}}.toSet()
            if(rest.isEmpty())return query.qualifier.isEmpty() || docWords.intersect(query.qualifier).isNotEmpty()
            if(termsMatchAll(docWords,rest))return true
            if(expectsDigits && Regex("""\b\d{6,14}\b""").containsMatchIn(passage.text))return true
            val intent=(if(query.qualifier.isNotEmpty())query.text.substringBefore(' ')+" " else "")+rest.joinToString(" ")
            return dot(model.vector(intent),model.vector(passage.text))>=0.115f
        }
        val ordered=all.sortedByDescending {it.score}
        val links=mutableListOf<Link>()
        val counts=all.flatMap {it.entities}.groupingBy {it}.eachCount()
        for(a in ordered.filter {it.overlap>0}.take(15)){
            val focus=a.words.intersect(query.tokens)-generic
            if(focus.isEmpty())continue
            for(b in ordered){
                if(a.source.uri==b.source.uri || b.text==a.text)continue
                val bridge=a.entities.intersect(b.entities).firstOrNull {(counts[it]?:0) in 2..8}?:continue
                if(b.words.intersect(focus).isNotEmpty())continue
                links+=Link(a,b,bridge,a.score+b.score+0.08f*b.overlap)
            }
        }
        val out=mutableListOf<Finding>()
        val direct=existing.any {it.proof.answer.isNotBlank()}
        if(!direct && query.tokens.size>=1){
            for(link in links.sortedByDescending {it.score}.take(5)){
                coroutineContext.ensureActive()
                val (a,b,bridge)=link
                if(a.score<0.22f || b.score<0.06f || link.score<0.52f)continue
                val related=query.text.replace(Regex("""\b[\p{L}\p{N}]+\b""")) {
                    if(it.value in a.words && it.value in query.tokens && it.value !in generic)bridge else it.value
                }
                val second=dot(model.vector(related),model.vector(b.text))
                if(second<0.34f || !supports(a,b))continue
                val answer=model.answer(related,b.text)?.takeIf { !a.text.contains(it,true) }
                    ?:model.answer(query.text,a.text+"\n"+b.text)?.takeIf { b.text.contains(it,true) && !a.text.contains(it,true) }
                val via=entity.findAll(a.text).first { it.value.folded()==bridge }.value
                val detail=b.source.proof.copy(label=if(answer==null)"Related through "+via else "Possible answer via "+via,answer=answer.orEmpty())
                out+=b.source.copy(proof=detail,linked=a.source)
                if(out.size>=2)break
            }
        }
        val best=ordered.first().score
        val scored=mutableListOf<Pair<Float,Finding>>()
        for(p in ordered){
            coroutineContext.ensureActive()
            if(p.score<maxOf(0.28f,best-0.22f) || scored.size>=6)break
            if(existing.any {it.uri==p.source.uri && it.proof.original.contains(p.text)} ||
                out.any {it.uri==p.source.uri && it.proof.original==p.text || it.linked==p.source})continue
            if(!supports(p,p))continue
            val answer=if(!direct && p.score>=0.28f && (query.question || query.tokens.size>=2) && out.none {it.linked!=null})
                model.answer(query.text,p.text)?.takeIf {it.any(Char::isLetterOrDigit)} else null
            val rank=p.score+(if(!answer.isNullOrBlank())0.25f else 0f)+(if(expectsDigits && answer?.any(Char::isDigit)==true)0.22f else 0f)
            val finding=if(!answer.isNullOrBlank())p.source.copy(proof=p.source.proof.copy(answer=answer,label="AI answer")) else p.source
            scored+=rank to finding
        }
        out+=scored.sortedByDescending {it.first}.map {it.second}.take(4)
        return if(out.any {it.proof.answer.isNotBlank()}) out.filter {it.proof.answer.isNotBlank()} else out.take(2)
    }
}
