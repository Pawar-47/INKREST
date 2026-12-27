package com.inkrest.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.inkrest.app.ui.InkrestApp
import com.inkrest.app.ui.theme.InkrestTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            InkrestTheme {
                InkrestApp()
            }
        }
    }
}
