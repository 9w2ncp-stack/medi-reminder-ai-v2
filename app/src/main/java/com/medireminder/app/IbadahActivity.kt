package com.medireminder.app

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import android.net.Uri
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

class IbadahActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var zone: Spinner
    private lateinit var status: TextView
    private lateinit var times: LinearLayout
    private val zones = listOf("PRK02" to "Perak: Ipoh / Kampar / Batu Gajah", "PRK03" to "Perak: Taiping / Kuala Kangsar", "PRK05" to "Perak: Manjung / Pangkor", "PRK01" to "Perak: Tapah / Slim River", "PNG01" to "Pulau Pinang", "SGR01" to "Selangor: Gombak / Petaling", "WLY01" to "Kuala Lumpur / Putrajaya")
    private val prefs by lazy { getSharedPreferences("mymedivia_ibadah", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(241,247,244)) }
        val head = TextView(this).apply { text = "☾  MYMEDIVIA IBADAH\nPanduan ibadah harian"; textSize = 22f; setTextColor(Color.WHITE); setPadding(22,24,22,24); setBackgroundColor(Color.rgb(16,60,54)) }
        root.addView(head)
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16,14,16,28) }
        scroll.addView(body); root.addView(scroll, LinearLayout.LayoutParams(-1,0,1f)); setContentView(root)
        label("ZON WAKTU SOLAT")
        zone = Spinner(this).apply { adapter = ArrayAdapter(this@IbadahActivity, android.R.layout.simple_spinner_dropdown_item, zones.map { it.second }); setSelection(zones.indexOfFirst { it.first == prefs.getString("zone","PRK02") }.coerceAtLeast(0)) }
        body.addView(zone)
        status = TextView(this).apply { text = "Pilih zon dan kemas kini data."; setTextColor(Color.DKGRAY); setPadding(0,10,0,10) }; body.addView(status)
        button("KEMAS KINI WAKTU SOLAT") { loadTimes() }
        times = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(times)
        label("KEMUDAHAN IBADAH")
        button("ARAH KIBLAT") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://qiblafinder.withgoogle.com/"))) }
        button("MASJID & SURAU BERDEKATAN") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/masjid+surau+near+me"))) }
        button("JADUAL RASMI JAKIM") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.e-solat.gov.my/"))) }
        label("PERINGATAN IBADAH · ON / OFF")
        listOf("Waktu solat","Imsak","Berbuka puasa","Doa pagi","Doa petang","Doa sebelum tidur","Hari Jumaat").forEachIndexed { i, name ->
            val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(4,8,4,8) }
            row.addView(TextView(this).apply { text=name; textSize=15f; setTextColor(Color.DKGRAY) }, LinearLayout.LayoutParams(0,-2,1f))
            row.addView(Switch(this).apply { isChecked=prefs.getBoolean("reminder_"+i,i<4); setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("reminder_"+i,checked).apply() } })
            body.addView(row)
        }
        label("DOA HARIAN")
        dua("Doa pagi","اللَّهُمَّ بِكَ أَصْبَحْنَا وَبِكَ أَمْسَيْنَا","Allahumma bika asbahna wa bika amsayna.","Ya Allah, dengan izin-Mu kami memasuki waktu pagi dan petang.")
        dua("Doa sebelum tidur","بِاسْمِكَ اللَّهُمَّ أَمُوتُ وَأَحْيَا","Bismika Allahumma amutu wa ahya.","Dengan nama-Mu ya Allah, aku hidup dan aku mati.")
        dua("Doa berbuka puasa","ذَهَبَ الظَّمَأُ وَابْتَلَّتِ الْعُرُوقُ وَثَبَتَ الْأَجْرُ إِنْ شَاءَ اللَّهُ","Zahabaz-zama'u wabtallatil-'uruqu wa thabatal-ajru insya-Allah.","Telah hilang dahaga, telah basah urat-urat dan telah ditetapkan pahala, insya-Allah.")
        button("KEMBALI") { finish() }
    }
    private fun loadTimes() {
        val selected = zones.getOrElse(zone.selectedItemPosition) { zones[0] }
        prefs.edit().putString("zone",selected.first).apply()
        status.text = "Sedang mengemas kini untuk " + selected.second
        thread {
            try {
                val json = JSONObject(URL("https://api.waktusolat.app/v2/solat/"+selected.first).readText())
                val arr = json.optJSONArray("prayerTime") ?: throw Exception("Jadual tidak ditemui")
                val today = SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date())
                var item: JSONObject? = null
                for (i in 0 until arr.length()) { val candidate=arr.getJSONObject(i); if (candidate.optString("date")==today) { item=candidate; break } }
                if (item==null) item=arr.optJSONObject(0)
                val data=item ?: throw Exception("Data kosong")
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
                }
            } catch (e: Exception) { runOnUiThread { status.text="Gagal mendapatkan data. Semak internet dan cuba lagi." } }
        }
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
