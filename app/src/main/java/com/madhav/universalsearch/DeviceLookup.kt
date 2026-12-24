package com.madhav.universalsearch

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.text.format.DateFormat
import java.util.Date

internal val phoneIntentWords=setOf("phone","number","mobile","call","dial","contact","cell","whatsapp","tel","telephone")
internal val emailIntentWords=setOf("email","mail","gmail","address")
internal val calendarIntentWords=setOf("meeting","appointment","schedule","event","calendar","class","exam","flight","trip","when")
internal val lookupNoiseWords=phoneIntentWords+emailIntentWords+calendarIntentWords+institutionTerms+setOf(
    "find","show","get","tell","give","whats","what","where","who","which","my","the","of","for","details","detail","info","id","roll","registration","enrollment"
)

internal fun stripPossessive(word:String):String{
    val w=word.folded().replace("’","'")
    return when{
        w.endsWith("'s") && w.length>3->w.dropLast(2)
        w.endsWith("s") && w.length>=4 && !w.endsWith("ss")->w.dropLast(1)
        else->w
    }
}

internal fun contactMatchScore(displayName:String,query:DocumentQuery):Int{
    val rawTokens=query.tokens.filterNot {it in lookupNoiseWords}
    if(rawTokens.isEmpty())return 0
    val nameTerms=terms(displayName)
    val nameFold=displayName.folded()
    if(nameTerms.isEmpty())return 0
    val matched=rawTokens.count {q->
        val stem=stripPossessive(q)
        nameTerms.any {nt->nt==q || nt==stem || (stem.length>=3 && nt.startsWith(stem))}
    }
    if(matched<rawTokens.size)return 0
    val wantsPhone=query.tokens.any {it in phoneIntentWords}
    val wantsEmail=query.tokens.any {it in emailIntentWords}
    var score=matched*10
    if(rawTokens.size==1 && nameFold==stripPossessive(rawTokens[0]))score+=15
    if(nameFold.startsWith(stripPossessive(rawTokens[0])))score+=5
    if(wantsPhone || wantsEmail)score+=8
    return score
}

internal fun isPhoneQuery(query:DocumentQuery)=
    query.tokens.any {it in phoneIntentWords} &&
        query.tokens.none {it in setOf("roll","registration","enrollment","passport","aadhar","pan","pnr","account","train","flight","order")}

internal fun isEmailQuery(query:DocumentQuery)=
    query.tokens.any {it in setOf("email","mail","gmail")}

internal fun Context.lookupContacts(query:DocumentQuery):List<Finding>{
    if(!allowed("People"))return emptyList()
    val wantsPhone=isPhoneQuery(query)
    val wantsEmail=isEmailQuery(query)
    if(!wantsPhone && !wantsEmail)return emptyList()
    val nameTokens=query.tokens.filterNot {it in lookupNoiseWords}
    if(nameTokens.isEmpty())return emptyList()
    // Avoid hijacking "college registration number" etc.
    if(query.roll!=null)return emptyList()

    val out=mutableListOf<Pair<Int,Finding>>()
    if(wantsPhone){
        val seenNums=hashSetOf<String>()
        runCatching {
            val cols=arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL
            )
            val first=stripPossessive(nameTokens.first())
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                cols,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$first%"),
                null
            )?.use {c->
                while(c.moveToNext()){
                    val cid=c.getLong(0)
                    val lookupKey=c.getString(1).orEmpty()
                    val name=c.getString(2).orEmpty()
                    val num=c.getString(3).orEmpty().trim()
                    if(name.isBlank() || num.isBlank())continue
                    val score=contactMatchScore(name,query)
                    if(score<=0)continue
                    val digits=num.filter(Char::isDigit).takeLast(10)
                    if(digits.isNotEmpty() && !seenNums.add("$cid:$digits"))continue
                    val typeLabel=ContactsContract.CommonDataKinds.Phone.getTypeLabel(resources,c.getInt(4),c.getString(5)).toString().ifBlank {"Phone"}
                    val uri=ContactsContract.Contacts.getLookupUri(cid,lookupKey)?:ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI,cid)
                    out+=score to Finding(
                        file="Contacts",
                        uri=uri,
                        where=typeLabel,
                        proof=Evidence(num,"$name  ·  $typeLabel: $num",1,"$name\n$typeLabel: $num","Phone number")
                    )
                }
            }
        }
    }
    if(wantsEmail){
        val seenEmails=hashSetOf<String>()
        runCatching {
            val cols=arrayOf(
                ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                ContactsContract.CommonDataKinds.Email.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Email.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Email.ADDRESS,
                ContactsContract.CommonDataKinds.Email.TYPE,
                ContactsContract.CommonDataKinds.Email.LABEL
            )
            val first=stripPossessive(nameTokens.first())
            contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                cols,
                "${ContactsContract.CommonDataKinds.Email.DISPLAY_NAME} LIKE ?",
                arrayOf("%$first%"),
                null
            )?.use {c->
                while(c.moveToNext()){
                    val cid=c.getLong(0)
                    val lookupKey=c.getString(1).orEmpty()
                    val name=c.getString(2).orEmpty()
                    val email=c.getString(3).orEmpty().trim()
                    if(name.isBlank() || email.isBlank())continue
                    val score=contactMatchScore(name,query)
                    if(score<=0)continue
                    if(!seenEmails.add("$cid:${email.lowercase()}"))continue
                    val typeLabel=ContactsContract.CommonDataKinds.Email.getTypeLabel(resources,c.getInt(4),c.getString(5)).toString().ifBlank {"Email"}
                    val uri=ContactsContract.Contacts.getLookupUri(cid,lookupKey)?:ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI,cid)
                    out+=score to Finding(
                        file="Contacts",
                        uri=uri,
                        where=typeLabel,
                        proof=Evidence(email,"$name  ·  $typeLabel: $email",1,"$name\n$typeLabel: $email","Email address")
                    )
                }
            }
        }
    }
    return out.sortedByDescending {it.first}.map {it.second}.take(6)
}

internal fun Context.lookupCalendar(query:DocumentQuery):List<Finding>{
    if(!allowed("Calendar"))return emptyList()
    val calTokens=query.tokens.filterNot {it in lookupNoiseWords}
    if(calTokens.isEmpty())return emptyList()
    val wantsCal=query.tokens.any {it in calendarIntentWords} || query.qualifier.contains("date")
    if(!wantsCal)return emptyList()
    val out=mutableListOf<Finding>()
    runCatching {
        val cols=arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.EVENT_LOCATION
        )
        val first=stripPossessive(calTokens.first())
        contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            cols,
            "deleted=0 AND title LIKE ?",
            arrayOf("%$first%"),
            "${CalendarContract.Events.DTSTART} DESC"
        )?.use {c->
            while(c.moveToNext() && out.size<4){
                val id=c.getLong(0)
                val title=c.getString(1).orEmpty()
                val start=c.getLong(2)
                val loc=c.getString(3).orEmpty()
                val titleTerms=terms("$title $loc")
                if(calTokens.all {q->tokenMatches(titleTerms,q) || titleTerms.any {it.startsWith(stripPossessive(q))}}){
                    val whenStr=DateFormat.getMediumDateFormat(this).format(Date(start))+" · "+DateFormat.getTimeFormat(this).format(Date(start))
                    val detail=listOfNotNull(title,whenStr,loc.takeIf {it.isNotBlank()}).joinToString("  ·  ")
                    out+=Finding(
                        file="Calendar",
                        uri=ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI,id),
                        where=whenStr,
                        proof=Evidence(whenStr,detail,1,detail,"Calendar event")
                    )
                }
            }
        }
    }
    return out
}
