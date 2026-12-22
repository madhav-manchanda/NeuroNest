package com.madhav.universalsearch

private val ignore=setOf("what","whats","which","where","when","who","how","much","does","are","is","was","were","did","do","please","find","search","show","me","tell","give","get","my","the","a","an","of","for","in","on","at","to","from","about","s","and","has","have","with")
private val aliases=mapOf("mobile" to "phone","telephone" to "phone","contact" to "phone",
    "no" to "number","num" to "number","mail" to "email","dob" to "birthday",
    "venue" to "location","place" to "location","cost" to "price","fees" to "fee",
    "expires" to "expiry","expiration" to "expiry","scheduled" to "schedule","paid" to "pay")
private val words=Regex("""[\p{L}\p{N}]+""")
internal fun terms(value:String):Set<String>{
    val normalized=value.folded().replace("date of birth","birthday").replace("birth date","birthday")
        .replace("e-mail","email").replace("rollno","roll number").replace("phone number","phone")
        .replace("mobile number","phone").replace("telephone number","phone")
    return words.findAll(normalized).map { it.value }.filterNot { it in ignore }
        .map { aliases[it]?:it }.toSet()
}

class DocumentQuery(val text:String){
    val roll=rollPerson(text)
    val tokens=terms(text).ifEmpty { words.findAll(text).map { it.value }.toSet() }
    val qualifier=when(text.substringBefore(" ")){
        "where"->setOf("location","address","room","city")
        "when"->setOf("date","time","deadline","schedule","expiry","birthday")
        "who"->setOf("name","owner","author","manager")
        "how"->setOf("amount","price","total","balance","fee")
        else->emptySet()
    }
    val prefix=text.substringBefore(" of ").substringBefore(" for ")
    val requested=if(prefix!=text)terms(prefix) else emptySet()
    val question=text.endsWith("?") || qualifier.isNotEmpty() || requested.isNotEmpty() ||
        text.substringBefore(" ") in setOf("what","which","find","show","tell","get") || "'s " in text
}

private fun splitCells(row:String,delimiter:Char):List<String>{
    val result=mutableListOf<String>()
    val value=StringBuilder()
    var quoted=false
    for(c in row)when{
        c=='"' && delimiter==','->quoted=!quoted
        c==delimiter && !quoted->{result.add(value.toString().trim());value.clear()}
        else->value.append(c)
    }
    if(quoted)return emptyList()
    result+=value.toString().trim()
    return result
}

private val labeled=Regex("""^([^:=\t|]{1,70})\s*[:=]\s*(.+)$""")
private val statement=Regex("""(?i)^(.{1,100}?)\s+(?:is|was|are|will be)\s+(.{1,240})$""")
private val identity=setOf("name","student","candidate","customer","employee","person","item","product","project","title","event","subject","client","account")
class DocumentMatcher(private val query:DocumentQuery,private val file:String){
    private val legacy=query.roll?.let { RollMatcher(it) }
    private val target=query.tokens
    private val fileTokens=terms(file.substringBeforeLast('.'))
    private var line=0
    private var head=listOf<String>()
    private var separator='\u0000'
    private var previous=""
    private var anchor=""
    private var anchorLine=0
    private var anchorTerms=emptySet<String>()
    private fun evidence(label:String,answer:String,excerpt:String,original:String=excerpt,at:Int=line)=
        Evidence(answer.take(320),excerpt.take(380),at,original.take(4096),label.take(80))
    private fun passage(row:String):Evidence{
        val index=words.findAll(row).firstOrNull { it.value.folded() in target }?.range?.first?:0
        val start=(index-80).coerceAtLeast(0)
        return evidence("Matching passage","",(if(start>0)"…" else "")+row.drop(start).take(340)+(if(row.length>start+340)"…" else ""),row)
    }
    private fun relevant(keys:Set<String>)=keys.isNotEmpty() &&
        (if(query.requested.isNotEmpty())keys.containsAll(query.requested) else target.containsAll(keys) || keys.any { it in query.qualifier })
    fun read(raw:String):Evidence?{
        line++
        legacy?.read(raw)?.let {return it}
        val row=raw.trim('\r',' ','\uFEFF')
        val prior=previous
        previous=row
        if(row.isBlank() || row.length>4096 || target.isEmpty()){
            anchor="";anchorTerms=emptySet();head=emptyList()
            return null
        }
        val delimiter=listOf('\t','|',',',';').firstOrNull { it in row }
        val rowTerms=terms(row)
        if(delimiter!=null){
            val cells=splitCells(row,delimiter)
            if(cells.size>=2){
                val keys=cells.map(::terms)
                if((head.isEmpty() || separator!=delimiter || keys.any { it.size==1 && it.first() in identity }) &&
                    cells.all { it.length<=80 && it.none(Char::isDigit) } &&
                    keys.any { relevant(it) || it.any { term->term in identity } } &&
                    (delimiter!=',' || file.endsWith(".csv",true) || keys.any { it.any { term->term in identity } })){
                    head=cells;separator=delimiter
                    return null
                }
                if(separator==delimiter && cells.size==head.size){
                    val candidates=head.indices.filter { col->
                        val key=terms(head[col])
                        val needed=target-key
                        val other=keys.filterIndexed { i,_->i!=col }.flatten().toSet()
                        relevant(key) && cells[col].isNotBlank() && other.containsAll(needed) &&
                            (needed.isNotEmpty() || query.requested.isNotEmpty() || target==key)
                    }
                    val chosen=candidates.singleOrNull()?:candidates.filter { terms(head[it])==query.requested }.singleOrNull()
                    if(chosen!=null){
                        val summary=head.indices.filter { it==chosen || keys[it].any(target::contains) }.joinToString("  ·  ") {head[it]+": "+cells[it]}
                        return evidence(head[chosen],cells[chosen],summary,head.joinToString("  |  ")+"\n"+cells.joinToString("  |  "))
                    }
                    if(rowTerms.containsAll(target))return passage(row)
                    return null
                }
            }
        }
        val pair=labeled.matchEntire(row)?:statement.matchEntire(row)
        if(pair!=null){
            val label=pair.groupValues[1].trim()
            val value=pair.groupValues[2].trim()
            val key=terms(label)
            if(key.any {it in identity} && key.size<=3){
                anchor=row;anchorLine=line;anchorTerms=terms(value)
            }
            if(rowTerms.containsAll(target) && key.intersect(target).isNotEmpty() && value.isNotBlank() &&
                (query.requested.isEmpty() || key.containsAll(query.requested)) &&
                (key.containsAll(target) || key.any(target::contains) && key.size<=3)){
                return evidence(label,value,row)
            }
            val missing=target-key
            if(relevant(key) && missing.isNotEmpty() && value.isNotBlank()){
                if(line-anchorLine in 1..8 && anchorTerms.containsAll(missing))
                    return evidence(label,value,anchor+"  ·  "+row,anchor+"\n"+row,anchorLine)
                if(anchor.isBlank() && fileTokens.containsAll(missing))return evidence(label,value,row)
                if(prior.isNotBlank() && prior.length<90 && prior.none { it in ":=,|\t" } && terms(prior)==missing)
                    return evidence(label,value,prior+"  ·  "+row,prior+"\n"+row,line-1)
            }
        }
        if(rowTerms.containsAll(target))return passage(row)
        if(query.qualifier.isNotEmpty() && target.isNotEmpty() && rowTerms.containsAll(target-query.qualifier) && rowTerms.any {it in query.qualifier})return passage(row)
        return null
    }
}
