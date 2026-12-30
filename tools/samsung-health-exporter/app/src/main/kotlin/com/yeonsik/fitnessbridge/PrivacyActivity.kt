package com.yeonsik.fitnessbridge

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

class PrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this).apply {
            textSize = 18f
            setPadding(48, 96, 48, 64)
            setText(R.string.privacy_body)
        }
        setContentView(ScrollView(this).apply { addView(text) })
    }
}
