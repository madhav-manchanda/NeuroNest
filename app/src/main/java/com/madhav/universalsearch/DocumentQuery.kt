package com.madhav.universalsearch

private val ignore=setOf("what","whats","which","where","when","who","how","much","does","are","is","was","were","did","do","please","find","search","show","me","tell","give","get","my","the","a","an","of","for","in","on","at","to","from","about","s","and","has","have","with")
private val aliases=mapOf("mobile" to "phone","telephone" to "phone","contact" to "phone",
    "no" to "number","num" to "number","mail" to "email","dob" to "birthday","bday" to "birthday","birthdate" to "birthday",
    "venue" to "location","place" to "location","addr" to "address","residence" to "address",
    "cost" to "price","fees" to "fee","amt" to "amount","qty" to "quantity",
    "expires" to "expiry","expiration" to "expiry","scheduled" to "schedule","paid" to "pay",
    "reg" to "registration","regn" to "registration","univ" to "university","inst" to "institute",
    "dept" to "department","org" to "company","organisation" to "company","organization" to "company",
    "adhar" to "aadhar","aadhaar" to "aadhar")
internal val institutionTerms=setOf("college","university","institute","institution","school","academy","campus")
internal val institutionHints=institutionTerms+setOf("btech","semester","cgpa","student","degree","graduation","department","manipal","iit","nit","bits","faculty")
internal fun tokenMatches(docTerms:Set<String>,token:String):Boolean{
    if(token in docTerms)return true
    if(token.length>=4 && token.endsWith("s") && !token.endsWith("ss") && token.dropLast(1) in docTerms)return true
    if(token.length>=3 && !token.endsWith("s") && docTerms.any {it.length>=4 && it.endsWith("s") && !it.endsWith("ss") && it.dropLast(1)==token})return true
    if(token in institutionTerms && docTerms.any {it in institutionHints})return true
    return false
}
internal fun termsMatchAll(docTerms:Set<String>,required:Set<String>)=required.all {tokenMatches(docTerms,it)}
private val words=Regex("""[\p{L}\p{N}]+""")
internal fun terms(value:String):Set<String>{
    val normalized=value.folded().replace("date of birth","birthday").replace("birth date","birthday")
        .replace("e-mail","email").replace("wi-fi","wifi").replace("rollno","roll number").replace("phone number","phone")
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
    private val factWords=setOf("number","email","phone","address","date","deadline","password","id","code","cgpa","gpa","salary","price","total","pnr","aadhar","pan","birthday","expiry","enrollment")
    val question=text.endsWith("?") || qualifier.isNotEmpty() || requested.isNotEmpty() ||
        text.startsWith("my ") || text.substringBefore(" ") in setOf("what","which","find","show","tell","get") ||
        "'s " in text || "’s " in text || tokens.any {it in factWords}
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
    private val fileIsInstitution=fileTokens.any {it in institutionHints}
    private var line=0
    private var head=listOf<String>()
    private var separator='\u0000'
    private var previous=""
    private var anchor=""
    private var anchorLine=0
    private var anchorTerms=emptySet<String>()
    private var docInstitution=fileIsInstitution
    private fun evidence(label:String,answer:String,excerpt:String,original:String=excerpt,at:Int=line)=
        Evidence(answer.take(320),excerpt.take(380),at,original.take(4096),label.take(80))
    private fun passage(row:String):Evidence{
        val index=words.findAll(row).firstOrNull { m->
            val w=setOf(m.value.folded())
            target.any { t->tokenMatches(w,t) }
        }?.range?.first?:0
        val start=(index-80).coerceAtLeast(0)
        return evidence("Matching passage","",(if(start>0)"…" else "")+row.drop(start).take(340)+(if(row.length>start+340)"…" else ""),row)
    }
    private fun relevant(keys:Set<String>)=keys.isNotEmpty() &&
        (if(query.requested.isNotEmpty())termsMatchAll(keys,query.requested) else termsMatchAll(target,keys) || keys.any { it in query.qualifier })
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
        val delimiter=when{
            '\t' in row->'\t'
            '|' in row->'|'
            ';' in row->';'
            file.endsWith(".csv",true) && ',' in row->','
            row.contains(Regex("""\s{2,}"""))->' '
            ',' in row->','
            else->null
        }
        val rowTerms=terms(row)
        if(rowTerms.any {it in institutionHints})docInstitution=true
        val effectiveTerms=if(docInstitution)rowTerms+institutionTerms else rowTerms
        if(delimiter!=null){
            val cells=if(delimiter==' ')row.split(Regex("""\s{2,}""")).map {it.trim()} else splitCells(row,delimiter)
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
                        val other=keys.filterIndexed { i,_->i!=col }.flatten().toSet()+(if(docInstitution)institutionTerms else emptySet())
                        relevant(key) && cells[col].isNotBlank() && termsMatchAll(other,needed) &&
                            (needed.isNotEmpty() || query.requested.isNotEmpty() || target==key)
                    }
                    val chosen=candidates.singleOrNull()?:candidates.filter { terms(head[it])==query.requested }.singleOrNull()
                    if(chosen!=null){
                        val summary=head.indices.filter { it==chosen || keys[it].any {k->tokenMatches(target,k)} }.joinToString("  ·  ") {head[it]+": "+cells[it]}
                        return evidence(head[chosen],cells[chosen],summary,head.joinToString("  |  ")+"\n"+cells.joinToString("  |  "))
                    }
                    if(termsMatchAll(effectiveTerms,target))return passage(row)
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
            if(termsMatchAll(effectiveTerms,target) && key.any {tokenMatches(target,it)} && value.isNotBlank() &&
                (query.requested.isEmpty() || termsMatchAll(key,query.requested)) &&
                (termsMatchAll(key,target) || (key.any {tokenMatches(target,it)} && key.size<=3))){
                return evidence(label,value,row)
            }
            val missing=target.filterNot {tokenMatches(key,it)}.toSet()
            if(relevant(key) && missing.isNotEmpty() && value.isNotBlank()){
                val anchorAll=if(docInstitution)anchorTerms+institutionTerms else anchorTerms
                val fileAll=if(docInstitution)fileTokens+institutionTerms else fileTokens
                if(line-anchorLine in 1..8 && termsMatchAll(anchorAll,missing))
                    return evidence(label,value,anchor+"  ·  "+row,anchor+"\n"+row,anchorLine)
                if(anchor.isBlank() && termsMatchAll(fileAll,missing))return evidence(label,value,row)
                if(prior.isNotBlank() && prior.length<90 && prior.none { it in ":=,|\t" } && termsMatchAll(terms(prior),missing))
                    return evidence(label,value,prior+"  ·  "+row,prior+"\n"+row,line-1)
            }
        }
        if(termsMatchAll(effectiveTerms,target))return passage(row)
        if(query.qualifier.isNotEmpty() && target.isNotEmpty() && termsMatchAll(effectiveTerms,target-query.qualifier) && rowTerms.any {it in query.qualifier})return passage(row)
        return null
    }
}
