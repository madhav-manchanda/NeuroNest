package com.madhav.universalsearch

import org.junit.Assert.*
import org.junit.Test

class QueryTest {
    @Test fun sampleCollegeRegistrationNumber() {
        val queries=listOf(
            "alex college registration number",
            "alexs college registration number",
            "alex's college registration number",
            "alex’s college registration number"
        )
        for(q in queries){
            val dq=DocumentQuery(q)
            assertNotNull("Expected rollPerson for: $q",dq.roll)

            // 1. Tab-separated multi-page table
            val tableMatcher=DocumentMatcher(dq,"Student_List.pdf")
            assertNull(tableMatcher.read("Name\tRegistration No.\tBranch"))
            val tableHit=tableMatcher.read("Alex Rivera\t2026100123\tCSE")
            assertEquals("2026100123",tableHit?.answer)

            // 2. Space-aligned PDF text table (with comma inside a cell)
            val spaceMatcher=DocumentMatcher(dq,"CSE_Roster.pdf")
            assertNull(spaceMatcher.read("Name    Registration No.    City"))
            val spaceHit=spaceMatcher.read("Alex Rivera    2026100123    Austin, Texas")
            assertEquals("2026100123",spaceHit?.answer)

            // 3. Key-value labeled document with university name (without literal word "college")
            val kvMatcher=DocumentMatcher(dq,"Bonafide.pdf")
            assertNull(kvMatcher.read("Example University Campus"))
            assertNull(kvMatcher.read("Student Name: Alex Rivera"))
            val kvHit=kvMatcher.read("Registration Number: 2026100123")
            assertEquals("2026100123",kvHit?.answer)
        }
    }

    @Test fun generalDocumentQueries() {
        // Single-fact queries with "my" or fact keywords trigger DocumentQuery
        val emailQ=DocumentQuery("my email")
        assertTrue(emailQ.question)
        val m1=DocumentMatcher(emailQ,"Alex_resume.pdf")
        assertEquals("alex.rivera@example.com",m1.read("Email: alex.rivera@example.com")?.answer)

        val cgpaQ=DocumentQuery("cgpa")
        assertTrue(cgpaQ.question)
        val m2=DocumentMatcher(cgpaQ,"Alex_resume.pdf")
        assertEquals("8.2/10",m2.read("CGPA: 8.2/10")?.answer)

        val wifiQ=DocumentQuery("what is the wifi password")
        assertTrue(wifiQ.question)
        val m3=DocumentMatcher(wifiQ,"notes.txt")
        assertEquals("home-net-2026",m3.read("Wi-Fi Password: home-net-2026")?.answer)

        val aadharQ=DocumentQuery("aadhaar number")
        assertTrue(aadharQ.question)
        assertTrue("aadhar" in aadharQ.tokens)

        val dobQ=DocumentQuery("dob of alex")
        assertTrue(dobQ.question)
        val m4=DocumentMatcher(dobQ,"form.txt")
        assertNull(m4.read("Name: Alex"))
        assertEquals("15/08/2004",m4.read("Date of Birth: 15/08/2004")?.answer)

        val projQ=DocumentQuery("project")
        assertTrue(termsMatchAll(terms("Projects: SampleApp"),projQ.tokens))

        // Nonexistent field returns null instead of garbage
        val missQ=DocumentQuery("alex passport number")
        val m5=DocumentMatcher(missQ,"Alex_resume.pdf")
        assertNull(m5.read("Student Name: Alex Rivera"))
        assertNull(m5.read("CGPA: 8.2/10"))
    }

    @Test fun ftsAndFilenameGuards() {
        // SQLite FTS4 prefix must NEVER place * inside double quotes
        assertEquals("alex*",ftsPrefixOrExact("alex"))
        assertEquals("alex*",ftsPrefixOrExact("alexs"))
        assertEquals("\"not\"",ftsPrefixOrExact("not"))
        assertEquals("\"or\"",ftsPrefixOrExact("or"))
        assertEquals("\"id\"",ftsPrefixOrExact("id"))

        // Filename ID detection finds registration numbers and ignores camera timestamps
        assertEquals("2026100123",filenameIdCandidate("alex 2026100123.pdf"))
        assertEquals("2026100123",filenameIdCandidate("ID 2026100123.pdf"))
        assertNull(filenameIdCandidate("IMG_20261219_150718_410.jpg"))
        assertNull(filenameIdCandidate("PXL_20261219_150718.jpg"))
        assertNull(filenameIdCandidate("Screenshot_20261219-150718.png"))
        assertNull(filenameIdCandidate("report_20261219.pdf"))
    }

    @Test fun linkExtractionStripsScriptsAndParsesYoutube() {
        // Truncated inline script must never leak into visible text
        val truncatedHtml="""
            <html><head><title>YouTube</title>
            <meta name="description" content="Share your videos with friends, family, and the world">
            </head><body>
            <p>A real readable sentence about the product page.</p>
            <script>var ytcfg={d:function(){return window.yt&&yt.config_||ytcfg.data_||(ytcfg.data_={})},get:function(k,o
        """.trimIndent()
        val cleaned=extractCleanHtmlText(truncatedHtml)
        assertTrue(cleaned.contains("A real readable sentence about the product page."))
        assertFalse(cleaned.contains("ytcfg"))
        assertFalse(cleaned.contains("function("))
        assertTrue(isGenericSiteDesc("Share your videos with friends, family, and the world"))
        assertTrue(isGenericSiteTitle("YouTube","youtube.com"))
        assertEquals("dQw4w9WgXcQ",extractYoutubeId("https://youtu.be/dQw4w9WgXcQ?si=jGBgpBnlQq1pUzVc"))
        assertEquals("dQw4w9WgXcQ",extractYoutubeId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ",extractYoutubeId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("My Real Video Title",extractMetaContent("""<meta property="og:title" content="My Real Video Title">""","og:title"))
        assertEquals("My Real Video Desc",extractJsonStringField("""{"shortDescription":"My Real Video Desc"}""","shortDescription"))
        assertTrue(looksLikeCode("var ytcfg={d:function(){return window.yt}}"))
        assertFalse(looksLikeCode("Learn how Kotlin coroutines work in Android apps."))
    }

    @Test fun universalProductAndRedirectParsing() {
        val amzHtml="""
            <html><head>
            <title>Woscher AquaWash Car Washer High Pressure Gun : Amazon.in</title>
            <meta name="description" content="WOSCHER AquaWash 1800W Car Washer High Pressure Gun | 150 Bar Pressure Washer"/>
            </head><body>
            <span class="a-price-whole">4,799</span>
            <script>var huge = "amazon.in";
        """.trimIndent()
        assertEquals("Woscher AquaWash Car Washer High Pressure Gun",cleanSiteTitle("Woscher AquaWash Car Washer High Pressure Gun : Amazon.in","www.amazon.in"))
        assertEquals("₹4,799",extractPrice(amzHtml))
        assertEquals("WOSCHER AquaWash 1800W Car Washer High Pressure Gun | 150 Bar Pressure Washer",extractMetaContent(amzHtml,"description"))
        assertFalse(extractCleanHtmlText(amzHtml).contains("huge"))
        assertEquals("https://www.amazon.in/dp/B0C1C1VZMJ",extractMetaRefresh("""<meta http-equiv="refresh" content="0;url=https://www.amazon.in/dp/B0C1C1VZMJ">"""))

        // smartInputStream must handle both plain text (already decompressed by HttpURLConnection) and real gzip bytes
        val plain="<!doctype html><title>Hello</title>".toByteArray(Charsets.UTF_8)
        assertEquals("<!doctype html><title>Hello</title>",smartInputStream(plain.inputStream()).bufferedReader().use {it.readText()})
        val bos=java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(bos).use {it.write(plain)}
        assertEquals("<!doctype html><title>Hello</title>",smartInputStream(bos.toByteArray().inputStream()).bufferedReader().use {it.readText()})

        // canonicalCleanUrl strips tracking params from Amazon share redirects
        assertEquals(
            "https://www.amazon.in/dp/B0C1C1VZMJ",
            canonicalCleanUrl("https://www.amazon.in/dp/B0C1C1VZMJ?ref=cm_sw_r_cso_cp_apan_dp_1FFZWNNMJVEMZ7P847DH&social_share=cm_sw_r_cso_cp_apan_dp_1FFZWNNMJVEMZ7P847DH")
        )
        assertEquals(
            "https://example.com/article",
            canonicalCleanUrl("https://example.com/article?utm_source=x&fbclid=123#top")
        )

        // Screen-reader / Amazon boilerplate cleanup
        assertTrue(isGenericSiteTitle("Product summary presents key product information","www.amazon.in"))
        assertEquals(
            "WOSCHER AquaWash 1800W Car Washer High Pressure Gun | 150 Bar",
            cleanSiteDesc("· WOSCHER AquaWash 1800W Car Washer High Pressure Gun | 150 Bar : Amazon.in: Garden & Outdoors","www.amazon.in")
        )

        // Link image extraction (OpenGraph, JSON-LD, Amazon #landingImage, relative paths, SVG rejection)
        assertEquals(
            "https://cdn.example.com/photo.jpg",
            extractImageUrl("""<meta property="og:image" content="/photo.jpg">""","https://cdn.example.com/post")
        )
        assertEquals(
            "https://m.media-amazon.com/images/I/71abc.jpg",
            extractImageUrl("""<img id="landingImage" data-old-hires="https://m.media-amazon.com/images/I/71abc.jpg" src="https://small.jpg">""","https://www.amazon.in/dp/B0C1C1VZMJ")
        )
        assertEquals(
            "https://m.media-amazon.com/images/I/81xyz.jpg",
            extractImageUrl("""<script>var d={"hiRes":"https:\/\/m.media-amazon.com\/images\/I\/81xyz.jpg"};</script>""","https://www.amazon.in/dp/B0C1C1VZMJ")
        )
        assertEquals(
            "https://example.com/hero.webp",
            extractImageUrl("""<script type="application/ld+json">{"@type":"Product","image":["https://example.com/hero.webp"]}</script>""","https://example.com/p")
        )
        assertEquals(
            "https://m.media-amazon.com/images/I/71XQIeSDo+L._AC_UF1000,1000_QL80_.jpg",
            extractImageUrl(
                """<script type="a-state" data-a-state="{&quot;key&quot;:&quot;mobile-landing-image-data&quot;}">{"landingImageUrl":"https://m.media-amazon.com/images/I/71XQIeSDo+L._AC_UF350,350_QL50_.jpg"}</script>""",
                "https://www.amazon.in/dp/B0C1C1VZMJ"
            )
        )
        assertEquals("",resolveImageUrl("https://example.com/icon.svg","https://example.com/"))
    }

    @Test fun ticketParserExtractsTrainCardAndFiltersNoise() {
        val raw="""
            Electronic Reservation Slip (ERS)
            PNR: 1234567890   Train No./Name: 12002 / SHATABDI EXPRESS   Class: CC   Quota: GN
            From: New Delhi (NDLS)   To: Bhopal Junction (BPL)
            Departure: 26-Dec-2026 06:00   Arrival: 26-Dec-2026 14:12
            Platform no: 1
            1. ALEX RIVERA   22   M   CNF/C11/46/NC
            Ticket Fare: ₹ 6,860.00
            Please Check correct departure, arrival from Railway Station Enquiry or Dial 139 or SMS RAIL to 139
        """.trimIndent()
        val info=parseTicketInfo(raw,"eticket_1798143073270.pdf")
        assertEquals("Trains",info.category)
        assertEquals("1234567890",info.pnr)
        assertEquals("12002",info.serviceNo)
        assertEquals("SHATABDI EXPRESS",info.serviceName)
        assertEquals("NDLS",info.fromCode)
        assertEquals("BPL",info.toCode)
        assertEquals("₹6,860",info.fare)
        assertEquals("1",info.platform)
        assertEquals("General",info.quota)
        assertEquals(1,info.passengers.size)
        assertEquals("C11",info.passengers[0].coach)
        assertEquals("46/NC",info.passengers[0].seat)
        assertEquals("CNF",info.passengers[0].status)
        assertFalse(info.compactSummary().contains("Dial 139"))
        assertTrue(info.suggestedTitle("fallback").contains("NDLS → BPL"))

        // Live status URL builders
        assertEquals("https://www.confirmtkt.com/pnr-status/1234567890",trainPnrStatusUrl("1234567890"))
        assertEquals("https://www.confirmtkt.com/train-running-status/12002",trainRunningStatusUrl("12002","SHATABDI EXPRESS"))
        assertEquals("https://www.confirmtkt.com/train-schedule/12002",trainScheduleUrl("12002","SHATABDI EXPRESS"))
        assertEquals("https://www.google.com/search?q=6E204+IndiGo+DEL+to+BOM+flight+status",flightStatusUrl("6E204","IndiGo","DEL","BOM"))
    }

    @Test fun contactsIntentAndScoring() {
        val q1=DocumentQuery("alex phone number")
        assertTrue(isPhoneQuery(q1))
        assertTrue(contactMatchScore("Alex Rivera",q1)>0)
        assertTrue(contactMatchScore("Alex",q1)>contactMatchScore("Alex Rivera",q1))
        assertEquals(0,contactMatchScore("Rahul Sharma",q1))

        val q2=DocumentQuery("alexs mobile")
        assertTrue(isPhoneQuery(q2))
        assertTrue(contactMatchScore("Alex Rivera",q2)>0)

        val q3=DocumentQuery("alex email")
        assertTrue(isEmailQuery(q3))
        assertFalse(isPhoneQuery(q3))
        assertTrue(contactMatchScore("Alex Rivera",q3)>0)

        val q4=DocumentQuery("alex college registration number")
        assertFalse(isPhoneQuery(q4))
        assertNotNull(q4.roll)
    }

    @Test fun reminderTemplatesAndRepeatMath() {
        val now=1_700_000_000_000L
        assertNull(nextOccurrence(now,"none",now))
        val nextDay=nextOccurrence(now,"daily",now)!!
        assertTrue(nextDay>now && nextDay-now>=23L*3600_000L && nextDay-now<=25L*3600_000L)
        val nextWeek=nextOccurrence(now,"weekly",now)!!
        assertTrue(nextWeek-now>=6L*24*3600_000L && nextWeek-now<=8L*24*3600_000L)
        val nextYear=nextOccurrence(now,"yearly",now)!!
        assertTrue(nextYear-now>=364L*24*3600_000L && nextYear-now<=367L*24*3600_000L)
        assertEquals("Daily",repeatLabel("daily"))
        assertEquals("Yearly",repeatLabel("yearly"))
        assertEquals("Once",repeatLabel("none"))
        assertEquals("medicine",templateSpec("medicine").id)
        assertEquals("daily",templateSpec("medicine").defaultRepeat)
        assertEquals("yearly",templateSpec("birthday").defaultRepeat)
        assertEquals("yearly",templateSpec("occasion").defaultRepeat)

        // Auto-message URI builders for WhatsApp, SMS & Email (must use %20, never literal '+')
        assertEquals(
            "https://api.whatsapp.com/send?phone=919876543210&text=Happy%20Birthday%21",
            buildReminderActionUri("whatsapp","+91 98765-43210","Happy Birthday!")
        )
        assertEquals(
            "smsto:+919876543210?body=Happy%20Birthday%21",
            buildReminderActionUri("sms","+91 98765-43210","Happy Birthday!")
        )
        assertEquals(
            "mailto:sis@example.com?subject=Birthday%20Wishes&body=Happy%20Birthday%21",
            buildReminderActionUri("email","sis@example.com","Happy Birthday!","Birthday Wishes")
        )
        assertNull(buildReminderActionUri("whatsapp","123","hi"))
        assertNull(buildReminderActionUri("email","not-an-email","hi"))
    }

    @Test fun appUpdaterVersionParsing() {
        assertTrue(isNewerVersion("1.8","1.7"))
        assertTrue(isNewerVersion("v2.0.0","1.9.9"))
        assertTrue(isNewerVersion("1.7.1","1.7"))
        assertFalse(isNewerVersion("1.7","1.7"))
        assertFalse(isNewerVersion("1.6","1.7"))
        val json="""{"tag_name":"v1.8","html_url":"https://github.com/madhav-manchanda/NeuroNest/releases/tag/v1.8","body":"New release","assets":[{"name":"NeuroNest-1.8.apk","browser_download_url":"https://github.com/madhav-manchanda/NeuroNest/releases/download/v1.8/NeuroNest-1.8.apk"}]}"""
        val info=parseGitHubReleaseJson(json,"1.7")
        assertNotNull(info)
        assertTrue(info!!.hasUpdate)
        assertEquals("1.8",info.version)
        assertTrue(info.apkUrl.endsWith("NeuroNest-1.8.apk"))
    }

    @Test fun profileInitialsCalculation() {
        assertEquals("NN",profileInitials(""))
        assertEquals("NN",profileInitials("   "))
        assertEquals("AL",profileInitials("Alex"))
        assertEquals("AR",profileInitials("Alex Rivera"))
        assertEquals("AD",profileInitials("  alex   marie   doe  "))
        assertEquals("A",profileInitials("A"))
    }

    @Test fun updateCheckFiveDaySchedule() {
        val fiveDays=5L*24L*3600_000L
        assertEquals(fiveDays,UPDATE_INTERVAL_MS)
        assertEquals(fiveDays,UPDATE_CHECK_THROTTLE_MS)
        val t0=1_700_000_000_000L
        assertTrue(shouldCheckForUpdate(0L,t0))
        assertFalse(shouldCheckForUpdate(t0,t0+fiveDays-1000L))
        assertTrue(shouldCheckForUpdate(t0,t0+fiveDays))
        assertTrue(shouldCheckForUpdate(t0,t0+fiveDays+3600_000L))
        assertTrue(shouldCheckForUpdate(t0+1000L,t0))
    }

    @Test fun refreshRateSelectionAndBatterySaver() {
        val opts120=buildRefreshOptions(listOf(60f,120f,90f,48f))
        assertEquals("auto",opts120.first().id)
        assertEquals("Native (120 Hz)",opts120.first().label)
        assertTrue(opts120.any {it.id=="60"})
        assertTrue(opts120.any {it.id=="30"})

        assertEquals(120f,resolveTargetRefreshHz("auto",120f,batterySaver=false))
        assertEquals(60f,resolveTargetRefreshHz("60",120f,batterySaver=false))
        assertEquals(30f,resolveTargetRefreshHz("auto",120f,batterySaver=true))
        assertEquals(30f,resolveTargetRefreshHz("60",120f,batterySaver=true))
        assertEquals(120f,resolveTargetRefreshHz("auto",120f,batterySaver=true,autoDropInBatterySaver=false))
        assertEquals(60f,resolveTargetRefreshHz("90",60f,batterySaver=false))

        val modes=listOf(
            DisplayModeSpec(1,1080,2340,60f),
            DisplayModeSpec(2,1080,2340,120f),
            DisplayModeSpec(3,720,1560,120f)
        )
        assertEquals(2,pickDisplayModeId(modes,1080,2340,120f))
        assertEquals(1,pickDisplayModeId(modes,1080,2340,60f))
        assertEquals(1,pickDisplayModeId(modes,1080,2340,30f))
    }
}
