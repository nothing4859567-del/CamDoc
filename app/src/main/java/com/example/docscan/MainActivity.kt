package com.example.docscan

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            text = "Hello CamDoc"
            textSize = 24f
            gravity = android.view.Gravity.CENTER
        })
    }
}
