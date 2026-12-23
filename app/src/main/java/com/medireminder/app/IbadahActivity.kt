package com.medireminder.app

import android.app.Activity
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.GeomagneticField
import android.view.View
import android.content.Intent
import android.graphics.Color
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

class IbadahActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var zone: Spinner
    private lateinit var status: TextView
    private lateinit var times: LinearLayout
    private var zones = listOf("PRK02" to "Perak: Ipoh / Kampar / Batu Gajah", "PRK03" to "Perak: Taiping / Kuala Kangsar", "PRK05" to "Perak: Manjung / Pangkor", "PRK01" to "Perak: Tapah / Slim River", "PNG01" to "Pulau Pinang", "SGR01" to "Selangor: Gombak / Petaling", "WLY01" to "Kuala Lumpur / Putrajaya")
    private var latestPrayerData: JSONObject? = null
    private lateinit var zoneAdapter: ArrayAdapter<String>
    private val prefs by lazy { getSharedPreferences("mymedivia_ibadah", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 741) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(241,247,244)) }
        val head = TextView(this).apply { text = "☾  MYMEDIVIA IBADAH\nPanduan ibadah harian"; textSize = 22f; setTextColor(Color.WHITE); setPadding(22,24,22,24); setBackgroundColor(Color.rgb(16,60,54)) }
        root.addView(head)
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16,14,16,28) }
        scroll.addView(body); root.addView(scroll, LinearLayout.LayoutParams(-1,0,1f)); setContentView(root)
        label("ZON WAKTU SOLAT")
        zoneAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, zones.map { it.first + " — " + it.second })
        zone = Spinner(this).apply { adapter = zoneAdapter; setSelection(zones.indexOfFirst { it.first == prefs.getString("zone","PRK02") }.coerceAtLeast(0)) }
        body.addView(zone)
        button("AUTO DETECT LOKASI & ZON") { detectPrayerZone() }
        status = TextView(this).apply { text = "Pilih zon dan kemas kini data."; setTextColor(Color.DKGRAY); setPadding(0,10,0,10) }; body.addView(status)
        loadAllZones()
        button("KEMAS KINI WAKTU SOLAT") { loadTimes() }
        times = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(times)
        label("KEMUDAHAN IBADAH")
        button("ARAH KIBLAT · KOMPAS") {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 742) else showCompass()
        }
        button("MASJID & SURAU BERDEKATAN") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/masjid+surau+near+me"))) }
        button("JADUAL RASMI JAKIM") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.e-solat.gov.my/"))) }
        label("PERINGATAN IBADAH · ON / OFF")
        listOf("Waktu solat","Imsak","Berbuka puasa","Doa pagi · 07:00","Doa petang · 18:00","Doa sebelum tidur · 21:00","Peringatan Jumaat · 08:00").forEachIndexed { i, name ->
            val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(4,8,4,8) }
            row.addView(TextView(this).apply { text=name; textSize=15f; setTextColor(Color.DKGRAY) }, LinearLayout.LayoutParams(0,-2,1f))
            row.addView(Switch(this).apply { isChecked=prefs.getBoolean("reminder_"+i,i<4); setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("reminder_"+i,checked).apply(); updatePrayerAlarms() } })
            body.addView(row)
        }
        label("DOA HARIAN")
        dua("Doa pagi","اللَّهُمَّ بِكَ أَصْبَحْنَا وَبِكَ أَمْسَيْنَا","Allahumma bika asbahna wa bika amsayna.","Ya Allah, dengan izin-Mu kami memasuki waktu pagi dan petang.")
        dua("Doa sebelum tidur","بِاسْمِكَ اللَّهُمَّ أَمُوتُ وَأَحْيَا","Bismika Allahumma amutu wa ahya.","Dengan nama-Mu ya Allah, aku hidup dan aku mati.")
        dua("Doa berbuka puasa","ذَهَبَ الظَّمَأُ وَابْتَلَّتِ الْعُرُوقُ وَثَبَتَ الْأَجْرُ إِنْ شَاءَ اللَّهُ","Zahabaz-zama'u wabtallatil-'uruqu wa thabatal-ajru insya-Allah.","Telah hilang dahaga, telah basah urat-urat dan telah ditetapkan pahala, insya-Allah.")
        button("KEMBALI") { finish() }
    }

    private fun detectPrayerZone() {
        val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (permissions.none { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(permissions, 743)
            status.text = "Benarkan akses lokasi untuk mengesan zon waktu solat."
            return
        }
        status.text = "Mengesan lokasi telefon…"
        thread {
            try {
                val manager = getSystemService(LOCATION_SERVICE) as LocationManager
                @Suppress("MissingPermission")
                val location = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                    .mapNotNull { provider ->
                        try { if (manager.isProviderEnabled(provider)) manager.getLastKnownLocation(provider) else null }
                        catch (_: SecurityException) { null }
                    }
                    .maxByOrNull { it.time }
                    ?: throw IOException("Lokasi belum tersedia. Hidupkan GPS dan cuba lagi.")
                if (!Geocoder.isPresent()) throw IOException("Perkhidmatan alamat tidak tersedia pada telefon.")
                val geocoder = Geocoder(this, Locale("ms", "MY"))
                @Suppress("DEPRECATION")
                val address = geocoder.getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
                    ?: throw IOException("Kawasan lokasi tidak dapat dikenal pasti.")
                val locality = listOfNotNull(address.subAdminArea, address.locality, address.subLocality, address.adminArea)
                    .joinToString(" ").lowercase(Locale.ROOT)
                val state = (address.adminArea ?: "").lowercase(Locale.ROOT)
                val matched = zones.firstOrNull { (_, label) ->
                    val normalized = label.lowercase(Locale.ROOT)
                    val districtTokens = normalized.substringAfter(": ", normalized).split("/", ",").map { it.trim() }
                    districtTokens.any { token -> token.length > 3 && locality.contains(token) }
                } ?: if (state.contains("perak")) {
                    val perakCode = when {
                        locality.contains("tapah") || locality.contains("bidur") || locality.contains("bidor") || locality.contains("slim") -> "PRK01"
                        locality.contains("ipoh") || locality.contains("kampar") || locality.contains("batu gajah") -> "PRK02"
                        locality.contains("taiping") || locality.contains("kuala kangsar") -> "PRK03"
                        locality.contains("manjung") || locality.contains("pangkor") -> "PRK05"
                        else -> null
                    }
                    zones.firstOrNull { it.first == perakCode }
                } else null
                runOnUiThread {
                    if (matched != null) {
                        zone.setSelection(zones.indexOfFirst { it.first == matched.first }.coerceAtLeast(0))
                        prefs.edit().putString("zone", matched.first).apply()
                        status.text = "Lokasi dikesan: " + (address.locality ?: address.subAdminArea ?: address.adminArea) +
                            ". Zon dicadangkan: " + matched.first + " — " + matched.second +
                            ". Sahkan pilihan sebelum kemas kini waktu solat."
                    } else {
                        status.text = "Lokasi dikesan tetapi zon JAKIM tidak dapat dipastikan secara tepat. Sila pilih zon secara manual."
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Auto detect gagal: " + (e.message ?: "Lokasi tidak tersedia") + ". Sila pilih zon secara manual." }
            }
        }
    }

    private fun loadAllZones() {
        status.text = "Memuatkan semua zon waktu solat Malaysia…"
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
                    status.text = "Senarai lengkap zon Malaysia dimuatkan: " + zones.size + " zon. Pilih zon anda dan kemas kini."
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Tidak dapat memuatkan senarai zon. Semak internet. Butiran: " + (e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private fun loadTimes() {
        val selected = zones.getOrElse(zone.selectedItemPosition) { zones.firstOrNull { it.first == "PRK02" } ?: zones[0] }
        prefs.edit().putString("zone",selected.first).apply()
        status.text = "Sedang mengemas kini untuk " + selected.second
        thread {
            try {
                
                val connection = (URL("https://api.waktusolat.app/v2/solat/" + selected.first).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 12000; readTimeout = 15000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "MYMEDIVIA/2.2.2")
                }
                val responseCode = connection.responseCode
                if (responseCode !in 200..299) throw IOException("Pelayan waktu solat membalas HTTP " + responseCode)
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val json = JSONObject(responseText)
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val arr = json.optJSONArray("prayers") ?: json.optJSONArray("prayerTime")
                    ?: throw IOException("Respons API tiada senarai prayers/prayerTime")
                var item: JSONObject? = null
                for (i in 0 until arr.length()) {
                    val candidate = arr.optJSONObject(i) ?: continue
                    val dateValue = candidate.optString("date", candidate.optString("gregorian", ""))
                    if (dateValue.startsWith(today)) { item = candidate; break }
                }
                if (item == null) item = arr.optJSONObject(0)
                val data = item ?: throw IOException("Jadual kosong untuk zon " + selected.first)
                latestPrayerData=data
                val labels=listOf("imsak" to "Imsak","fajr" to "Subuh","syuruk" to "Syuruk","dhuhr" to "Zohor","asr" to "Asar","maghrib" to "Maghrib / Berbuka","isha" to "Isyak")
                runOnUiThread {
                    times.removeAllViews()
                    labels.forEach { pair ->
                        val raw=data.optString(pair.first)
                        if (raw.isNotBlank() && raw!="null") {
                            val value=if(raw.matches(Regex("[0-9]{10,}"))) SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date(raw.toLong()*1000)) else raw
                            val line=TextView(this).apply { text=pair.second+"     "+value; textSize=16f; setTextColor(Color.rgb(20,75,58)); setPadding(15,13,15,13); setBackgroundColor(Color.WHITE) }
                            val lp=LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=4; times.addView(line,lp)
                        }
                    }
                    status.text="Data waktu solat dikemas kini: "+today+" · "+selected.first
                    updatePrayerAlarms()
                }
            
            } catch (e: java.net.UnknownHostException) {
                runOnUiThread { status.text = "Tiada sambungan internet. Hidupkan Wi-Fi/data mudah alih dan cuba lagi." }
            } catch (e: java.net.SocketTimeoutException) {
                runOnUiThread { status.text = "Sambungan ke pelayan mengambil masa terlalu lama. Cuba lagi sebentar." }
            } catch (e: IOException) {
                runOnUiThread { status.text = "Gagal mengambil data waktu solat: " + (e.message ?: "ralat rangkaian") }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Data waktu solat tidak dapat dibaca: " + (e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private fun prayerHourMinute(data: JSONObject, key: String): Pair<Int, Int>? {
        val raw = data.optString(key)
        val epoch = raw.toLongOrNull()
        if (epoch != null) {
            val calendar = Calendar.getInstance().apply { timeInMillis = epoch * 1000L }
            return calendar.get(Calendar.HOUR_OF_DAY) to calendar.get(Calendar.MINUTE)
        }
        val parts = raw.split(":")
        if (parts.size < 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].take(2).toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 742 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) showCompass()\n        if (requestCode == 743 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) detectPrayerZone()
    }

    private fun showCompass() {
        val manager=getSystemService(SENSOR_SERVICE) as SensorManager
        val sensor=manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if(sensor==null) { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://qiblafinder.withgoogle.com/"))); return }
        val kaabaLat=Math.toRadians(21.4225); val kaabaLon=Math.toRadians(39.8262)
        val loc = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
        val hasFine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val here = try {
            (if (hasFine) loc.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER) else null)
                ?: if (hasFine || hasCoarse) loc.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER) else null
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
        if (here == null) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://qiblafinder.withgoogle.com/"))); return }
        val lat = Math.toRadians(here.latitude)
        val dlon = kaabaLon - Math.toRadians(here.longitude)
        val qibla = (Math.toDegrees(kotlin.math.atan2(
            kotlin.math.sin(dlon),
            kotlin.math.cos(lat) * kotlin.math.tan(kaabaLat) - kotlin.math.sin(lat) * kotlin.math.cos(dlon)
        )) + 360) % 360
        val declination = GeomagneticField(
            here.latitude.toFloat(), here.longitude.toFloat(),
            here.altitude.toFloat(), System.currentTimeMillis()
        ).declination.toDouble()
        val reading=TextView(this).apply { text="Halakan bahagian atas telefon ke arah kiblat.\n\nArah kiblat: %.1f°".format(qibla); textSize=19f; gravity=Gravity.CENTER; setPadding(28,36,28,36) }
        val dialog=android.app.AlertDialog.Builder(this).setTitle("Kompas Kiblat").setView(reading).setPositiveButton("Tutup",null).create()
        val listener=object:SensorEventListener {
            override fun onAccuracyChanged(s:Sensor?,accuracy:Int) {}
            override fun onSensorChanged(event:SensorEvent) {
                val rotation=FloatArray(9); val orientation=FloatArray(3)
                SensorManager.getRotationMatrixFromVector(rotation,event.values); SensorManager.getOrientation(rotation,orientation)
                val magneticHeading = (Math.toDegrees(orientation[0].toDouble()) + 360) % 360
                val trueHeading = (magneticHeading + declination + 360) % 360
                val relative = (qibla - trueHeading + 360) % 360
                reading.text = "Arah kiblat: %.1f° dari utara benar\n\nPusing telefon sehingga arah penunjuk sejajar dengan %.1f°.".format(qibla, relative) + "\n\nArah mengambil kira deklinasi magnet setempat. Kompas mungkin perlu dikalibrasi."
            }
        }
        dialog.setOnDismissListener { manager.unregisterListener(listener) }
        dialog.show()
        manager.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_UI)
    }

    private fun label(text:String) { body.addView(TextView(this).apply { this.text=text; textSize=13f; setTypeface(null,1); setTextColor(Color.rgb(20,65,55)); setPadding(2,18,2,9) }) }
    private fun button(text:String, action:()->Unit) { val b=TextView(this).apply { this.text=text; gravity=Gravity.CENTER; textSize=15f; setTypeface(null,1); setTextColor(Color.WHITE); setPadding(14,16,14,16); setBackgroundColor(Color.rgb(18,105,83)); setOnClickListener { action() } }; val p=LinearLayout.LayoutParams(-1,-2); p.bottomMargin=8; body.addView(b,p) }
    private fun dua(title:String,arabic:String,rumi:String,meaning:String) {
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(14,13,14,13); setBackgroundColor(Color.WHITE) }
        box.addView(TextView(this).apply { text=title; textSize=16f; setTypeface(null,1); setTextColor(Color.rgb(20,65,55)) })
        box.addView(TextView(this).apply { text=arabic; textSize=22f; gravity=Gravity.RIGHT; setTextColor(Color.BLACK); setPadding(0,10,0,8) })
        box.addView(TextView(this).apply { text=rumi; textSize=14f; setTextColor(Color.DKGRAY) })
        box.addView(TextView(this).apply { text=meaning; textSize=14f; setTextColor(Color.DKGRAY); setPadding(0,5,0,0) })
        val p=LinearLayout.LayoutParams(-1,-2); p.bottomMargin=8; body.addView(box,p)
    }
}
