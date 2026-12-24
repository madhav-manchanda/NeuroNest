package com.madhav.universalsearch

private const val field="""(?:roll|registration|regn?\.?)\s*(?:number|no\.?|num|id|#)"""
private const val qual="""(?:college|university|institute|school)\s+"""
private val question=Regex("""^(?:(?:what(?:'s| is)|find|show(?: me)?|get|search)\s+)?(?:the\s+)?(?:(?:$qual)?$field\s+(?:of |for )?(.+?)|(.+?)(?:['’]s)?\s+(?:$qual)?$field)[?.!]*$""")
fun rollPerson(input:String):String? {
    val match=question.matchEntire(input.folded())?:return null
    val raw=match.groupValues.drop(1).first { it.isNotEmpty() }.trim()
        .replace(Regex("""\b(?:college|university|institute|school)\b""")," ").replace(Regex("""\s+""")," ").trim()
    return raw.takeIf { it.length in 2..80 && it !in listOf("of","for","my") && it.all { c->c.isLetter() || c in " -.'’" } }
}
data class Evidence(val answer:String,val excerpt:String,val line:Int,val original:String=excerpt,val label:String="Roll number")

private const val id="""[a-zA-Z0-9]+(?:[-/._][a-zA-Z0-9]+)*"""
private val number=Regex("""(?i)\b$field\s*(?:is\b\s*)?[:=#–-]?\s*($id)(?![\w/-])""")
private val validId=Regex(id)
private fun valid(value:String)=value.length in 1..40 && value.any { it.isDigit() } && validId.matches(value)
private val namePrefix=Regex("""(?i)^(?:(?:student|candidate|full)\s+)?name\s*[:=-]?\s*""")
private val header=Regex("""(?i)^(?:student |candidate |full )?name$""")
private val rollHeader=Regex("(?i)^$field$")
private fun cells(row:String,delimiter:Char)=row.split(delimiter).map {it.trim().trim('"').trim()}

class RollMatcher(private val person:String) {
    private val alt=if(person.length>=4 && person.endsWith("s") && !person.endsWith("ss"))"(?:${Regex.escape(person)}|${Regex.escape(person.dropLast(1))})" else Regex.escape(person)
    private val who=Regex("""(?<![\p{L}\p{N}])$alt(?![\p{L}\p{N}])""")
    private var previous=""
    private var separator='\u0000'
    private var nameCol=-1
    private var rollCol=-1
    private var columns=0
    private var heading=""
    private var ordered=false
    private var reverse=false
    private var line=0
    fun read(raw:String):Evidence? {
        line++
        if(raw.length>4096){previous="";return null}
        val row=raw.trim(' ','\r','\uFEFF').take(4096)
        val before=previous
        previous=row
        if(row.isBlank())return null
        val delim=when{
            '\t' in row->'\t'
            '|' in row->'|'
            ';' in row->';'
            row.contains(Regex("""\s{2,}"""))->' '
            ',' in row->','
            else->null
        }
        if(delim!=null){
            val parts=if(delim==' ')row.split(Regex("""\s{2,}""")).map {it.trim().trim('"').trim()} else cells(row,delim)
            val n=parts.indexOfFirst {header.matches(it)}
            val r=parts.indexOfFirst {rollHeader.matches(it)}
            if(n>=0 && r>=0){
                heading=row;separator=delim;nameCol=n;rollCol=r;columns=parts.size
                return null
            }
            if(separator==delim){
                if(parts.size!=columns || !who.containsMatchIn(parts[nameCol].folded()))return null
                val code=parts[rollCol]
                return if(valid(code))Evidence(code,"Name: "+parts[nameCol].take(100)+"  ·  Roll no: "+code,line,heading+"\n"+row) else null
            }
        }
        val flat=row.folded()
        if(flat.matches(Regex("""(?:student )?name $field|$field (?:student )?name"""))){
            ordered=true;reverse=flat.startsWith("roll") || flat.startsWith("reg");return null
        }
        if(ordered && who.containsMatchIn(flat)){
            val code=if(reverse)row.substringBefore(' ') else row.substringAfterLast(' ')
            val rest=if(reverse)row.substringAfter(' ') else row.substringBeforeLast(' ')
            if(valid(code) && rest.none { it.isDigit() })return Evidence(code,row.take(180),line)
        }
        val hit=number.findAll(row).singleOrNull()?:return null
        val code=hit.groupValues[1]
        if(!valid(code))return null
        fun matchesName(s:String):Boolean{
            val clean=namePrefix.replaceFirst(s.trim(' ',':',',',';','|','\t','-','–'),"").folded()
            return who.containsMatchIn(clean) && clean.split(" ").size<=5 &&
                clean.all { it.isLetter() || it in " -.'’" } && !clean.contains(" and ")
        }
        val left=row.take(hit.range.first)
        val right=row.drop(hit.range.last+1)
        if((matchesName(left) && right.trim().trimEnd('.').isBlank()) ||
            (left.isBlank() && matchesName(right)))return Evidence(code,row.take(200),line)
        if(left.isBlank() && right.trim().trimEnd('.').isBlank() && matchesName(before))
            return Evidence(code,before.take(100)+"  ·  "+row.take(100),line-1,before+"\n"+row)
        return null
    }
}
