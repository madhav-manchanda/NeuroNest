package com.madhav.universalsearch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.net.URLEncoder
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject

data class TicketPassenger(
    val name:String="",
    val age:String="",
    val gender:String="",
    val status:String="",
    val coach:String="",
    val seat:String="",
    val quota:String=""
)

data class TicketInfo(
    val category:String="Ticket",
    val fromCode:String="",
    val fromName:String="",
    val toCode:String="",
    val toName:String="",
    val departTime:String="",
    val arriveTime:String="",
    val journeyDate:String="",
    val pnr:String="",
    val serviceNo:String="",
    val serviceName:String="",
    val travelClass:String="",
    val quota:String="",
    val platform:String="",
    val fare:String="",
    val convenienceFee:String="",
    val passengers:List<TicketPassenger> = emptyList(),
    val notes:List<String> = emptyList()
){
    val hasStructuredData:Boolean get()=
        pnr.isNotBlank() || serviceNo.isNotBlank() || (fromCode.isNotBlank() && toCode.isNotBlank()) ||
            (fromName.isNotBlank() && toName.isNotBlank()) || passengers.isNotEmpty() || fare.isNotBlank()

    fun suggestedTitle(fallback:String):String{
        val route=when{
            fromCode.isNotBlank() && toCode.isNotBlank()->"$fromCode → $toCode"
            fromName.isNotBlank() && toName.isNotBlank()->"${fromName.take(18)} → ${toName.take(18)}"
            else->""
        }
        return when{
            route.isNotBlank() && serviceNo.isNotBlank()->"$route · $serviceNo"
            route.isNotBlank() && serviceName.isNotBlank()->"$route · ${serviceName.take(28)}"
            route.isNotBlank()->route
            serviceName.isNotBlank()->serviceName.take(60)
            pnr.isNotBlank()->"$category · PNR $pnr"
            else->fallback
        }
    }

    fun compactSummary():String{
        val parts=mutableListOf<String>()
        if(serviceNo.isNotBlank() || serviceName.isNotBlank()){
            parts+=listOf(serviceNo,serviceName).filter {it.isNotBlank()}.joinToString(" · ")
        }
        if(fromName.isNotBlank() || toName.isNotBlank()){
            parts+="${fromName.ifBlank {fromCode}} → ${toName.ifBlank {toCode}}"
        }
        if(departTime.isNotBlank())parts+="Dep: $departTime"
        if(pnr.isNotBlank())parts+="PNR: $pnr"
        val p0=passengers.firstOrNull()
        if(p0!=null){
            val seatLine=listOf(p0.status,p0.coach,p0.seat).filter {it.isNotBlank()}.joinToString("/")
            if(seatLine.isNotBlank())parts+=if(passengers.size>1)"$seatLine (+${passengers.size-1})" else seatLine
        }
        if(fare.isNotBlank())parts+="Fare: $fare"
        return parts.joinToString("\n").take(420)
    }

    fun toJson():String{
        val arr=JSONArray()
        passengers.forEach {p->
            arr.put(JSONObject().put("n",p.name).put("a",p.age).put("g",p.gender).put("s",p.status).put("c",p.coach).put("st",p.seat).put("q",p.quota))
        }
        val notesArr=JSONArray()
        notes.forEach {notesArr.put(it)}
        return JSONObject()
            .put("cat",category).put("fc",fromCode).put("fn",fromName).put("tc",toCode).put("tn",toName)
            .put("dt",departTime).put("at",arriveTime).put("jd",journeyDate).put("pnr",pnr)
            .put("sno",serviceNo).put("snm",serviceName).put("cls",travelClass).put("qta",quota)
            .put("plat",platform).put("fare",fare).put("fee",convenienceFee)
            .put("pax",arr).put("notes",notesArr)
            .toString()
    }

    companion object{
        fun fromJson(raw:String):TicketInfo?{
            if(raw.isBlank())return null
            return runCatching {
                val j=JSONObject(raw)
                val paxArr=j.optJSONArray("pax")
                val pax=if(paxArr!=null)List(paxArr.length()){i->
                    val o=paxArr.getJSONObject(i)
                    TicketPassenger(o.optString("n"),o.optString("a"),o.optString("g"),o.optString("s"),o.optString("c"),o.optString("st"),o.optString("q"))
                } else emptyList()
                val nArr=j.optJSONArray("notes")
                val notes=if(nArr!=null)List(nArr.length()){i->nArr.getString(i)} else emptyList()
                TicketInfo(
                    category=j.optString("cat","Ticket"),
                    fromCode=j.optString("fc"),fromName=j.optString("fn"),
                    toCode=j.optString("tc"),toName=j.optString("tn"),
                    departTime=j.optString("dt"),arriveTime=j.optString("at"),
                    journeyDate=j.optString("jd"),pnr=j.optString("pnr"),
                    serviceNo=j.optString("sno"),serviceName=j.optString("snm"),
                    travelClass=j.optString("cls"),quota=j.optString("qta"),
                    platform=j.optString("plat"),fare=j.optString("fare"),
                    convenienceFee=j.optString("fee"),passengers=pax,notes=notes
                )
            }.getOrNull()
        }
    }
}

internal val ticketNoise=Regex("""(?i)\b(please check correct|dial 139|sms rail|electronic reservation slip|irctc\s*catering|printed on|customer care|toll free|e-ticket|important information|terms and conditions|booked from|gst|sac code|ir recovers|only \d+% of cost|happy journey|passengers? must carry|original id|valid photo id|not transferrable|insurance|vikalp|cancellation|refund rules|helpdesk|enquiry)\b""")
private val trainCodeMap=mapOf(
    "NDLS" to "New Delhi","DLI" to "Old Delhi","NZM" to "Hazrat Nizamuddin","ANVT" to "Anand Vihar",
    "BPL" to "Bhopal Junction","RKMP" to "Rani Kamalapati","JP" to "Jaipur","BCT" to "Mumbai Central",
    "MMCT" to "Mumbai Central","CSMT" to "Chhatrapati Shivaji Maharaj Terminus","LTT" to "Lokmanya Tilak T",
    "BDTS" to "Bandra Terminus","SBC" to "KSR Bengaluru","YPR" to "Yesvantpur","MAS" to "Chennai Central",
    "HWH" to "Howrah Junction","SDAH" to "Sealdah","PNBE" to "Patna Junction","LKO" to "Lucknow",
    "CNB" to "Kanpur Central","ADI" to "Ahmedabad","PNQ" to "Pune","PUNE" to "Pune Junction",
    "SC" to "Secunderabad","HYB" to "Hyderabad","AGC" to "Agra Cantt","GWL" to "Gwalior",
    "JHS" to "Jhansi","VGLJ" to "Virangana Lakshmibai Jhansi","JBP" to "Jabalpur","BSB" to "Varanasi",
    "PRYJ" to "Prayagraj","CDG" to "Chandigarh","ASR" to "Amritsar","JAT" to "Jammu Tawi",
    "JU" to "Jodhpur","UDZ" to "Udaipur","AII" to "Ajmer","KOTA" to "Kota","NGP" to "Nagpur",
    "BJU" to "Barauni","GKP" to "Gorakhpur","INDB" to "Indore","ST" to "Surat","BRC" to "Vadodara"
)
private val quotaExpand=mapOf(
    "GN" to "General","TQ" to "Tatkal","PT" to "Premium Tatkal","LD" to "Ladies",
    "SS" to "Senior Citizen","DF" to "Defence","DP" to "Duty Pass","HO" to "High Official","PH" to "Divyangjan"
)
private val classExpand=mapOf(
    "1A" to "AC First Class (1A)","2A" to "AC 2 Tier (2A)","3A" to "AC 3 Tier (3A)",
    "3E" to "AC 3 Economy (3E)","CC" to "AC Chair Car (CC)","EC" to "Exec. Chair Car (EC)",
    "SL" to "Sleeper (SL)","2S" to "Second Sitting (2S)","FC" to "First Class (FC)"
)
private val ignoreUpperCodes=setOf(
    "PNR","CNF","WL","RAC","SL","CC","EC","AC","GN","TQ","PT","LD","SS","DF","DP","HO","PH",
    "MALE","MEM","AGE","QTY","SMS","OTP","GST","SAC","INR","USD","EUR","PDF","URL","ETA","ETD",
    "IRCTC","INDIA","RAIL","TRAIN","CLASS","QUOTA","FROM","DATE","TIME","SEAT","GATE","FARE",
    "TOTAL","BOOK","CONF","WAIT","PASS","TICK","NAME","NO","ID","KM","HRS","MIN","AM","PM",
    "JAN","FEB","MAR","APR","MAY","JUN","JUL","AUG","SEP","OCT","NOV","DEC","MON","TUE","WED",
    "THU","FRI","SAT","SUN","RLWL","PQWL","TQWL","GNWL","CAN","MOD","NOS","TAX","FEE","REF",
    "BOARD","START","CHART","COACH","BERTH","UB","LB","MB","SU","NC","WS","AS","MS","TB","PF"
)

private fun prettyStationName(raw:String):String{
    val clean=raw.replace(Regex("""\([^)]*\)"""),"").replace(Regex("""\s+""")," ").trim(' ','-','–','/',':',',','.')
    if(clean.isBlank())return ""
    val upper=clean.uppercase()
    if(clean.count {it.isUpperCase()}>clean.count {it.isLetter()}*0.7){
        return clean.lowercase().split(" ").joinToString(" "){w->w.replaceFirstChar {it.uppercase()}}
    }
    if(trainCodeMap.containsKey(upper))return trainCodeMap[upper]!!
    return clean
}

private fun prettyTime(raw:String):String{
    val t=raw.replace(Regex("""\s+""")," ").trim()
    val hm=Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""").find(t)?:return t
    val h24=hm.groupValues[1].toInt()
    val m=hm.groupValues[2]
    if(Regex("""(?i)\b(?:am|pm)\b""").containsMatchIn(t))return t
    val ampm=if(h24>=12)"pm" else "am"
    val h12=when{h24==0->12;h24>12->h24-12;else->h24}
    val datePart=t.replace(hm.value,"").trim(' ','/','-','•','·',',')
    val time12="$h12:$m $ampm"
    return if(datePart.isNotBlank())"$datePart / $time12" else time12
}

fun parseTicketInfo(rawText:String,fallbackTitle:String=""):TicketInfo{
    val norm=rawText.replace("\r\n","\n").replace("\r","\n")
    val allLines=norm.lines().map {it.replace(Regex("""\s+""")," ").trim()}.filter {it.isNotBlank()}
    val useful=allLines.filterNot {ticketNoise.containsMatchIn(it)}
    val joined=useful.joinToString("\n")
    val lower=norm.lowercase()

    // 1. Category detection
    val category=when{
        Regex("""\b(pnr|irctc|train|railway|coach|berth|shatabdi|rajdhani|vande bharat|duronto|express|sf exp|ndls|junction)\b""").containsMatchIn(lower)->"Trains"
        Regex("""\b(flight|boarding pass|airline|indigo|air india|vistara|spicejet|akasa|airasia|gate|terminal|iata|departure gate)\b""").containsMatchIn(lower)->"Flights"
        Regex("""\b(bus|redbus|volvo|sleeper coach|abhibus|boarding point|dropping point|ksrtc|msrtc|rsrtc)\b""").containsMatchIn(lower)->"Bus"
        Regex("""\b(movie|cinema|pvr|inox|cinepolis|bookmyshow|screen|audi|showtime|popcorn)\b""").containsMatchIn(lower)->"Movie"
        Regex("""\b(concert|event|pass|admit one|entry gate|venue|stadium|festival|conference|summit|qr code)\b""").containsMatchIn(lower)->"Event"
        else->"Ticket"
    }

    // 2. PNR / Booking reference
    val pnr=when(category){
        "Trains"->Regex("""(?i)\bpnr\b[^0-9]{0,20}(\d{3}[-\s]?\d{3}[-\s]?\d{4}|\d{10})\b""").find(norm)?.groupValues?.get(1)?.filter(Char::isDigit)
            ?:Regex("""(?<!\d)(\d{10})(?!\d)""").find(joined)?.groupValues?.get(1)?.takeIf {!it.startsWith("1800")}
            ?:""
        else->Regex("""(?i)\b(?:pnr|booking\s*(?:id|ref|no\.?|number)|confirmation\s*(?:code|no\.?)|ref(?:erence)?)\s*[:#\-]?\s*([A-Z0-9]{5,14})\b""").find(norm)?.groupValues?.get(1)?:""
    }

    // 3. Train / Flight number & name
    var serviceNo=""
    var serviceName=""
    if(category=="Trains"){
        val tn=Regex("""(?i)\b(\d{5})\s*[/\-–:]\s*([A-Z][A-Z0-9 .\-]{2,36})""").find(joined)
        if(tn!=null){
            serviceNo=tn.groupValues[1]
            serviceName=tn.groupValues[2].trim(' ','-','/','.',',')
                .replace(Regex("""(?i)\s+\b(class|quota|distance|booking|date|pnr|coach|seat|from|to|sl|cc|ec|1a|2a|3a|3e|2s|gn|tq|general|tatkal)\b.*$"""),"").trim()
        }else{
            serviceNo=Regex("""(?i)\btrain\s*(?:no\.?|number)?\s*[:\-]?\s*(\d{5})\b""").find(norm)?.groupValues?.get(1)
                ?:Regex("""(?<!\d)(1\d{4}|2\d{4}|0\d{4})(?!\d)""").find(joined)?.groupValues?.get(1).orEmpty()
            serviceName=Regex("""(?i)\btrain\s*name\s*[:\-]?\s*([A-Z][A-Z0-9 .]{2,36})""").find(norm)?.groupValues?.get(1)?.trim().orEmpty()
        }
    }else if(category=="Flights"){
        val fn=Regex("""\b([A-Z0-9]{2}[-\s]?\d{2,4})\b""").find(joined)
        if(fn!=null && fn.groupValues[1].any(Char::isLetter) && fn.groupValues[1].any(Char::isDigit)){
            serviceNo=fn.groupValues[1].replace(" ","")
        }
        serviceName=Regex("""(?i)\b(IndiGo|Air India|Vistara|SpiceJet|Akasa Air|AirAsia|Emirates|Qatar Airways|Etihad|Lufthansa|Singapore Airlines|British Airways)\b""").find(norm)?.value.orEmpty()
    }

    // 4. Route (From / To codes & names)
    var fromCode=""
    var fromName=""
    var toCode=""
    var toName=""
    // Pattern A: "New Delhi (NDLS)" style mentions
    val stationMentions=Regex("""([A-Za-z][A-Za-z .]{2,26}?)\s*\(\s*([A-Z]{2,5})\s*\)""").findAll(joined)
        .filter {it.groupValues[2] !in ignoreUpperCodes}
        .map {prettyStationName(it.groupValues[1]) to it.groupValues[2]}
        .distinctBy {it.second}
        .toList()
    if(stationMentions.size>=2){
        fromName=stationMentions[0].first;fromCode=stationMentions[0].second
        toName=stationMentions[1].first;toCode=stationMentions[1].second
    }
    // Pattern B: "NDLS - BPL" or "NDLS → BPL" or "NDLS to BPL"
    if(fromCode.isBlank() || toCode.isBlank()){
        val arrow=Regex("""\b([A-Z]{2,4})\s*(?:→|->|to|–|—|-)\s*([A-Z]{2,4})\b""").findAll(joined)
            .firstOrNull {m->m.groupValues[1] !in ignoreUpperCodes && m.groupValues[2] !in ignoreUpperCodes && m.groupValues[1]!=m.groupValues[2]}
        if(arrow!=null){
            fromCode=arrow.groupValues[1]
            toCode=arrow.groupValues[2]
            if(fromName.isBlank())fromName=trainCodeMap[fromCode].orEmpty()
            if(toName.isBlank())toName=trainCodeMap[toCode].orEmpty()
        }
    }
    // Pattern C: "From: New Delhi" / "Boarding At: New Delhi" / "To: Bhopal Junction"
    if(fromName.isBlank()){
        val fm=Regex("""(?i)\b(?:from|boarding\s*(?:at|from)?|origin|booked\s*from)\s*[:\-]?\s*([A-Za-z][A-Za-z .]{2,28})""").find(joined)
        if(fm!=null){
            val cand=prettyStationName(fm.groupValues[1].replace(Regex("""(?i)\s+(to|on|at|date|time|departure).*$"""),""))
            if(cand.length>=3 && !cand.equals("Railway",true))fromName=cand
        }
    }
    if(toName.isBlank()){
        val tm=Regex("""(?i)\b(?:to|destination|arrival\s*(?:at)?|upto|dropping)\s*[:\-]?\s*([A-Za-z][A-Za-z .]{2,28})""").find(joined)
        if(tm!=null){
            val cand=prettyStationName(tm.groupValues[1].replace(Regex("""(?i)\s+(on|at|date|time|arrival|platform|class|quota).*$"""),""))
            if(cand.length>=3 && !cand.equals("Railway",true))toName=cand
        }
    }
    // Pattern D: Known station code tokens standalone (e.g. IRCTC table cells)
    if(category=="Trains" && (fromCode.isBlank() || toCode.isBlank())){
        val knownCodes=Regex("""\b([A-Z]{2,4})\b""").findAll(joined)
            .map {it.groupValues[1]}
            .filter {trainCodeMap.containsKey(it)}
            .distinct()
            .toList()
        if(knownCodes.size>=2){
            fromCode=knownCodes[0];if(fromName.isBlank())fromName=trainCodeMap[fromCode].orEmpty()
            toCode=knownCodes[1];if(toName.isBlank())toName=trainCodeMap[toCode].orEmpty()
        }
    }
    if(fromCode.isBlank() && fromName.length>=3)fromCode=fromName.take(3).uppercase()
    if(toCode.isBlank() && toName.length>=3)toCode=toName.take(3).uppercase()

    // 5. Dates & times
    val datePattern=Regex("""\b(\d{1,2}[-/ ](?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[-/ ]\d{2,4}|\d{1,2}[-/]\d{1,2}[-/]\d{2,4})\b""",RegexOption.IGNORE_CASE)
    val timePattern=Regex("""\b([01]?\d|2[0-3]):[0-5]\d(?:\s*(?:am|pm))?\b""",RegexOption.IGNORE_CASE)
    val dateTimeMatches=Regex("""\b(\d{1,2}[-/ ](?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[-/ ]\d{2,4}\s*[,/|\s]\s*[01]?\d:[0-5]\d(?:\s*(?:am|pm))?|[01]?\d:[0-5]\d(?:\s*(?:am|pm))?\s*[,/|\s]\s*\d{1,2}[-/ ](?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[-/ ]\d{2,4})\b""",RegexOption.IGNORE_CASE)
        .findAll(joined).map {prettyTime(it.value)}.distinct().toList()
    val dates=datePattern.findAll(joined).map {it.value.replace("-"," ")}.distinct().toList()
    val times=timePattern.findAll(joined).map {prettyTime(it.value)}.distinct().toList()
    val journeyDate=Regex("""(?i)\b(?:date\s*of\s*journey|journey\s*date|start\s*date|travel\s*date|date)\s*[:\-]?\s*(\d{1,2}[-/ ](?:[A-Za-z]{3,9}|\d{1,2})[-/ ]\d{2,4})""").find(joined)?.groupValues?.get(1)?.replace("-"," ")
        ?:dates.firstOrNull().orEmpty()
    val departTime=dateTimeMatches.getOrNull(0)
        ?:Regex("""(?i)\b(?:departure|dep\.?|boarding\s*time|scheduled\s*departure)\s*(?:time)?\s*[*:\-]?\s*([01]?\d:[0-5]\d(?:\s*(?:am|pm))?)""").find(joined)?.groupValues?.get(1)?.let {t->
            val pt=prettyTime(t)
            if(journeyDate.isNotBlank())"$journeyDate / $pt" else pt
        }
        ?:times.getOrNull(0)?.let {if(journeyDate.isNotBlank())"$journeyDate / $it" else it}.orEmpty()
    val arriveTime=dateTimeMatches.getOrNull(1)
        ?:Regex("""(?i)\b(?:arrival|arr\.?)\s*(?:time)?\s*[*:\-]?\s*([01]?\d:[0-5]\d(?:\s*(?:am|pm))?)""").find(joined)?.groupValues?.get(1)?.let {t->
            val pt=prettyTime(t)
            val arrDate=dates.getOrNull(1)?:journeyDate
            if(arrDate.isNotBlank())"$arrDate / $pt" else pt
        }
        ?:times.getOrNull(1)?.let {val d=dates.getOrNull(1)?:journeyDate; if(d.isNotBlank())"$d / $it" else it}.orEmpty()

    // 6. Class, Quota, Platform / Gate
    val rawClass=Regex("""(?i)\b(AC\s*Chair\s*Car|Exec\.?\s*Chair\s*Car|AC\s*First\s*Class|AC\s*[23]\s*Tier|AC\s*3\s*Economy|Sleeper|Second\s*Sitting|First\s*Class|1A|2A|3A|3E|CC|EC|SL|2S)\b""").find(joined)?.value?.uppercase().orEmpty()
    val travelClass=classExpand[rawClass]?:rawClass
    val rawQuota=Regex("""(?i)\b(General|Tatkal|Premium\s*Tatkal|Ladies|Senior\s*Citizen|GN|TQ|PT|LD|SS|DF|DP)\b""").find(joined)?.value.orEmpty()
    val quota=quotaExpand[rawQuota.uppercase()]?:rawQuota.replaceFirstChar {it.uppercase()}
    val platform=Regex("""(?i)\b(?:platform|pf|gate|terminal|screen|audi)\s*(?:no\.?|number)?\s*[:\-]?\s*([A-Z0-9]{1,6})\b""").find(joined)?.groupValues?.get(1).orEmpty()

    // 7. Fare & fee
    val fare=Regex("""(?i)\b(?:total\s*fare|ticket\s*fare|fare|total\s*amount|amount\s*paid)\s*[:\-]?\s*(?:₹|Rs\.?|INR)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""").find(norm)?.groupValues?.get(1)?.let {"₹${it.removeSuffix(".00")}"}
        ?:Regex("""(?:₹|Rs\.?\s*)([0-9][0-9,]*(?:\.[0-9]{1,2})?)""").find(norm)?.groupValues?.get(1)?.let {"₹${it.removeSuffix(".00")}"}
        .orEmpty()
    val fee=Regex("""(?i)\b(?:convenience\s*fee|irctc\s*fee|booking\s*fee|pg\s*charges?)\s*[:\-]?\s*(?:₹|Rs\.?|INR)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""").find(norm)?.groupValues?.get(1)?.let {"₹${it.removeSuffix(".00")}"}
        .orEmpty()

    // 8. Passengers
    val passengers=mutableListOf<TicketPassenger>()
    val irctcPax=Regex("""(?im)^(?:\d+[.)]\s+)?([A-Z][A-Za-z .]{2,26}?)\s+(\d{1,3})\s+(M|F|T|Male|Female)\b.*?(CNF|WL|RAC|RLWL|PQWL|TQWL|GNWL|CAN)[/\s,-]*([A-Z]{1,2}\d{1,2})?[/\s,-]*(\d{1,3})?[/\s,-]*([A-Z]{2})?""")
    irctcPax.findAll(joined).forEach {m->
        passengers+=TicketPassenger(
            name=prettyStationName(m.groupValues[1]),
            age=m.groupValues[2],
            gender=m.groupValues[3].take(1).uppercase(),
            status=m.groupValues[4].uppercase(),
            coach=m.groupValues[5].uppercase(),
            seat=listOf(m.groupValues[6],m.groupValues[7].uppercase()).filter {it.isNotBlank()}.joinToString("/"),
            quota=quota
        )
    }
    if(passengers.isEmpty()){
        // Fallback: catch status/coach/seat tokens even when name/age are split across columns
        val statusHits=Regex("""(?i)\b(CNF|WL|RAC|RLWL|PQWL|TQWL|GNWL)\s*[/\-,]?\s*([A-Z]{1,2}\d{1,2})?\s*[/\-,]?\s*(\d{1,3})?\s*[/\-,]?\s*(UB|LB|MB|SL|SU|NC|WS|AS|MS|CB)?\b""")
            .findAll(joined).filter {it.groupValues[2].isNotBlank() || it.groupValues[3].isNotBlank()}.take(6).toList()
        statusHits.forEachIndexed {idx,m->
            passengers+=TicketPassenger(
                name="Passenger ${idx+1}",
                status=m.groupValues[1].uppercase(),
                coach=m.groupValues[2].uppercase(),
                seat=listOf(m.groupValues[3],m.groupValues[4].uppercase()).filter {it.isNotBlank()}.joinToString("/"),
                quota=quota
            )
        }
    }
    if(passengers.isEmpty()){
        val seatOnly=Regex("""(?i)\b(?:seat|berth)\s*(?:no\.?|number)?\s*[:\-]?\s*([A-Z0-9/\-]{1,10})\b""").find(joined)?.groupValues?.get(1).orEmpty()
        val coachOnly=Regex("""(?i)\bcoach\s*(?:no\.?)?\s*[:\-]?\s*([A-Z]{1,2}\d{1,2})\b""").find(joined)?.groupValues?.get(1).orEmpty()
        if(seatOnly.isNotBlank() || coachOnly.isNotBlank()){
            passengers+=TicketPassenger(name="Passenger 1",coach=coachOnly.uppercase(),seat=seatOnly.uppercase(),quota=quota)
        }
    }

    val notes=listOf(
        "Your saved ticket is a local snapshot and may not reflect live updates.",
        if(category=="Trains")"Carry a valid original photo ID and check live PNR status before boarding." else "Use the original ticket or QR code for entry verification."
    )

    return TicketInfo(
        category=category,
        fromCode=fromCode,fromName=fromName,
        toCode=toCode,toName=toName,
        departTime=departTime,arriveTime=arriveTime,
        journeyDate=journeyDate,pnr=pnr,
        serviceNo=serviceNo,serviceName=serviceName,
        travelClass=travelClass,quota=quota,
        platform=platform,fare=fare,convenienceFee=fee,
        passengers=passengers,notes=notes
    )
}

private fun ticketAccent(category:String):Triple<Color,Color,ImageVector> = when(category){
    "Trains"->Triple(Color(0xffb7dcf7),Color(0xff0d1b2a),Icons.Outlined.Train)
    "Flights"->Triple(Color(0xfffde6b8),Color(0xff231706),Icons.Outlined.Flight)
    "Bus"->Triple(Color(0xffc2f3d6),Color(0xff0a2417),Icons.Outlined.DirectionsBus)
    "Movie"->Triple(Color(0xffdfd3fa),Color(0xff1e1333),Icons.Outlined.Movie)
    "Event"->Triple(Color(0xffffd6c2),Color(0xff2b1408),Icons.Outlined.ConfirmationNumber)
    else->Triple(Color(0xffb7dcf7),Color(0xff0d1b2a),Icons.Outlined.ConfirmationNumber)
}

@Composable fun TicketPassCard(
    item:Saved,
    info:TicketInfo,
    onOpen:()->Unit,
    onEdit:()->Unit
){
    val (bg,fg,icon)=ticketAccent(info.category)
    val subFg=fg.copy(alpha=0.72f)
    val shape=RoundedCornerShape(22.dp)
    val pax=info.passengers
    val firstPax=pax.firstOrNull()
    val paxLabel=when{
        pax.size>1->"${firstPax?.name?.ifBlank {"Passenger 1"}?:"Passenger 1"} and ${pax.size-1} more"
        firstPax!=null && firstPax.name.isNotBlank()->firstPax.name
        else->""
    }
    val coachVal=when{
        pax.size>1 && pax.map {it.coach}.distinct().size>1->"Group"
        !firstPax?.coach.isNullOrBlank()->firstPax!!.coach
        info.platform.isNotBlank()->info.platform
        else->"-"
    }
    val seatVal=when{
        pax.size>1->"Group"
        !firstPax?.seat.isNullOrBlank()->firstPax!!.seat
        info.travelClass.isNotBlank()->info.travelClass.substringBefore(" ")
        else->"-"
    }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(bg).clickable{onOpen()}.padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)
    ){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Box(Modifier.size(28.dp).clip(CircleShape).background(fg),contentAlignment=Alignment.Center){
                Icon(icon,null,tint=bg,modifier=Modifier.size(16.dp))
            }
            Text(info.category,color=fg,fontSize=15.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
            if(pax.size>1){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Text("${pax.size}",color=fg,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                    Icon(Icons.Outlined.FilterNone,null,tint=fg,modifier=Modifier.size(15.dp))
                }
            }
            Box(Modifier.size(30.dp).clip(CircleShape).background(fg.copy(.1f)).clickable{onEdit()},contentAlignment=Alignment.Center){
                Icon(Icons.Outlined.Edit,"Edit ticket",tint=fg,modifier=Modifier.size(16.dp))
            }
        }
        if(info.fromCode.isNotBlank() || info.toCode.isNotBlank()){
            Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text(info.fromName.ifBlank {info.fromCode},color=subFg,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(info.toName.ifBlank {info.toCode},color=subFg,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.End,modifier=Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(info.fromCode.ifBlank {"---"},color=fg,fontFamily=dotFont,fontSize=28.sp,fontWeight=FontWeight.Bold,maxLines=1)
                    Box(Modifier.weight(1f).padding(horizontal=10.dp),contentAlignment=Alignment.Center){
                        Canvas(Modifier.fillMaxWidth().height(2.dp)){
                            drawLine(fg.copy(.4f),Offset(0f,size.height/2),Offset(size.width,size.height/2),strokeWidth=3f,pathEffect=PathEffect.dashPathEffect(floatArrayOf(8f,8f)))
                        }
                        Box(Modifier.size(26.dp).clip(CircleShape).background(bg),contentAlignment=Alignment.Center){
                            Icon(icon,null,tint=fg,modifier=Modifier.size(18.dp))
                        }
                    }
                    Text(info.toCode.ifBlank {"---"},color=fg,fontFamily=dotFont,fontSize=28.sp,fontWeight=FontWeight.Bold,maxLines=1)
                }
                if(info.departTime.isNotBlank() || info.arriveTime.isNotBlank()){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text(info.departTime,color=subFg,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(info.arriveTime,color=subFg,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }else{
            Text(item.title,color=fg,fontSize=20.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(info.journeyDate.isNotBlank())Text(info.journeyDate,color=subFg,fontSize=13.sp,fontWeight=FontWeight.Medium)
        }
        if(paxLabel.isNotBlank())Text(paxLabel,color=fg,fontSize=15.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
        HorizontalDivider(color=fg.copy(.14f))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            PassMetric(if(info.category=="Trains")"PNR" else "Ref",info.pnr.ifBlank {"-"},fg,subFg,Modifier.weight(1.35f))
            PassMetric(when(info.category){"Trains"->"Train";"Flights"->"Flight";else->"Event"},info.serviceNo.ifBlank {info.serviceName.take(10)}.ifBlank {"-"},fg,subFg,Modifier.weight(1f))
            PassMetric(when(info.category){"Flights"->"Gate";"Trains"->"Coach";else->"Hall"},coachVal,fg,subFg,Modifier.weight(0.9f))
            PassMetric(if(info.category=="Trains")"Seat/Berth" else "Seat",seatVal,fg,subFg,Modifier.weight(0.95f))
        }
    }
}

@Composable private fun PassMetric(label:String,value:String,fg:Color,subFg:Color,modifier:Modifier=Modifier){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(2.dp)){
        Text(label,color=subFg,fontSize=11.sp,maxLines=1)
        Text(value,color=fg,fontSize=14.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable private fun DetailRow(label:String,value:String,valueColor:Color=ink){
    if(value.isBlank())return
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(label,color=muted,fontSize=14.sp,modifier=Modifier.weight(1f))
        Text(value,color=valueColor,fontSize=14.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.End,modifier=Modifier.weight(1.2f))
    }
}

internal fun trainPnrStatusUrl(pnr:String):String{
    val digits=pnr.filter(Char::isDigit)
    return if(digits.length==10)"https://www.confirmtkt.com/pnr-status/$digits"
    else "https://www.indianrail.gov.in/enquiry/PNR/PnrEnquiry.html"
}

internal fun trainRunningStatusUrl(serviceNo:String,serviceName:String):String{
    val num=serviceNo.filter(Char::isDigit)
    return if(num.length==5)"https://www.confirmtkt.com/train-running-status/$num"
    else "https://www.google.com/search?q="+URLEncoder.encode(listOf(serviceNo,serviceName,"live running status").filter {it.isNotBlank()}.joinToString(" "),"UTF-8")
}

internal fun trainScheduleUrl(serviceNo:String,serviceName:String):String{
    val num=serviceNo.filter(Char::isDigit)
    return if(num.length==5)"https://www.confirmtkt.com/train-schedule/$num"
    else "https://www.google.com/search?q="+URLEncoder.encode(listOf(serviceNo,serviceName,"train schedule").filter {it.isNotBlank()}.joinToString(" "),"UTF-8")
}

internal fun flightStatusUrl(serviceNo:String,serviceName:String,fromCode:String,toCode:String):String{
    val q=listOf(serviceNo,serviceName,if(fromCode.isNotBlank() && toCode.isNotBlank())"$fromCode to $toCode" else "","flight status")
        .filter {it.isNotBlank()}.joinToString(" ")
    return "https://www.google.com/search?q="+URLEncoder.encode(q,"UTF-8")
}

@Composable fun TicketDetailsDialog(
    item:Saved,
    info:TicketInfo,
    onClose:()->Unit,
    onEdit:()->Unit,
    onViewOriginal:()->Unit
){
    val c=LocalContext.current
    val bg=if(lightMode.current)Color(0xfffff8f4) else Color.Black
    val sectionBg=if(lightMode.current)Color(0xfffaf2ed) else Color(0xff161412)
    val sectionShape=RoundedCornerShape(22.dp)
    fun openWeb(url:String,copyText:String=""){
        if(copyText.isNotBlank()){
            c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("PNR",copyText))
            Toast.makeText(c,"Copied $copyText",Toast.LENGTH_SHORT).show()
        }
        runCatching {c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
            .onFailure {Toast.makeText(c,"No browser found to check status",Toast.LENGTH_SHORT).show()}
    }
    Dialog(onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Column(Modifier.fillMaxSize().background(bg).safeDrawingPadding()){
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClose){Icon(Icons.AutoMirrored.Outlined.ArrowBack,"Back",tint=ink)}
                Text("Ticket details",color=ink,fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                IconButton(onEdit){Icon(Icons.Outlined.Edit,"Edit",tint=muted)}
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                TicketPassCard(item,info,{},onEdit)
                if(info.category=="Trains"){
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            FilledTonalButton({openWeb(trainScheduleUrl(info.serviceNo,info.serviceName))},Modifier.weight(1f),shape=RoundedCornerShape(50),colors=ButtonDefaults.filledTonalButtonColors(containerColor=sectionBg,contentColor=ink)){
                                Icon(Icons.Outlined.Schedule,null,modifier=Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Train schedule",fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            FilledTonalButton({openWeb(trainRunningStatusUrl(info.serviceNo,info.serviceName))},Modifier.weight(1f),shape=RoundedCornerShape(50),colors=ButtonDefaults.filledTonalButtonColors(containerColor=sectionBg,contentColor=ink)){
                                Icon(Icons.Outlined.Train,null,modifier=Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Running status",fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        }
                        if(info.pnr.isNotBlank())FilledTonalButton({openWeb(trainPnrStatusUrl(info.pnr),info.pnr)},Modifier.fillMaxWidth(),shape=RoundedCornerShape(50),colors=ButtonDefaults.filledTonalButtonColors(containerColor=sectionBg,contentColor=ink)){
                            Icon(Icons.Outlined.Verified,null,modifier=Modifier.size(16.dp),tint=green)
                            Spacer(Modifier.width(8.dp))
                            Text("Check PNR status",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                        }
                    }
                }else if(info.category=="Flights"){
                    FilledTonalButton({openWeb(flightStatusUrl(info.serviceNo,info.serviceName,info.fromCode,info.toCode),info.pnr)},Modifier.fillMaxWidth(),shape=RoundedCornerShape(50),colors=ButtonDefaults.filledTonalButtonColors(containerColor=sectionBg,contentColor=ink)){
                        Icon(Icons.Outlined.FlightTakeoff,null,modifier=Modifier.size(18.dp),tint=green)
                        Spacer(Modifier.width(8.dp))
                        Text("Check live flight status",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                    }
                }else if(info.category=="Bus"){
                    val busQuery=listOf(info.serviceNo,info.serviceName,info.fromName,info.toName,"bus tracking").filter {it.isNotBlank()}.joinToString(" ")
                    FilledTonalButton({openWeb("https://www.google.com/search?q="+URLEncoder.encode(busQuery,"UTF-8"))},Modifier.fillMaxWidth(),shape=RoundedCornerShape(50),colors=ButtonDefaults.filledTonalButtonColors(containerColor=sectionBg,contentColor=ink)){
                        Icon(Icons.Outlined.DirectionsBus,null,modifier=Modifier.size(18.dp),tint=green)
                        Spacer(Modifier.width(8.dp))
                        Text("Track bus status",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    if(info.pnr.isNotBlank())OutlinedButton({
                        c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("PNR",info.pnr))
                        Toast.makeText(c,"Copied ${info.pnr}",Toast.LENGTH_SHORT).show()
                    },Modifier.weight(1f),shape=RoundedCornerShape(50),border=BorderStroke(1.dp,muted.copy(.28f))){
                        Icon(Icons.Outlined.ContentCopy,null,modifier=Modifier.size(16.dp),tint=ink)
                        Spacer(Modifier.width(6.dp))
                        Text(if(info.category=="Trains")"Copy PNR" else "Copy ref",color=ink,fontSize=13.sp,maxLines=1)
                    }
                    if(item.file.isNotBlank() || item.link.isNotBlank())Button(onViewOriginal,Modifier.weight(1f),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=Color(0xff2563eb),contentColor=Color.White)){
                        Icon(Icons.Outlined.Description,null,modifier=Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if(item.file.isNotBlank())"Original ticket" else "Open link",fontSize=13.sp,maxLines=1)
                    }
                }
                if(info.passengers.isNotEmpty()){
                    val pager=rememberPagerState(pageCount={info.passengers.size})
                    Column(Modifier.fillMaxWidth().clip(sectionShape).background(sectionBg).border(1.dp,muted.copy(.14f),sectionShape).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        HorizontalPager(state=pager){idx->
                            val p=info.passengers[idx]
                            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                                Text(p.name.ifBlank {"Passenger ${idx+1}"},color=ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                                DetailRow("Age",p.age.ifBlank {"-"})
                                DetailRow("Gender",p.gender.ifBlank {"-"})
                                DetailRow("Status",p.status.ifBlank {"-"},if(p.status.startsWith("CNF",true))green else ink)
                                DetailRow("Coach",p.coach.ifBlank {"-"})
                                DetailRow("Seat/Berth",p.seat.ifBlank {"-"})
                                DetailRow("Quota",p.quota.ifBlank {info.quota}.ifBlank {"-"})
                            }
                        }
                        if(info.passengers.size>1){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                                repeat(info.passengers.size){i->
                                    Box(Modifier.padding(horizontal=3.dp).size(if(pager.currentPage==i)7.dp else 5.dp).clip(CircleShape).background(if(pager.currentPage==i)ink else muted.copy(.4f)))
                                }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().clip(sectionShape).background(sectionBg).border(1.dp,muted.copy(.14f),sectionShape).padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Text("Boarding information",color=ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                    DetailRow(if(info.category=="Flights")"Flight number" else "Train number",info.serviceNo)
                    DetailRow(if(info.category=="Flights")"Airline" else "Train name",info.serviceName)
                    DetailRow("Scheduled departure",info.departTime)
                    DetailRow("Scheduled arrival",info.arriveTime)
                    DetailRow("Date of journey",info.journeyDate)
                    DetailRow("From",info.fromName.ifBlank {info.fromCode})
                    DetailRow("To",info.toName.ifBlank {info.toCode})
                    DetailRow("Class",info.travelClass)
                    DetailRow("Quota",info.quota)
                    DetailRow(if(info.category=="Flights")"Gate" else "Platform no",info.platform)
                }
                if(info.fare.isNotBlank() || info.convenienceFee.isNotBlank()){
                    Column(Modifier.fillMaxWidth().clip(sectionShape).background(sectionBg).border(1.dp,muted.copy(.14f),sectionShape).padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Text("Fare details",color=ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                        DetailRow("Ticket fare",info.fare.ifBlank {"-"})
                        DetailRow("Convenience fee",info.convenienceFee.ifBlank {"-"})
                    }
                }
                if(item.summary.isNotBlank() && !info.hasStructuredData){
                    Column(Modifier.fillMaxWidth().clip(sectionShape).background(sectionBg).border(1.dp,muted.copy(.14f),sectionShape).padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("Ticket summary",color=ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                        Text(item.summary,color=muted,fontSize=14.sp,lineHeight=20.sp)
                    }
                }
                if(info.notes.isNotEmpty()){
                    Column(Modifier.fillMaxWidth().clip(sectionShape).background(sectionBg).border(1.dp,muted.copy(.14f),sectionShape).padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("Important information",color=ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                        info.notes.forEach {n->
                            Text("· $n",color=muted,fontSize=13.sp,lineHeight=18.sp)
                        }
                    }
                }
            }
        }
    }
}
