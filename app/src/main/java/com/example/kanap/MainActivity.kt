package com.example.kanap

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.kanap.ui.theme.KANAPTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_KANAP)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KANAPTheme { KanapLaunch() } }
    }
}
