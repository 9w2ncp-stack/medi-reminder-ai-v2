package com.medireminder.app

import android.app.Activity
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.GeomagneticField
import android.view.Surface
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import android.view.View
import android.content.Intent
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*
import android.net.Uri
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread
import android.os.Handler
import android.os.Looper
import java.time.ZoneId
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

class IbadahActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var zone: Spinner
    private lateinit var status: TextView
    private lateinit var times: LinearLayout
    private var zones = listOf("PRK01" to "Perak: Tapah / Slim River / Bidor", "PRK02" to "Perak: Ipoh / Kampar / Batu Gajah / Kuala Kangsar", "PRK05" to "Perak: Manjung / Pangkor", "PRK06" to "Perak: Selama / Taiping / Bagan Serai / Parit Buntar", "PNG01" to "Pulau Pinang", "SGR01" to "Selangor: Gombak / Petaling", "WLY01" to "Kuala Lumpur / Putrajaya")
    private var latestPrayerData: JSONObject? = null
    private lateinit var zoneAdapter: ArrayAdapter<String>
    private val prefs by lazy { getSharedPreferences("mymedivia_ibadah", MODE_PRIVATE) }
    private val PICK_AZAN_NORMAL = 8211
    private val PICK_AZAN_FAJR = 8212
    private val liveInfoHandler = Handler(Looper.getMainLooper())
    private var liveInfoText: TextView? = null
    private val liveInfoRefresh = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                refreshLiveWeather()
                liveInfoHandler.postDelayed(this, 15 * 60 * 1000L)
            }
        }
    }

    private var previewPlayer: android.media.MediaPlayer? = null
    private val ibadahPrefs by lazy { getSharedPreferences("medi_reminder", MODE_PRIVATE) }
    private val doaHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var doaRotation: Runnable? = null
    private var doaCards: LinearLayout? = null
    private var doaIndex = -1
    private val ibadahTheme get() = ibadahPrefs.getString("app_theme", "malaysia_elegant") ?: "malaysia_elegant"
    private val ibadahLanguage get() = ibadahPrefs.getString("app_language", "ms") ?: "ms"
    private val ibadahDark: Int get() = when (ibadahTheme) {
        "ocean" -> Color.rgb(13,53,82)
        "emerald" -> Color.rgb(5,65,51)
        "lavender" -> Color.rgb(54,39,86)
        "midnight" -> Color.rgb(20,31,53)
        "rose" -> Color.rgb(83,35,52)
        "amber" -> Color.rgb(79,52,17)
        "teal" -> Color.rgb(8,62,65)
        "graphite" -> Color.rgb(38,45,55)
        "sand" -> Color.rgb(74,57,36)
        else -> Color.rgb(6,70,53)
    }
    private val ibadahSoft: Int get() = when (ibadahTheme) {
        "ocean" -> Color.rgb(231,243,250)
        "emerald" -> Color.rgb(229,245,239)
        "lavender" -> Color.rgb(239,233,249)
        "midnight" -> Color.rgb(229,236,247)
        "rose" -> Color.rgb(250,235,240)
        "amber" -> Color.rgb(250,243,226)
        "teal" -> Color.rgb(228,245,244)
        "graphite" -> Color.rgb(237,240,244)
        "sand" -> Color.rgb(247,241,231)
        else -> Color.rgb(234,244,238)
    }
    private fun itxt(ms: String, en: String) = if (ibadahLanguage == "en") en else ms
    private data class DuaItem(val ms: String, val en: String, val ar: String, val rumi: String, val meaningMs: String, val meaningEn: String)
    private val dailyDuas = listOf(
        DuaItem("Doa memohon kebaikan dunia dan akhirat","Prayer for good in this life and the next","رَبَّنَا آتِنَا فِي الدُّنْيَا حَسَنَةً وَفِي الْآخِرَةِ حَسَنَةً وَقِنَا عَذَابَ النَّارِ","Rabbana atina fid-dunya hasanatan wa fil-akhirati hasanatan waqina 'adhaban-nar.","Wahai Tuhan kami, kurniakan kebaikan di dunia dan akhirat serta lindungi kami daripada azab neraka.","Our Lord, grant us good in this world and the Hereafter, and protect us from the punishment of the Fire."),
        DuaItem("Doa memohon ilmu","Prayer for knowledge","رَبِّ زِدْنِي عِلْمًا","Rabbi zidni 'ilma.","Wahai Tuhanku, tambahkanlah ilmuku.","My Lord, increase me in knowledge."),
        DuaItem("Doa memohon keampunan","Prayer for forgiveness","رَبَّنَا ظَلَمْنَا أَنْفُسَنَا وَإِنْ لَمْ تَغْفِرْ لَنَا وَتَرْحَمْنَا لَنَكُونَنَّ مِنَ الْخَاسِرِينَ","Rabbana zalamna anfusana wa illam taghfir lana wa tarhamna lanakunanna minal-khasirin.","Wahai Tuhan kami, kami telah menzalimi diri sendiri. Ampunilah dan rahmatilah kami.","Our Lord, we have wronged ourselves. Forgive us and have mercy upon us."),
        DuaItem("Doa keteguhan hati","Prayer for steadfast hearts","رَبَّنَا لَا تُزِغْ قُلُوبَنَا بَعْدَ إِذْ هَدَيْتَنَا وَهَبْ لَنَا مِنْ لَدُنْكَ رَحْمَةً","Rabbana la tuzigh qulubana ba'da idh hadaytana wa hab lana min ladunka rahmah.","Wahai Tuhan kami, jangan palingkan hati kami setelah diberi petunjuk dan kurniakan rahmat-Mu.","Our Lord, do not let our hearts deviate after You have guided us, and grant us mercy."),
        DuaItem("Doa ibu bapa","Prayer for parents","رَبِّ ارْحَمْهُمَا كَمَا رَبَّيَانِي صَغِيرًا","Rabbir hamhuma kama rabbayani saghira.","Wahai Tuhanku, rahmatilah kedua-duanya sebagaimana mereka mendidikku ketika kecil.","My Lord, have mercy upon them as they raised me when I was small."),
        DuaItem("Doa sebelum tidur","Prayer before sleeping","بِاسْمِكَ اللَّهُمَّ أَمُوتُ وَأَحْيَا","Bismika Allahumma amutu wa ahya.","Dengan nama-Mu ya Allah, aku hidup dan aku mati.","In Your name, O Allah, I die and I live."),
        DuaItem("Doa bangun tidur","Prayer upon waking","الْحَمْدُ لِلَّهِ الَّذِي أَحْيَانَا بَعْدَ مَا أَمَاتَنَا وَإِلَيْهِ النُّشُورُ","Alhamdu lillahil-ladhi ahyana ba'da ma amatana wa ilayhin-nushur.","Segala puji bagi Allah yang menghidupkan kami selepas mematikan kami.","Praise be to Allah who gave us life after causing us to die."),
        DuaItem("Doa keluar rumah","Prayer when leaving home","بِسْمِ اللَّهِ تَوَكَّلْتُ عَلَى اللَّهِ وَلَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهِ","Bismillahi tawakkaltu 'alallah, wa la hawla wa la quwwata illa billah.","Dengan nama Allah, aku bertawakal kepada Allah. Tiada daya dan kekuatan melainkan dengan-Nya.","In the name of Allah, I place my trust in Allah. There is no power except through Him."),
        DuaItem("Doa memohon perlindungan","Prayer for protection","أَعُوذُ بِكَلِمَاتِ اللَّهِ التَّامَّاتِ مِنْ شَرِّ مَا خَلَقَ","A'udhu bi kalimatillahit-tammati min sharri ma khalaq.","Aku berlindung dengan kalimah Allah yang sempurna daripada kejahatan makhluk-Nya.","I seek refuge in the perfect words of Allah from the evil of what He created."),
        DuaItem("Doa memohon kemudahan","Prayer for ease","رَبِّ اشْرَحْ لِي صَدْرِي وَيَسِّرْ لِي أَمْرِي","Rabbish rahli sadri wa yassir li amri.","Wahai Tuhanku, lapangkan dadaku dan mudahkan urusanku.","My Lord, expand my chest and make my task easy."),
        DuaItem("Doa ketika kesusahan","Prayer in difficulty","حَسْبُنَا اللَّهُ وَنِعْمَ الْوَكِيلُ","Hasbunallahu wa ni'mal-wakil.","Cukuplah Allah bagi kami dan Dia sebaik-baik tempat berserah.","Allah is sufficient for us, and He is the best disposer of affairs."),
        DuaItem("Doa berbuka puasa","Prayer for breaking the fast","ذَهَبَ الظَّمَأُ وَابْتَلَّتِ الْعُرُوقُ وَثَبَتَ الْأَجْرُ إِنْ شَاءَ اللَّهُ","Zahabaz-zama'u wabtallatil-'uruqu wa thabatal-ajru insya-Allah.","Telah hilang dahaga, telah basah urat-urat dan telah ditetapkan pahala, insya-Allah.","Thirst has gone, the veins are moistened, and the reward is confirmed, if Allah wills.")
    )


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IbadahPrayerRefreshWorker.enqueue(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 741) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(ibadahSoft) }
        val head = TextView(this).apply { text = "☾  MYMEDIVIA IBADAH\n"+itxt("Panduan ibadah harian","Daily worship guide"); textSize = 22f; setTextColor(Color.WHITE); setPadding(22,24,22,24); setBackgroundColor(ibadahDark) }
        root.addView(head)
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16,14,16,28) }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1,0,1f))
        val backFooter = TextView(this).apply {
            text = itxt("KEMBALI", "BACK")
            gravity = Gravity.CENTER
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(14, 14, 14, 14)
            setBackgroundColor(when (ibadahTheme) {
                "ocean" -> Color.rgb(25, 118, 168)
                "emerald" -> Color.rgb(0, 128, 96)
                "lavender" -> Color.rgb(91, 65, 145)
                "midnight" -> Color.rgb(31, 55, 91)
                "rose" -> Color.rgb(190, 83, 112)
                "amber" -> Color.rgb(190, 125, 25)
                "teal" -> Color.rgb(0, 137, 137)
                "graphite" -> Color.rgb(91, 102, 116)
                "sand" -> Color.rgb(156, 122, 78)
                else -> Color.rgb(11, 107, 79)
            })
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }
        root.addView(backFooter, LinearLayout.LayoutParams(-1, -2).apply {
            leftMargin = 16; rightMargin = 16; topMargin = 6
        })
        root.setOnApplyWindowInsetsListener { view, insets ->
            val topInset = if (android.os.Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(android.view.WindowInsets.Type.statusBars()).top
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop
            }
            val bottomInset = if (android.os.Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            view.setPadding(0, topInset, 0, 0)
            backFooter.setPadding(14, 14, 14, 14 + bottomInset)
            insets
        }
        setContentView(root)
        label(itxt("ZON WAKTU SOLAT","PRAYER TIME ZONE"))
        zoneAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, zones.map { it.first + " — " + it.second })
        zone = Spinner(this).apply { adapter = zoneAdapter; setSelection(zones.indexOfFirst { it.first == prefs.getString("zone","PRK02") }.coerceAtLeast(0)) }
        body.addView(zone)
        status = TextView(this).apply { text = itxt("Pilih zon dan kemas kini data.", "Select a zone and refresh the data."); setTextColor(Color.DKGRAY); setPadding(0,10,0,10) }; body.addView(status)
        button(itxt("KESAN LOKASI & CADANG ZON SOLAT", "DETECT LOCATION & SUGGEST PRAYER ZONE")) { detectPrayerZone() }
        loadAllZones { requestAutomaticLocationDetection() }
        button(itxt("KEMAS KINI WAKTU SOLAT","REFRESH PRAYER TIMES")) { loadTimes() }
        button(itxt("EDIT / LARAS WAKTU SOLAT MANUAL","EDIT / ADJUST PRAYER TIMES MANUALLY")) { showManualPrayerEditor() }
        times = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(times)
        addLiveRamadanWeatherCard()
        label(itxt("KEMUDAHAN IBADAH","WORSHIP FACILITIES"))
        button(itxt("ARAH KIBLAT · KOMPAS", "QIBLA DIRECTION · COMPASS")) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 742) else showCompass()
        }
        button(itxt("MASJID & SURAU BERDEKATAN", "NEARBY MOSQUES & PRAYER ROOMS")) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/masjid+surau+near+me"))) }
        button(itxt("JADUAL RASMI JAKIM", "OFFICIAL JAKIM SCHEDULE")) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.e-solat.gov.my/"))) }
        label(itxt("PERINGATAN IBADAH · ON / OFF","WORSHIP REMINDERS · ON / OFF"))
        listOf(itxt("Waktu solat","Prayer times"),itxt("Imsak","Imsak"),itxt("Berbuka puasa","Breaking the fast"),itxt("Doa pagi · 07:00","Morning dua · 07:00"),itxt("Doa petang · 18:00","Evening dua · 18:00"),itxt("Doa sebelum tidur · 21:00","Bedtime dua · 21:00"),itxt("Peringatan Jumaat · 08:00","Friday reminder · 08:00")).forEachIndexed { i, name ->
            val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(4,8,4,8) }
            row.addView(TextView(this).apply { text=name; textSize=15f; setTextColor(Color.DKGRAY) }, LinearLayout.LayoutParams(0,-2,1f))
            row.addView(Switch(this).apply { isChecked=prefs.getBoolean("reminder_"+i,i<4); setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("reminder_"+i,checked).apply(); updatePrayerAlarms() } })
            body.addView(row)
        }
        label(itxt("AZAN AUTOMATIK","AUTOMATIC AZAN"))
        cardText(itxt("Pilih audio azan biasa dan audio azan Subuh secara berasingan. Fail disimpan dalam telefon untuk kegunaan luar talian.","Choose separate regular and Fajr azan audio. Files are stored on this phone for offline use."))
        button(itxt("Pilih audio azan biasa","Choose regular azan audio")) { chooseAzanAudio(PICK_AZAN_NORMAL) }
        button(itxt("Pilih audio azan Subuh","Choose Fajr azan audio")) { chooseAzanAudio(PICK_AZAN_FAJR) }
        button(itxt("Uji audio azan biasa","Test regular azan")) { previewAzan("azan_normal_path") }
        button(itxt("Uji audio azan Subuh","Test Fajr azan")) { previewAzan("azan_fajr_path") }
        button(itxt("Hentikan ujian audio azan","Stop azan test")) { stopPreviewAzan() }
        label(itxt("PUSAT ISLAM & KALENDAR HIJRAH","ISLAMIC CENTRE & HIJRI CALENDAR"))
        cardText(itxt("Himpunan panduan Ramadan, doa, amalan, kalendar Hijrah dan peristiwa penting Islam dalam satu ruangan.","A collection of Ramadan guidance, duas, worship practices, the Hijri calendar and important Islamic events."))
        button(itxt("☾  BUKA PUSAT ISLAM","☾  OPEN ISLAMIC CENTRE")) { showIslamicCenter() }
        label(itxt("DOA HARIAN","DAILY DUAS"))
        cardText(itxt("Himpunan doa dipilih secara rawak dan bertukar setiap 20 saat. Tekan butang untuk melihat doa seterusnya.","A collection of duas is shown randomly and changes every 20 seconds. Tap the button to see another dua."))
        doaCards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(doaCards)
        button(itxt("TUKAR DOA SEKARANG","SHOW ANOTHER DUA")) { showRandomDua() }
        showRandomDua()
        doaRotation = object : Runnable {
            override fun run() {
                if (!isFinishing && !isDestroyed) {
                    showRandomDua()
                    doaHandler.postDelayed(this, 20000L)
                }
            }
        }
        doaHandler.postDelayed(doaRotation!!, 20000L)
    }

    private fun addLiveRamadanWeatherCard() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f).toInt(), dp(15f).toInt(), dp(16f).toInt(), dp(15f).toInt())
            background = surfaceBackground(Color.WHITE, 18f, Color.rgb(205, 224, 213))
            elevation = dp(2f)
        }
        card.addView(TextView(this).apply {
            text = "🌤  " + itxt("CUACA SEMASA", "CURRENT WEATHER")
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ibadahDark)
        })
        liveInfoText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(45, 65, 55))
            setLineSpacing(dp(4f), 1f)
            setPadding(0, dp(9f).toInt(), 0, 0)
            text = itxt("Mendapatkan bacaan cuaca berdasarkan lokasi…",
                "Getting weather for your current location…")
        }
        card.addView(liveInfoText)
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7f).toInt() })
        button(itxt("KEMAS KINI CUACA", "REFRESH WEATHER")) { refreshLiveWeather() }
        renderLiveRamadanSummary()
    }

    private fun renderLiveRamadanSummary(weatherOverride: String? = null) {
        val malaysiaZone = ZoneId.of("Asia/Kuala_Lumpur")
        val today = java.time.LocalDate.now(malaysiaZone)
        val hijri = HijrahDate.from(today)
        val hijriMonths = listOf("Muharam", "Safar", "Rabiulawal", "Rabiulakhir", "Jamadilawal",
            "Jamadilakhir", "Rejab", "Syaaban", "Ramadan", "Syawal", "Zulkaedah", "Zulhijjah")
        val hijriDay = hijri.get(ChronoField.DAY_OF_MONTH)
        val hijriMonth = hijri.get(ChronoField.MONTH_OF_YEAR)
        val hijriYear = hijri.get(ChronoField.YEAR)
        val hijriLabel = hijriDay.toString() + " " + hijriMonths.getOrElse(hijriMonth - 1) { "" } + " " + hijriYear + "H"
        val isRamadanByCalculatedCalendar = hijriMonth == 9
        val cachedDate = prefs.getString("prayer_cache_date", "")
        val cachedZone = prefs.getString("prayer_cache_zone", "")
        val currentZone = prefs.getString("zone", "")
        val prayerJson = prefs.getString("prayer_cache_json", null)
        val prayer = if (cachedDate == today.toString() && cachedZone == currentZone && !prayerJson.isNullOrBlank())
            runCatching { JSONObject(prayerJson) }.getOrNull() else null
        fun prayerTime(key: String): String {
            val raw = prayer?.optString(key).orEmpty()
            if (raw.isBlank() || raw == "null") return "--:--"
            val epoch = raw.toLongOrNull()
            if (epoch != null) {
                val millis = if (epoch > 100000000000L) epoch else epoch * 1000L
                return SimpleDateFormat("HH:mm", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
                }.format(Date(millis))
            }
            return raw.takeIf { it.matches(Regex("\\d{1,2}:\\d{2}")) } ?: "--:--"
        }
        val weather = weatherOverride ?: prefs.getString("live_weather_summary", null)
            ?: itxt("Cuaca: menunggu lokasi GPS dan sambungan internet", "Weather: waiting for GPS location and internet")
        val savedAt = prefs.getLong("live_weather_saved_at", 0L)
        val ageMinutes = if (savedAt > 0L) ((System.currentTimeMillis() - savedAt).coerceAtLeast(0L) / 60000L) else Long.MAX_VALUE
        val age = if (savedAt > 0L) {
            itxt(" · dikemas kini " + ageMinutes + " min lalu", " · updated " + ageMinutes + " min ago")
        } else ""
        val cacheAgeWarning = if (weatherOverride == null && ageMinutes > 120L && prefs.getString("live_weather_summary", null) != null)
            itxt("Cuaca terakhir sudah melebihi 2 jam. Tekan kemas kini untuk bacaan baharu.", "Last weather reading is over 2 hours old. Refresh for a new reading.")
        else weather
        liveInfoText?.text = buildString {
            append(cacheAgeWarning).append(age)
            if (isRamadanByCalculatedCalendar) {
                append("\n\n☾ ").append(itxt("RAMADAN (ANGGARAN KALENDAR)", "RAMADAN (CALENDAR ESTIMATE)"))
                append("\n").append(hijriLabel).append(" · ").append(itxt("Hari ke-", "Day ")).append(hijriDay)
                append("\n").append(itxt("Imsak ", "Imsak ")).append(prayerTime("imsak")).append("     ")
                    .append(itxt("Berbuka ", "Iftar ")).append(prayerTime("maghrib"))
                append("\n").append(itxt(
                    "Tarikh Hijri ialah anggaran; ikut pengisytiharan rasmi Malaysia. Sahkan waktu dengan jadual JAKIM bagi zon pilihan.",
                    "Hijri date is an estimate; follow Malaysia's official announcement. Verify times against the selected JAKIM zone."))
            }
        }
    }

    private fun cachedWeatherFallback(prefix: String, latitude: Double? = null, longitude: Double? = null): String {
        val cached = prefs.getString("live_weather_summary", null)
        val savedAt = prefs.getLong("live_weather_saved_at", 0L)
        if (cached.isNullOrBlank() || savedAt <= 0L) {
            return itxt("Cuaca semasa belum tersedia. Semak GPS dan sambungan internet.", "Current weather is unavailable. Check GPS and internet.")
        }
        val ageMinutes = (System.currentTimeMillis() - savedAt).coerceAtLeast(0L) / 60000L
        if (ageMinutes > 120L) {
            return itxt("Data cuaca terakhir melebihi 2 jam dan tidak dipaparkan sebagai cuaca semasa.", "The last weather data is over 2 hours old and is not shown as current weather.")
        }
        if (latitude == null || longitude == null) {
            return itxt("Lokasi semasa belum dapat disahkan; data cuaca cache tidak dipaparkan.", "Current location cannot be verified; cached weather is hidden.")
        }
        val saved = prefs.getString("live_weather_location", "").orEmpty().split(",")
        val oldLat = saved.getOrNull(0)?.toDoubleOrNull()
        val oldLon = saved.getOrNull(1)?.toDoubleOrNull()
        if (oldLat == null || oldLon == null) {
            return itxt("Lokasi data cuaca lama tidak diketahui; data cache tidak dipaparkan.", "The saved weather location is unknown; cached data is hidden.")
        }
        val distance = FloatArray(1)
        android.location.Location.distanceBetween(latitude, longitude, oldLat, oldLon, distance)
        if (distance[0] > 10000f) {
            return itxt("Lokasi telah berubah lebih 10 km; data cuaca lokasi lama tidak dipaparkan.", "Location changed by more than 10 km; weather from the previous location is hidden.")
        }
        return prefix + cached + itxt(" (cache " + ageMinutes + " min)", " (cached " + ageMinutes + " min)")
    }

    private fun refreshLiveWeather() {
        if (!hasLocationPermission()) {
            renderLiveRamadanSummary(itxt("Lokasi belum dibenarkan. ", "Location permission unavailable. ") + cachedWeatherFallback("", null, null))
            return
        }
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
            .setMaxUpdateAgeMillis(10 * 60 * 1000L)
            .setDurationMillis(15000L)
            .build()
        val token = CancellationTokenSource()
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(request, token.token)
            .addOnSuccessListener { here ->
                if (here == null) {
                    renderLiveRamadanSummary(cachedWeatherFallback(itxt("Lokasi tidak tersedia. ", "Location unavailable. ")))
                    return@addOnSuccessListener
                }
                if (here.accuracy > 1500f) {
                    renderLiveRamadanSummary(itxt("Lokasi belum cukup tepat. ", "Location is not accurate enough. ") + cachedWeatherFallback("", here.latitude, here.longitude))
                    return@addOnSuccessListener
                }
                val lat = here.latitude
                val lon = here.longitude
                thread {
                    try {
                        val endpoint = URL("https://api.open-meteo.com/v1/forecast?latitude=" + lat +
                            "&longitude=" + lon +
                            "&current=temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m" +
                            "&timezone=Asia%2FKuala_Lumpur")
                        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = 12000
                            readTimeout = 15000
                            setRequestProperty("Accept", "application/json")
                            setRequestProperty("User-Agent", "MYMEDIVIA-IBADAH")
                        }
                        val response = try {
                            if (connection.responseCode !in 200..299) throw IOException("Weather HTTP " + connection.responseCode)
                            connection.inputStream.bufferedReader().use { it.readText() }
                        } finally { connection.disconnect() }
                        val current = JSONObject(response).optJSONObject("current")
                            ?: throw IOException("Current weather data missing")
                        val temp = current.optDouble("temperature_2m", Double.NaN)
                        val humidity = current.optInt("relative_humidity_2m", -1)
                        val rain = current.optDouble("precipitation", Double.NaN)
                        val wind = current.optDouble("wind_speed_10m", Double.NaN)
                        val code = current.optInt("weather_code", -1)
                        if (temp.isNaN()) throw IOException("Temperature unavailable")
                        val condition = when (code) {
                            0 -> itxt("Cerah", "Clear")
                            1, 2 -> itxt("Cerah berawan", "Mainly clear / partly cloudy")
                            3 -> itxt("Mendung", "Overcast")
                            45, 48 -> itxt("Berkabus", "Fog")
                            51, 53, 55, 56, 57 -> itxt("Gerimis", "Drizzle")
                            61, 63, 65, 66, 67 -> itxt("Hujan", "Rain")
                            71, 73, 75, 77 -> itxt("Salji", "Snow")
                            80, 81, 82 -> itxt("Hujan renyai", "Rain showers")
                            85, 86 -> itxt("Salji turun", "Snow showers")
                            95, 96, 99 -> itxt("Ribut petir", "Thunderstorm")
                            else -> itxt("Keadaan cuaca semasa", "Current conditions")
                        }
                        val summary = buildString {
                            append(String.format(Locale.US, "%.1f°C", temp)).append(" · ").append(condition)
                            if (humidity >= 0) append(" · ").append(itxt("Kelembapan ", "Humidity ")).append(humidity).append("%")
                            if (!rain.isNaN()) append(" · ").append(itxt("Hujan ", "Rain ")).append(String.format(Locale.US, "%.1f mm", rain))
                            if (!wind.isNaN()) append(" · ").append(itxt("Angin ", "Wind ")).append(String.format(Locale.US, "%.0f km/j", wind))
                        }
                        prefs.edit().putString("live_weather_summary", summary)
                            .putLong("live_weather_saved_at", System.currentTimeMillis())
                            .putString("live_weather_location", lat.toString() + "," + lon)
                            .putFloat("live_weather_accuracy_m", here.accuracy).apply()
                        runOnUiThread { renderLiveRamadanSummary(summary + itxt(" · ketepatan lokasi ±", " · location accuracy ±") + "%.0f m".format(Locale.US, here.accuracy)) }
                    } catch (_: Exception) {
                        runOnUiThread {
                            renderLiveRamadanSummary(cachedWeatherFallback(itxt("Cuaca terakhir: ", "Last weather: "), lat, lon))
                        }
                    }
                }
            }
            .addOnFailureListener {
                renderLiveRamadanSummary(cachedWeatherFallback(itxt("Cuaca terakhir: ", "Last weather: ")))
            }
    }

    override fun onResume() {
        super.onResume()
        liveInfoHandler.removeCallbacks(liveInfoRefresh)
        liveInfoHandler.post(liveInfoRefresh)
    }

    override fun onPause() {
        liveInfoHandler.removeCallbacks(liveInfoRefresh)
        super.onPause()
    }

    private fun surfaceBackground(color: Int = Color.WHITE, radiusDp: Float = 16f, strokeColor: Int = Color.rgb(224, 234, 228)): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp)
            setColor(color)
            setStroke(dp(1f).toInt(), strokeColor)
        }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun cardText(value: String) {
        val view = TextView(this).apply {
            text = value
            textSize = 14f
            setTextColor(if (ibadahTheme == "midnight") Color.rgb(35, 48, 65) else Color.rgb(48, 66, 58))
            setLineSpacing(dp(3f), 1f)
            setPadding(dp(16f).toInt(), dp(15f).toInt(), dp(16f).toInt(), dp(15f).toInt())
            background = surfaceBackground()
            elevation = dp(1f)
        }
        val params = LinearLayout.LayoutParams(-1, -2)
        params.bottomMargin = dp(10f).toInt()
        body.addView(view, params)
    }

    private fun chooseAzanAudio(requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        startActivityForResult(intent, requestCode)
    }

    private fun previewAzan(key: String) {
        val path = prefs.getString(key, null)
        if (path.isNullOrBlank() || !java.io.File(path).isFile) {
            Toast.makeText(this, itxt("Pilih fail audio dahulu.", "Choose an audio file first."), Toast.LENGTH_LONG).show()
            return
        }
        stopPreviewAzan()
        runCatching {
            val player = android.media.MediaPlayer()
            previewPlayer = player
            player.setOnPreparedListener { prepared ->
                if (previewPlayer === prepared) prepared.start()
            }
            player.setOnCompletionListener { completed ->
                if (previewPlayer === completed) {
                    previewPlayer = null
                    completed.release()
                }
            }
            player.setOnErrorListener { failed, _, _ ->
                if (previewPlayer === failed) previewPlayer = null
                runCatching { failed.release() }
                Toast.makeText(this, itxt("Ralat semasa memainkan audio azan.", "Error playing Azan audio."), Toast.LENGTH_LONG).show()
                true
            }
            player.setDataSource(path)
            player.prepareAsync()
            Toast.makeText(this, itxt("Ujian audio azan bermula.", "Azan audio test started."), Toast.LENGTH_SHORT).show()
        }.onFailure {
            stopPreviewAzan()
            Toast.makeText(this, itxt("Audio tidak dapat dimainkan.", "Audio could not be played."), Toast.LENGTH_LONG).show()
        }
    }

    private fun stopPreviewAzan(showMessage: Boolean = true) {
        val player = previewPlayer
        previewPlayer = null
        if (player != null) {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
        if (showMessage) Toast.makeText(this, itxt("Ujian audio dihentikan.", "Audio test stopped."), Toast.LENGTH_SHORT).show()
    }

    private fun showIslamicCenter() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 12, 18, 8)
            setBackgroundColor(Color.rgb(241, 247, 244))
        }
        val intro = TextView(this).apply {
            text = itxt("PUSAT ISLAM & KALENDAR HIJRAH\\nPanduan dan rujukan ibadah harian", "ISLAMIC CENTRE & HIJRI CALENDAR\\nDaily worship guidance and references")
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.rgb(16, 60, 54))
            setPadding(4, 8, 4, 14)
        }
        panel.addView(intro)
        val ramadanRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10, 8, 10, 8)
            setBackgroundColor(Color.WHITE)
        }
        ramadanRow.addView(TextView(this).apply {
            text = itxt("Mod Ramadan", "Ramadan mode")
            textSize = 15f
            setTextColor(Color.rgb(45, 55, 52))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        ramadanRow.addView(Switch(this).apply {
            isChecked = runCatching { prefs.getBoolean("ramadan_mode", false) }.getOrDefault(false)
            setOnCheckedChangeListener { _, checked ->
                val saved = runCatching { prefs.edit().putBoolean("ramadan_mode", checked).commit() }.getOrDefault(false)
                if (!saved) {
                    Toast.makeText(this@IbadahActivity, "Tetapan Mod Ramadan tidak dapat disimpan.", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this@IbadahActivity, if (checked) "Mod Ramadan diaktifkan" else "Mod Ramadan dimatikan", Toast.LENGTH_SHORT).show()
                }
            }
        })
        panel.addView(ramadanRow)
        fun menuButton(title: String, subtitle: String, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(14, 12, 14, 12)
                setBackgroundColor(Color.WHITE)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
            item.addView(TextView(this).apply {
                text = title
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.rgb(16, 90, 72))
            })
            item.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(Color.DKGRAY)
                setPadding(0, 3, 0, 0)
            })
            val params = LinearLayout.LayoutParams(-1, -2)
            params.topMargin = 7
            panel.addView(item, params)
        }
        menuButton(itxt("Papan Pemuka Ramadan", "Ramadan Dashboard"), itxt("Imsak, berbuka, doa dan amalan Ramadan", "Imsak, iftar, duas and Ramadan practices")) { showRamadanDashboard() }
        menuButton(itxt("Panduan Ramadan & doa berbuka", "Ramadan Guide & Iftar Dua"), itxt("Panduan puasa, doa berbuka dan persediaan Ramadan", "Fasting guidance, iftar dua and Ramadan preparation")) { showRamadanGuide() }
        menuButton(itxt("Peristiwa dan perayaan Islam", "Islamic Events & Celebrations"), itxt("Senarai tarikh penting dalam kalendar Hijrah", "Important dates in the Hijri calendar")) { showIslamicEvents() }
        menuButton(itxt("Panduan berpuasa", "Fasting Guide"), itxt("Niat, perkara yang membatalkan puasa dan adab berpuasa", "Intention, invalidators and fasting etiquette")) { showIbadahInfo("Panduan berpuasa", "Niat puasa hendaklah dibuat dengan ikhlas.\n\nJaga adab, pertuturan dan amalan sepanjang berpuasa.\n\nUntuk hukum terperinci dan keadaan khusus, rujuk pejabat mufti atau pihak berkuasa agama negeri.") }
        menuButton(itxt("Amalan sunat Ramadan", "Recommended Ramadan Practices"), itxt("Cadangan amalan harian sepanjang Ramadan", "Suggested daily practices during Ramadan")) { showIbadahInfo("Amalan sunat Ramadan", "• Membaca dan memahami al-Quran\n• Memperbanyak doa dan zikir\n• Bersedekah dan membantu orang lain\n• Menjaga solat fardu dan menghidupkan solat sunat\n• Bersahur dan menyegerakan berbuka apabila masuk waktunya") }
        menuButton(itxt("Doa harian Ramadan", "Daily Ramadan Duas"), itxt("Doa berbuka dan doa memohon keampunan", "Iftar dua and prayers for forgiveness")) { showRamadanGuide() }
        menuButton(itxt("Kalendar Hijrah & semakan tarikh", "Hijri Calendar & Date Check"), itxt("Semak tarikh rasmi berdasarkan pengumuman pihak berkuasa", "Check official dates against authority announcements")) { showIbadahInfo("Kalendar Hijrah", "Tarikh Hijrah dan tarikh perayaan di Malaysia boleh berbeza mengikut pengisytiharan rasmi. Sila semak pengumuman Penyimpan Mohor Besar Raja-Raja dan pihak berkuasa agama negeri.") }
        menuButton(itxt("Zakat fitrah", "Zakat Fitrah"), itxt("Maklumat dan kadar rasmi mengikut negeri", "Official information and rates by state")) { showIbadahInfo("Zakat fitrah", "Kadar zakat fitrah berbeza mengikut negeri dan tahun. Semak kadar terkini dengan Majlis Agama Islam atau pusat zakat negeri sebelum membuat bayaran.") }
        val scroll = ScrollView(this).apply { addView(panel) }
        android.app.AlertDialog.Builder(this)
            .setTitle(itxt("PUSAT ISLAM", "ISLAMIC CENTRE"))
            .setView(scroll)
            .setNegativeButton(itxt("Tutup", "Close"), null)
            .show()
    }

    private fun showIbadahInfo(title: String, message: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(itxt("Tutup", "Close"), null)
            .show()
    }

    private fun showRandomDua() {
        val container = doaCards ?: return
        var next = (0 until dailyDuas.size).random()
        if (dailyDuas.size > 1 && next == doaIndex) next = (next + 1) % dailyDuas.size
        doaIndex = next
        val item = dailyDuas[next]
        container.removeAllViews()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 14, 16, 14)
            setBackgroundColor(Color.WHITE)
        }
        card.addView(TextView(this).apply {
            text = if (ibadahLanguage == "en") item.en else item.ms
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ibadahDark)
        })
        card.addView(TextView(this).apply {
            text = item.ar
            textSize = 25f
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setTextColor(Color.BLACK)
            setPadding(0, 16, 0, 14)
        })
        card.addView(TextView(this).apply {
            text = item.rumi
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(0, 0, 0, 8)
        })
        card.addView(TextView(this).apply {
            text = if (ibadahLanguage == "en") item.meaningEn else item.meaningMs
            textSize = 14f
            setTextColor(Color.DKGRAY)
        })
        container.addView(card, LinearLayout.LayoutParams(-1, -2))
        container.addView(TextView(this).apply {
            text = "${next + 1} / ${dailyDuas.size}"
            textSize = 11f
            gravity = Gravity.END
            setTextColor(ibadahDark)
            setPadding(0, 4, 4, 0)
        })
    }

    private fun showRamadanDashboard() {
        val data = latestPrayerData
        val imsak = data?.optString("imsak").orEmpty().takeIf { it.isNotBlank() && it != "null" } ?: "Belum tersedia"
        val berbuka = data?.optString("maghrib").orEmpty().takeIf { it.isNotBlank() && it != "null" } ?: "Belum tersedia"
        val zoneName = zones.getOrNull(zone.selectedItemPosition)?.let { it.first + " — " + it.second } ?: "Zon belum dipilih"
        val message = buildString {
            append("Zon: ").append(zoneName).append("\\n")
            append("Imsak: ").append(imsak).append("\\n")
            append("Berbuka: ").append(berbuka).append("\\n\\n")
            append("Semak jadual rasmi JAKIM sebelum membuat keputusan waktu ibadah. Data dipaparkan berdasarkan kemas kini terakhir aplikasi.")
            append("\\n\\nDoa berbuka:\\n")
            append("ذَهَبَ الظَّمَأُ وَابْتَلَّتِ الْعُرُوقُ وَثَبَتَ الْأَجْرُ إِنْ شَاءَ اللَّهُ")
            append("\\nZahabaz-zama'u wabtallatil-'uruqu wa thabatal-ajru insya-Allah.")
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(itxt("Papan Pemuka Ramadan", "Ramadan Dashboard"))
            .setMessage(message)
            .setPositiveButton(itxt("Kemas kini waktu", "Refresh prayer times")) { _, _ -> loadTimes() }
            .setNegativeButton(itxt("Tutup", "Close"), null)
            .show()
    }

    private fun showRamadanGuide() {
        val message = "DOA BERBUKA PUASA\\nذَهَبَ الظَّمَأُ وَابْتَلَّتِ الْعُرُوقُ وَثَبَتَ الْأَجْرُ إِنْ شَاءَ اللَّهُ\\nZahabaz-zama'u wabtallatil-'uruqu wa thabatal-ajru insya-Allah.\\n\\nPanduan: semak waktu imsak dan berbuka mengikut zon rasmi, serta rujuk pengumuman pihak berkuasa agama bagi tarikh Ramadan dan Syawal."
        android.app.AlertDialog.Builder(this).setTitle(itxt("Panduan Ramadan", "Ramadan Guide")).setMessage(message).setPositiveButton(itxt("Tutup", "Close"), null).show()
    }

    private fun showIslamicEvents() {
        val items = arrayOf(
            "1 Muharam — Awal Tahun Hijrah",
            "10 Muharam — Hari Asyura",
            "12 Rabiulawal — Maulidur Rasul",
            "27 Rejab — Israk dan Mikraj",
            "15 Syaaban — Nisfu Syaaban",
            "17 Ramadan — Nuzul al-Quran (tertakluk takwim negeri)",
            "1 Syawal — Hari Raya Aidilfitri",
            "10 Zulhijjah — Hari Raya Aidiladha",
            "9 Zulhijjah — Hari Arafah"
        )
        android.app.AlertDialog.Builder(this).setTitle(itxt("Peristiwa & perayaan Islam", "Islamic Events & Celebrations"))
            .setItems(items, null).setPositiveButton(itxt("Tutup", "Close"), null).show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        if (requestCode != PICK_AZAN_NORMAL && requestCode != PICK_AZAN_FAJR) return
        val key = if (requestCode == PICK_AZAN_FAJR) "azan_fajr_path" else "azan_normal_path"
        val savedPath = runCatching {
            val folder = java.io.File(filesDir, "ibadah_audio").apply { mkdirs() }
            val target = java.io.File(folder, "$key-${System.currentTimeMillis()}.audio")
            contentResolver.openInputStream(data.data!!)?.use { input ->
                java.io.FileOutputStream(target).use { output -> input.copyTo(output) }
            } ?: error("Fail tidak dapat dibaca")
            target.absolutePath
        }.getOrNull()
        if (savedPath == null) {
            Toast.makeText(this, itxt("Gagal menyimpan audio azan.", "Failed to save Azan audio."), Toast.LENGTH_LONG).show()
        } else {
            prefs.edit().putString(key, savedPath).apply()
            Toast.makeText(this, itxt("Audio azan disimpan untuk kegunaan luar talian.", "Azan audio saved for offline use."), Toast.LENGTH_LONG).show()
        }
    }

    private fun hasLocationPermission(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requestAutomaticLocationDetection() {
        if (!hasLocationPermission()) {
            status.text = itxt("Benarkan akses lokasi supaya zon solat dapat dikesan secara automatik.", "Allow location access to detect the prayer zone automatically.")
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                743
            )
        } else {
            detectPrayerZone()
        }
    }

    private fun detectPrayerZone() {
        if (!hasLocationPermission()) {
            requestAutomaticLocationDetection()
            return
        }
        status.text = itxt("Mendapatkan lokasi semasa untuk menentukan zon solat…", "Getting your current location to determine the prayer zone…")
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(0)
            .setDurationMillis(25000)
            .build()
        val token = CancellationTokenSource()
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(request, token.token)
            .addOnSuccessListener { here ->
                if (here == null || here.accuracy > 150f ||
                    System.currentTimeMillis() - here.time > 60000L) {
                    status.text = itxt("Lokasi GPS semasa belum cukup tepat (sasaran ketepatan 150 m). Pastikan GPS dihidupkan dan cuba lagi.", "Current GPS fix is not accurate enough (150 m accuracy required). Turn on GPS and try again.")
                    return@addOnSuccessListener
                }
                thread {
                    try {
                        val endpoint = URL("https://api.waktusolat.app/zones/${here.latitude}/${here.longitude}")
                        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = 12000
                            readTimeout = 15000
                            setRequestProperty("Accept", "application/json")
                            setRequestProperty("Cache-Control", "no-cache")
                            setRequestProperty("User-Agent", "MYMEDIVIA/IBADAH")
                        }
                        val responseCode = connection.responseCode
                        if (responseCode !in 200..299) throw IOException("Perkhidmatan zon GPS membalas HTTP " + responseCode)
                        val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                        connection.disconnect()
                        val result = JSONObject(responseText)
                        val detectedCode = result.optString("zone", result.optString("jakimCode", result.optString("code", ""))).trim().uppercase(Locale.ROOT)
                        if (!detectedCode.matches(Regex("[A-Z]{3}[0-9]{2}"))) throw IOException("Kod zon GPS tidak sah atau tidak dikenali")
                        val district = result.optString("district", result.optString("daerah", result.optString("location", ""))).trim()
                        val stateName = result.optString("state", result.optString("negeri", "")).trim()
                        val suggestion = zones.firstOrNull { it.first == detectedCode }
                            ?: throw IOException("Zon " + detectedCode + " tiada dalam senarai zon yang dimuatkan")
                        runOnUiThread {
                            zone.setSelection(zones.indexOfFirst { it.first == suggestion.first })
                            prefs.edit().putString("zone", suggestion.first).apply()
                            val placeLabel = listOf(district, stateName).filter { it.isNotBlank() }.distinct().joinToString(", ")
                            status.text = itxt("Zon dikesan melalui GPS: ", "GPS-detected zone: ") + suggestion.first + if (placeLabel.isBlank()) "" else " · " + placeLabel
                            loadTimes()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            status.text = itxt("Zon automatik tidak dapat disahkan. Sila pilih zon JAKIM secara manual. Butiran: ", "Automatic zone could not be verified. Please select the JAKIM zone manually. Details: ") + (e.message ?: e.javaClass.simpleName)
                        }
                    }
                }
            }
            .addOnFailureListener { error ->
                status.text = itxt("Gagal mendapatkan lokasi semasa: ", "Could not get current location: ") + (error.message ?: itxt("Semak tetapan GPS dan kebenaran lokasi.", "Check GPS settings and location permission."))
            }
    }

    private fun loadAllZones(onComplete: () -> Unit = {}) {
        status.text = itxt("Memuatkan semua zon waktu solat Malaysia…", "Loading all Malaysian prayer zones…")
        thread {
            try {
                val conn = (URL("https://api.waktusolat.app/zones").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 12000; readTimeout = 15000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "MYMEDIVIA/2.2.2")
                }
                val code = conn.responseCode
                if (code !in 200..299) throw IOException("Pelayan zon membalas HTTP " + code)
                val response = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val root = org.json.JSONTokener(response).nextValue()
                val items = when (root) {
                    is org.json.JSONArray -> root
                    is JSONObject -> root.optJSONArray("zones") ?: root.optJSONArray("data") ?: root.optJSONArray("results")
                    else -> null
                } ?: throw IOException("Format senarai zon tidak dikenali")
                val found = mutableListOf<Pair<String,String>>()
                for (i in 0 until items.length()) {
                    val o = items.optJSONObject(i) ?: continue
                    val codeValue = o.optString("jakimCode", o.optString("zone", o.optString("code", ""))).trim()
                    if (codeValue.isBlank() || codeValue == "null") continue
                    val state = o.optString("negeri", o.optString("state", "")).trim()
                    val district = o.optString("daerah", o.optString("district", o.optString("location", o.optString("name", "")))).trim()
                    val label = listOf(state, district).filter { it.isNotBlank() && it != "null" }.distinct().joinToString(": ")
                    found.add(codeValue.uppercase(Locale.ROOT) to (if (label.isBlank()) codeValue else label))
                }
                if (found.isEmpty()) throw IOException("Tiada zon sah diterima")
                runOnUiThread {
                    val saved = prefs.getString("zone", "PRK02")
                    zones = found.distinctBy { it.first }.sortedBy { it.first }
                    zoneAdapter.clear()
                    zoneAdapter.addAll(zones.map { it.first + " — " + it.second })
                    zoneAdapter.notifyDataSetChanged()
                    zone.setSelection(zones.indexOfFirst { it.first == saved }.coerceAtLeast(0))
                    status.text = itxt("Senarai zon Malaysia dimuatkan: ", "Malaysian zone list loaded: ") + zones.size + itxt(" zon.", " zones.")
                    onComplete()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = itxt("Tidak dapat memuatkan senarai zon. Semak internet. Butiran: ", "Could not load the zone list. Check your internet. Details: ") + (e.message ?: e.javaClass.simpleName)
                    onComplete()
                }
            }
        }
    }

    private fun loadTimes() {
        val selected = zones.getOrElse(zone.selectedItemPosition) { zones.firstOrNull { it.first == "PRK02" } ?: zones[0] }
        prefs.edit().putString("zone",selected.first).apply()
        status.text = itxt("Sedang mengemas kini untuk ", "Updating for ") + selected.second
        thread {
            try {
                
                val malaysiaCalendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kuala_Lumpur"), Locale.US)
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
                }.format(malaysiaCalendar.time)
                val requestUrl = "https://api.waktusolat.app/v2/solat/" + selected.first +
                    "?year=" + malaysiaCalendar.get(Calendar.YEAR) +
                    "&month=" + (malaysiaCalendar.get(Calendar.MONTH) + 1)
                val connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 12000; readTimeout = 15000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Cache-Control", "no-cache")
                    setRequestProperty("User-Agent", "MYMEDIVIA/2.2.3")
                }
                val responseCode = connection.responseCode
                if (responseCode !in 200..299) throw IOException("Pelayan waktu solat membalas HTTP " + responseCode)
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val json = JSONObject(responseText)
                fun normalizedDate(candidate: JSONObject): String? {
                    val rawDate = candidate.optString("date",
                        candidate.optString("gregorian", candidate.optString("gregorianDate", ""))).trim()
                    if (rawDate.isBlank() || rawDate == "null") return null
                    val kl = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
                    val output = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = kl }
                    val numeric = rawDate.toLongOrNull()
                    if (numeric != null) {
                        val millis = if (numeric > 100000000000L) numeric else numeric * 1000L
                        return output.format(Date(millis))
                    }
                    // Normalize Malay month names explicitly; Android's localized MMM parser
                    // does not recognize every JAKIM/API spelling consistently (e.g. "Dis").
                    val monthMap = mapOf(
                        "jan" to "01", "januari" to "01",
                        "feb" to "02", "februari" to "02",
                        "mac" to "03", "march" to "03", "mar" to "03",
                        "apr" to "04", "april" to "04",
                        "mei" to "05", "may" to "05",
                        "jun" to "06", "june" to "06",
                        "jul" to "07", "julai" to "07", "july" to "07",
                        "ogos" to "08", "aug" to "08", "august" to "08",
                        "sep" to "09", "september" to "09",
                        "okt" to "10", "oktober" to "10", "oct" to "10", "october" to "10",
                        "nov" to "11", "november" to "11",
                        "dis" to "12", "disember" to "12", "dec" to "12", "december" to "12"
                    )
                    val cleaned = rawDate.lowercase(Locale.ROOT)
                        .replace(",", " ").replace(Regex("\\s+"), " ").trim()
                    val parts = cleaned.split(Regex("[\\s/-]+")).filter { it.isNotBlank() }
                    if (parts.size == 3) {
                        val day: String
                        val month: String
                        val year: String
                        val monthIndex = parts.indexOfFirst { monthMap.containsKey(it) }
                        if (monthIndex >= 0) {
                            day = parts[(monthIndex + 2) % 3]
                            month = monthMap[parts[monthIndex]]!!
                            year = parts[(monthIndex + 1) % 3]
                        } else {
                            day = parts[0]
                            month = parts[1].padStart(2, '0')
                            year = parts[2]
                        }
                        val d = day.toIntOrNull()
                        val m = month.toIntOrNull()
                        val y = year.toIntOrNull()
                        if (d != null && m != null && y != null && y in 2000..2100 &&
                            m in 1..12 && d in 1..31) {
                            val calendar = Calendar.getInstance(kl, Locale.US).apply {
                                clear()
                                set(y, m - 1, d, 12, 0, 0)
                            }
                            if (calendar.get(Calendar.YEAR) == y &&
                                calendar.get(Calendar.MONTH) == m - 1 &&
                                calendar.get(Calendar.DAY_OF_MONTH) == d) return output.format(calendar.time)
                        }
                    }
                    val iso = listOf("yyyy-MM-dd'T'HH:mm:ss.SSSX", "yyyy-MM-dd'T'HH:mm:ssX",
                        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")
                    for (pattern in iso) {
                        try {
                            val parser = SimpleDateFormat(pattern, Locale.US).apply {
                                isLenient = false
                                timeZone = TimeZone.getTimeZone("UTC")
                            }
                            val parsed = parser.parse(rawDate) ?: continue
                            return output.format(parsed)
                        } catch (_: Exception) { }
                    }
                    return null
                }
                fun findExactDay(payload: JSONObject): JSONObject? {
                    val list = payload.optJSONArray("prayerTime")
                        ?: payload.optJSONArray("prayers")
                        ?: payload.optJSONArray("data")
                    if (list != null) {
                        for (i in 0 until list.length()) {
                            val candidate = list.optJSONObject(i) ?: continue
                            if (normalizedDate(candidate) == today) return candidate
                        }
                    }
                    val direct = payload.optJSONObject("data")
                    if (direct != null && normalizedDate(direct) == today) return direct
                    if (normalizedDate(payload) == today) return payload
                    return null
                }
                var data = findExactDay(json)
                if (data == null) {
                    // Fallback to the documented V1 single-day endpoint; never substitute another date.
                    val day = malaysiaCalendar.get(Calendar.DAY_OF_MONTH)
                    val dailyUrl = "https://api.waktusolat.app/solat/" + selected.first + "/" + day +
                        "?month=" + (malaysiaCalendar.get(Calendar.MONTH) + 1) +
                        "&year=" + malaysiaCalendar.get(Calendar.YEAR)
                    val dailyConnection = (URL(dailyUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"; connectTimeout = 12000; readTimeout = 15000
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("Cache-Control", "no-cache")
                        setRequestProperty("User-Agent", "MYMEDIVIA/2.2.4")
                    }
                    val dailyCode = dailyConnection.responseCode
                    if (dailyCode in 200..299) {
                        val dailyText = dailyConnection.inputStream.bufferedReader().use { it.readText() }
                        val dailyJson = JSONObject(dailyText)
                        val dailyList = dailyJson.optJSONArray("prayerTime")
                            ?: dailyJson.optJSONArray("prayers")
                            ?: dailyJson.optJSONArray("data")
                        data = findExactDay(dailyJson)
                        if (data == null && dailyList != null && dailyList.length() == 1) {
                            val only = dailyList.optJSONObject(0)
                            if (only != null && normalizedDate(only) == today) data = only
                        }
                        // The V1 day-specific endpoint is already scoped to the requested
                        // zone/day/month/year. Some deployments return the prayer fields directly
                        // without repeating a date field; accept that response only when it contains
                        // the required prayer-time keys and the exact-day request itself succeeded.
                        fun hasPrayerFields(value: JSONObject): Boolean {
                            return (value.has("fajr") || value.has("subuh")) &&
                                (value.has("dhuhr") || value.has("zohor")) &&
                                (value.has("maghrib")) && (value.has("isha") || value.has("isyak"))
                        }
                        if (data == null && normalizedDate(dailyJson) == today && hasPrayerFields(dailyJson)) {
                            data = dailyJson
                        }
                        if (data == null) {
                            val nested = dailyJson.optJSONObject("prayerTime")
                                ?: dailyJson.optJSONObject("data")
                            if (nested != null && hasPrayerFields(nested) &&
                                (normalizedDate(nested) == today || normalizedDate(dailyJson) == today)) {
                                data = nested
                            }
                        }
                        if (data == null && dailyList != null && dailyList.length() == 1) {
                            val only = dailyList.optJSONObject(0)
                            if (only != null && hasPrayerFields(only) &&
                                (normalizedDate(only) == today || dailyCode in 200..299)) data = only
                        }
                        if (data == null && hasPrayerFields(dailyJson)) data = dailyJson
                    }
                    dailyConnection.disconnect()
                }
                val exactData = data ?: throw IOException(
                    "Pelayan tidak memulangkan data tepat untuk " + today + " bagi zon " + selected.first +
                    ". Tiada waktu daripada tarikh lain digunakan. Sila cuba lagi kemudian."
                )
                val requiredPrayerKeys = listOf("fajr", "dhuhr", "asr", "maghrib", "isha")
                val missingPrayer = requiredPrayerKeys.firstOrNull { prayerHourMinute(exactData, it) == null }
                if (missingPrayer != null) {
                    throw IOException("Data waktu solat tidak lengkap atau format masa tidak sah: " + missingPrayer)
                }
                latestPrayerData=exactData
                prefs.edit()
                    .putString("prayer_cache_zone", selected.first)
                    .putString("prayer_cache_date", today)
                    .putLong("prayer_cache_saved_at", System.currentTimeMillis())
                    .putString("prayer_cache_json", exactData.toString())
                    .apply()
                val labels=listOf("imsak" to "Imsak","fajr" to "Subuh","syuruk" to "Syuruk","dhuhr" to "Zohor","asr" to "Asar","maghrib" to "Maghrib / Berbuka","isha" to "Isyak")
                runOnUiThread {
                    times.removeAllViews()
                    labels.forEach { pair ->
                        val raw=exactData.optString(pair.first)
                        if (raw.isNotBlank() && raw!="null") {
                            val value=if(raw.matches(Regex("[0-9]{10,}"))) SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date(raw.toLong()*1000)) else raw
                            val line=TextView(this).apply { text=pair.second+"     "+value; textSize=16f; setTextColor(Color.rgb(20,75,58)); setPadding(15,13,15,13); setBackgroundColor(Color.WHITE) }
                            val lp=LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=4; times.addView(line,lp)
                        }
                    }
                    status.text=itxt("Data waktu solat dikemas kini: ", "Prayer times updated: ")+today+" · "+selected.first
                    renderLiveRamadanSummary()
                    updatePrayerAlarms()
                }
            
            } catch (e: java.net.UnknownHostException) {
                showSameDayPrayerCache(selected.first, "Tiada sambungan internet. Menggunakan cache hari ini jika tersedia.")
            } catch (e: java.net.SocketTimeoutException) {
                showSameDayPrayerCache(selected.first, "Sambungan pelayan tamat masa. Menggunakan cache hari ini jika tersedia.")
            } catch (e: IOException) {
                showSameDayPrayerCache(selected.first, "Gagal mengesahkan data waktu solat: " + (e.message ?: "ralat rangkaian"))
            } catch (e: Exception) {
                showSameDayPrayerCache(selected.first, "Data waktu solat tidak dapat dibaca: " + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun showManualPrayerEditor() {
        val current = latestPrayerData ?: run {
            Toast.makeText(this, itxt("Muatkan jadual waktu solat dahulu.", "Load prayer times first."), Toast.LENGTH_LONG).show()
            return
        }
        val keys = listOf("imsak", "fajr", "dhuhr", "asr", "maghrib", "isha")
        val labels = listOf("Imsak", "Subuh", "Zohor", "Asar", "Maghrib", "Isyak")
        val edits = mutableListOf<EditText>()
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 8, 18, 4) }
        layout.addView(TextView(this).apply { text = itxt("Masukkan masa HH:mm. Masa manual digunakan untuk paparan dan alarm hari ini. Sahkan dengan masjid atau pihak berkuasa agama.", "Enter HH:mm. Manual times apply to today's display and alarms. Verify with your local mosque or religious authority."); textSize = 13f; setTextColor(Color.DKGRAY) })
        keys.forEachIndexed { index, key ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 7, 0, 7) }
            row.addView(TextView(this).apply { text = labels[index]; textSize = 14f; setTextColor(ibadahDark) }, LinearLayout.LayoutParams(0, -2, 1f))
            val pair = prayerHourMinute(current, key)
            val edit = EditText(this).apply { setSingleLine(true); hint = "HH:mm"; setEms(6); gravity = Gravity.CENTER; setText(pair?.let { "%02d:%02d".format(Locale.US, it.first, it.second) } ?: "") }
            edits.add(edit); row.addView(edit); layout.addView(row)
        }
        val dialog = android.app.AlertDialog.Builder(this).setTitle(itxt("Laraskan waktu solat", "Adjust prayer times")).setView(ScrollView(this).apply { addView(layout) }).setNegativeButton(itxt("Batal", "Cancel"), null).setPositiveButton(itxt("Simpan", "Save"), null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val values = JSONObject()
                for (i in keys.indices) {
                    val raw = edits[i].text.toString().trim()
                    if (raw.isBlank()) continue
                    if (!raw.matches(Regex("^(?:[01]?[0-9]|2[0-3]):[0-5][0-9]$"))) { edits[i].error = itxt("Format HH:mm tidak sah", "Invalid HH:mm format"); return@setOnClickListener }
                    values.put(keys[i], raw)
                }
                if (values.length() == 0) return@setOnClickListener
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Kuala_Lumpur") }.format(Date())
                prefs.edit().putString("manual_prayer_times_" + date, values.toString()).apply()
                val merged = JSONObject(current.toString())
                keys.forEach { key -> if (values.has(key)) merged.put(key, values.optString(key)) }
                latestPrayerData = merged
                prefs.edit().putString("prayer_cache_json", merged.toString()).apply()
                times.removeAllViews()
                keys.forEachIndexed { i, key -> if (merged.has(key)) times.addView(TextView(this).apply { text = labels[i] + "     " + merged.optString(key); textSize = 16f; setTextColor(ibadahDark); setPadding(15, 13, 15, 13); background = surfaceBackground() }) }
                status.text = itxt("Waktu manual disimpan untuk hari ini.", "Manual times saved for today.")
                updatePrayerAlarms(); dialog.dismiss()
            }
        }
        dialog.show()
    }
    private fun prayerHourMinute(data: JSONObject, key: String): Pair<Int, Int>? {
        val raw = data.optString(key)
        val epoch = raw.toLongOrNull()
        if (epoch != null) {
            val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kuala_Lumpur")).apply {
                timeInMillis = epoch * 1000L
            }
            return calendar.get(Calendar.HOUR_OF_DAY) to calendar.get(Calendar.MINUTE)
        }
        val parts = raw.split(":")
        if (parts.size < 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].take(2).toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    private fun showSameDayPrayerCache(zoneCode: String, reason: String) {
        val kl = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = kl }.format(Date())
        val cachedZone = prefs.getString("prayer_cache_zone", null)
        val cachedDate = prefs.getString("prayer_cache_date", null)
        val raw = prefs.getString("prayer_cache_json", null)
        val cached = if (cachedZone == zoneCode && cachedDate == today && !raw.isNullOrBlank()) {
            runCatching { JSONObject(raw) }.getOrNull()
        } else null
        runOnUiThread {
            if (cached == null) {
                status.text = reason + " Tiada cache yang sepadan dengan tarikh dan zon hari ini. Sila semak jadual rasmi JAKIM."
                return@runOnUiThread
            }
            latestPrayerData = cached
            times.removeAllViews()
            val labels = listOf("imsak" to "Imsak", "fajr" to "Subuh", "syuruk" to "Syuruk",
                "dhuhr" to "Zohor", "asr" to "Asar", "maghrib" to "Maghrib / Berbuka", "isha" to "Isyak")
            labels.forEach { item ->
                val value = cached.optString(item.first)
                if (value.isNotBlank() && value != "null") {
                    times.addView(TextView(this).apply {
                        text = item.second + "     " + value
                        textSize = 16f
                        setTextColor(Color.rgb(20, 75, 58))
                        setPadding(15, 13, 15, 13)
                        setBackgroundColor(Color.WHITE)
                    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 4 })
                }
            }
            status.text = reason + " Cache bertarikh " + today + " untuk zon " + zoneCode +
                ". Data cache mungkin belum mencerminkan pembetulan terkini; sahkan dengan JAKIM."
            updatePrayerAlarms()
        }
    }

    private fun updatePrayerAlarms() {
        val data = latestPrayerData
        val prayerReminders = listOf("fajr" to "Subuh", "dhuhr" to "Zohor", "asr" to "Asar", "maghrib" to "Maghrib", "isha" to "Isyak")
        prayerReminders.forEachIndexed { index, prayer ->
            val id = 1200 + index
            IbadahReminderReceiver.cancel(this, id)
            if (prefs.getBoolean("reminder_0", true)) {
                data?.let { prayerHourMinute(it, prayer.first) }?.let { time ->
                    IbadahReminderReceiver.schedule(this, id, "Waktu solat " + prayer.second,
                        "Telah masuk waktu " + prayer.second + ".", time.first, time.second)
                }
            }
        }

        listOf("imsak" to 1, "maghrib" to 2).forEach { item ->
            val id = 1300 + item.second
            IbadahReminderReceiver.cancel(this, id)
            if (prefs.getBoolean("reminder_" + item.second, true)) {
                data?.let { prayerHourMinute(it, item.first) }?.let { time ->
                    val isImsak = item.first == "imsak"
                    IbadahReminderReceiver.schedule(this, id,
                        if (isImsak) "Waktu Imsak" else "Waktu Berbuka",
                        if (isImsak) "Waktu imsak telah tiba." else "Selamat berbuka puasa.",
                        time.first, time.second)
                }
            }
        }

        val dailyReminders = listOf(
            Triple(3, 1403, "Peringatan Doa Pagi") to (7 to 0),
            Triple(4, 1404, "Peringatan Doa Petang") to (18 to 0),
            Triple(5, 1405, "Peringatan Doa Sebelum Tidur") to (21 to 0)
        )
        dailyReminders.forEach { (reminder, time) ->
            val (preferenceIndex, id, title) = reminder
            IbadahReminderReceiver.cancel(this, id)
            if (prefs.getBoolean("reminder_" + preferenceIndex, false)) {
                IbadahReminderReceiver.schedule(this, id, title,
                    when (preferenceIndex) {
                        3 -> "Luangkan masa untuk membaca doa pagi."
                        4 -> "Luangkan masa untuk membaca doa petang."
                        else -> "Baca doa sebelum tidur."
                    }, time.first, time.second)
            }
        }

        val fridayId = 1406
        IbadahReminderReceiver.cancel(this, fridayId)
        if (prefs.getBoolean("reminder_6", false)) {
            IbadahReminderReceiver.scheduleWeekly(this, fridayId,
                "Peringatan Hari Jumaat",
                "Jangan lupa membaca Surah Al-Kahfi dan memperbanyak selawat.",
                Calendar.FRIDAY, 8, 0)
        }
    }

    override fun onDestroy() {
        liveInfoHandler.removeCallbacksAndMessages(null)
        stopPreviewAzan(showMessage = false)
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 742 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) showCompass()
        if (requestCode == 743 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            detectPrayerZone()
            refreshLiveWeather()
        }
    }

    private fun showCompass() {
        if (!hasLocationPermission()) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                742
            )
            return
        }
        status.text = itxt("Mendapatkan lokasi semasa untuk kompas kiblat…", "Getting current location for the Qibla compass…")
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(0)
            .setDurationMillis(25000)
            .build()
        val token = CancellationTokenSource()
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(request, token.token)
            .addOnSuccessListener { here ->
                if (here == null || here.accuracy > 100f ||
                    System.currentTimeMillis() - here.time > 60000L) {
                    Toast.makeText(this, itxt("Lokasi semasa belum cukup tepat untuk kompas kiblat. Hidupkan GPS dan cuba lagi.", "Current location is not accurate enough for Qibla. Turn on GPS and try again."), Toast.LENGTH_LONG).show()
                } else {
                    showCompassAtLocation(here)
                }
            }
            .addOnFailureListener {
                Toast.makeText(this, itxt("Tidak dapat mendapatkan lokasi semasa. Semak GPS dan kebenaran lokasi.", "Could not get current location. Check GPS and location permission."), Toast.LENGTH_LONG).show()
            }
    }

    private fun showCompassAtLocation(here: android.location.Location) {
        val manager = getSystemService(SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sensor == null) {
            Toast.makeText(this, itxt("Sensor kompas peranti tidak tersedia.", "Device compass sensor is unavailable."), Toast.LENGTH_LONG).show()
            return
        }

        val kaabaLat = Math.toRadians(21.4225)
        val kaabaLon = Math.toRadians(39.8262)
        val lat = Math.toRadians(here.latitude)
        val dlon = kaabaLon - Math.toRadians(here.longitude)
        val qiblaBearing = (Math.toDegrees(kotlin.math.atan2(
            kotlin.math.sin(dlon),
            kotlin.math.cos(lat) * kotlin.math.tan(kaabaLat) -
                kotlin.math.sin(lat) * kotlin.math.cos(dlon)
        )) + 360.0) % 360.0
        val declination = GeomagneticField(
            here.latitude.toFloat(), here.longitude.toFloat(),
            here.altitude.toFloat(), System.currentTimeMillis()
        ).declination.toDouble()

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(18, 12, 18, 12)
        }
        val kaabaHeader = TextView(this).apply {
            text = "🕋\n" + itxt("KAABAH", "THE KAABA")
            textSize = 24f
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ibadahDark)
            setPadding(8, 8, 8, 14)
        }
        panel.addView(kaabaHeader, LinearLayout.LayoutParams(-1, -2))
        val compassDial = QiblaCompassDial(this)
        panel.addView(compassDial, LinearLayout.LayoutParams(-1, 0, 1f))
        val details = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
            setPadding(8, 12, 8, 8)
        }
        panel.addView(details, LinearLayout.LayoutParams(-1, -2))
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle(itxt("KOMPAS ARAH KIBLAT","QIBLA COMPASS"))
            .setView(panel)
            .setPositiveButton(itxt("Tutup", "Close"), null)
            .create()

        var sensorReliable = false
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {
                sensorReliable = accuracy == SensorManager.SENSOR_STATUS_ACCURACY_HIGH || accuracy == SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
                if (!sensorReliable) {
                    details.text = itxt("AMARAN: Bacaan kompas tidak stabil. Jauhkan telefon daripada magnet, casing bermagnet dan peralatan elektronik. Kalibrasi kompas sebelum digunakan.", "WARNING: Compass reading is unstable. Keep the phone away from magnets, magnetic cases and electronics. Calibrate the compass before use.")
                }
            }

            override fun onSensorChanged(event: SensorEvent) {
                val raw = FloatArray(9)
                val rotation = FloatArray(9)
                val orientation = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(raw, event.values)
                when (windowManager.defaultDisplay.rotation) {
                    Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(raw, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, rotation)
                    Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(raw, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, rotation)
                    Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(raw, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, rotation)
                    else -> System.arraycopy(raw, 0, rotation, 0, raw.size)
                }
                SensorManager.getOrientation(rotation, orientation)
                val magneticHeading = (Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0
                val trueHeading = (magneticHeading + declination + 360.0) % 360.0
                val relativeQibla = (qiblaBearing - trueHeading + 360.0) % 360.0
                compassDial.update(relativeQibla, trueHeading, sensorReliable)
                details.text = if (sensorReliable) {
                    "ARAH KIBLAT: %.1f° dari utara benar\nLokasi: %.5f, %.5f\nKetepatan GPS: ±%.0f m\nDeklinasi magnet: %.1f°\n\nPusing telefon sehingga jarum merah menunjuk tepat ke atas.".format(
                        qiblaBearing, here.latitude, here.longitude, here.accuracy, declination
                    )
                } else {
                    "AMARAN: Sensor kompas tidak stabil. Jangan gunakan bacaan ini sehingga kompas dikalibrasi.\nBearing geografi: %.1f°".format(qiblaBearing)
                }
            }
        }
        dialog.setOnDismissListener { manager.unregisterListener(listener) }
        dialog.show()
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    private inner class QiblaCompassDial(context: android.content.Context) : View(context) {
        private val dialPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var relativeQibla = 0.0
        private var trueHeading = 0.0
        private var reliable = true

        fun update(relative: Double, heading: Double, isReliable: Boolean) {
            relativeQibla = relative
            trueHeading = heading
            reliable = isReliable
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = (minOf(width, height) / 2f) - 24f
            if (radius <= 0f) return

            dialPaint.style = Paint.Style.FILL
            dialPaint.color = Color.rgb(246, 249, 247)
            canvas.drawCircle(cx, cy, radius, dialPaint)

            dialPaint.style = Paint.Style.STROKE
            dialPaint.strokeWidth = 4f
            dialPaint.color = Color.rgb(20, 75, 60)
            canvas.drawCircle(cx, cy, radius, dialPaint)

            canvas.save()
            canvas.rotate((-trueHeading).toFloat(), cx, cy)
            for (degree in 0 until 360 step 5) {
                val major = degree % 30 == 0
                val medium = degree % 10 == 0
                val inner = radius - if (major) 22f else if (medium) 15f else 9f
                dialPaint.strokeWidth = if (major) 3f else 1.3f
                dialPaint.color = if (major) Color.rgb(30, 65, 55) else Color.LTGRAY
                canvas.drawLine(cx, cy - radius + 7f, cx, cy - inner, dialPaint)
                canvas.rotate(5f, cx, cy)
            }
            val labels = listOf("N", "E", "S", "W")
            for (i in labels.indices) {
                val angle = Math.toRadians(i * 90.0)
                val tx = cx + kotlin.math.sin(angle).toFloat() * (radius - 48f)
                val ty = cy - kotlin.math.cos(angle).toFloat() * (radius - 48f)
                dialPaint.style = Paint.Style.FILL
                dialPaint.textAlign = Paint.Align.CENTER
                dialPaint.textSize = 22f
                dialPaint.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                dialPaint.color = if (i == 0) Color.rgb(190, 35, 35) else Color.rgb(25, 65, 55)
                canvas.drawText(labels[i], tx, ty + 8f, dialPaint)
            }
            canvas.restore()

            canvas.save()
            canvas.rotate(relativeQibla.toFloat(), cx, cy)
            val needle = Path().apply {
                moveTo(cx, cy - radius + 42f)
                lineTo(cx - 13f, cy + 10f)
                lineTo(cx, cy + 2f)
                lineTo(cx + 13f, cy + 10f)
                close()
            }
            dialPaint.style = Paint.Style.FILL
            dialPaint.color = if (reliable) Color.rgb(205, 35, 35) else Color.GRAY
            canvas.drawPath(needle, dialPaint)
            canvas.restore()

            dialPaint.color = Color.rgb(20, 75, 60)
            canvas.drawCircle(cx, cy, 9f, dialPaint)
            dialPaint.color = Color.WHITE
            canvas.drawCircle(cx, cy, 3f, dialPaint)

            dialPaint.color = Color.rgb(20, 75, 60)
            dialPaint.textAlign = Paint.Align.CENTER
            dialPaint.textSize = 15f
            dialPaint.typeface = android.graphics.Typeface.DEFAULT_BOLD
            canvas.drawText("KIBLAT", cx, cy + radius + 18f, dialPaint)
        }
    }

    private fun label(text: String) {
        body.addView(TextView(this).apply {
            this.text = text
            textSize = 12f
            letterSpacing = 0.06f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ibadahDark)
            setPadding(dp(2f).toInt(), dp(20f).toInt(), dp(2f).toInt(), dp(9f).toInt())
        })
    }

    private fun button(text: String, action: () -> Unit) {
        val buttonColor = when (ibadahTheme) {
            "ocean" -> Color.rgb(25, 118, 168)
            "emerald" -> Color.rgb(0, 128, 96)
            "lavender" -> Color.rgb(91, 65, 145)
            "midnight" -> Color.rgb(31, 55, 91)
            "rose" -> Color.rgb(190, 83, 112)
            "amber" -> Color.rgb(190, 125, 25)
            "teal" -> Color.rgb(0, 137, 137)
            "graphite" -> Color.rgb(91, 102, 116)
            "sand" -> Color.rgb(156, 122, 78)
            else -> Color.rgb(11, 107, 79)
        }
        val b = TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(16f).toInt(), dp(16f).toInt(), dp(16f).toInt(), dp(16f).toInt())
            minHeight = dp(52f).toInt()
            background = surfaceBackground(buttonColor, 14f, buttonColor)
            elevation = dp(2f)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val params = LinearLayout.LayoutParams(-1, -2)
        params.bottomMargin = dp(9f).toInt()
        body.addView(b, params)
    }

    private fun dua(title: String, arabic: String, rumi: String, meaning: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17f).toInt(), dp(16f).toInt(), dp(17f).toInt(), dp(16f).toInt())
            background = surfaceBackground()
            elevation = dp(1f)
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ibadahDark)
        })
        box.addView(TextView(this).apply {
            text = arabic
            textSize = 25f
            gravity = Gravity.RIGHT
            textDirection = View.TEXT_DIRECTION_RTL
            setTextColor(Color.BLACK)
            setPadding(0, dp(13f).toInt(), 0, dp(10f).toInt())
        })
        box.addView(TextView(this).apply {
            text = rumi
            textSize = 14f
            setTextColor(Color.rgb(91, 105, 96))
            setLineSpacing(dp(2f), 1f)
        })
        box.addView(TextView(this).apply {
            text = meaning
            textSize = 14f
            setTextColor(Color.rgb(48, 66, 58))
            setPadding(0, dp(8f).toInt(), 0, 0)
            setLineSpacing(dp(2f), 1f)
        })
        val params = LinearLayout.LayoutParams(-1, -2)
        params.bottomMargin = dp(10f).toInt()
        body.addView(box, params)
    }
}
