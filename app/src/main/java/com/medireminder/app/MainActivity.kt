package com.medireminder.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val green = Color.rgb(23, 107, 91)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 44, 28, 28)
            setBackgroundColor(Color.rgb(244, 247, 246))
        }
        val title = TextView(this).apply {
            text = "MEDI-REMINDER AI"
            textSize = 25f
            setTextColor(green)
            gravity = Gravity.CENTER
        }
        val version = TextView(this).apply {
            text = "V2.0  •  Pembantu Kesihatan Peribadi"
            textSize = 14f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 28)
        }
        val status = TextView(this).apply {
            text = "Asas aplikasi baharu berjaya dimulakan.\n\nMod Offline-First\nPangkalan data: Room / SQLite\n\nModul seterusnya: profil pesakit, ubat, temu janji dan peringatan."
            textSize = 17f
            setTextColor(Color.rgb(24, 49, 44))
            setPadding(20, 24, 20, 24)
            setBackgroundColor(Color.WHITE)
        }
        root.addView(title)
        root.addView(version)
        root.addView(status)
        setContentView(root)
    }
}
