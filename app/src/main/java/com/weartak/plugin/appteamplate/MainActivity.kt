package com.weartak.plugin.appteamplate

import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            setText(R.string.launcher_message)
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
        })
    }
}
