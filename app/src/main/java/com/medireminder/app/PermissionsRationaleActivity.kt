package com.medireminder.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color

class PermissionsRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val message = "MYMEDIVIA membaca data kesihatan yang anda pilih daripada Health Connect untuk memaparkan aktiviti seperti langkah, denyutan jantung, oksigen darah, kalori, jarak dan tidur. Data hanya dibaca selepas kebenaran anda diberikan. Anda boleh menarik balik kebenaran pada bila-bila masa melalui tetapan Health Connect."
        val content = TextView(this).apply {
            text = message
            textSize = 18f
            setTextColor(Color.rgb(28, 55, 48))
            setPadding(48, 48, 48, 48)
            gravity = Gravity.CENTER_VERTICAL
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            addView(content, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        setContentView(root)
    }
}
