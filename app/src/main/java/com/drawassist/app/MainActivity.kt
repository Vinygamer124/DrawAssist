package com.drawassist.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.opencv.android.OpenCVLoader

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val openCvOk = try { OpenCVLoader.initLocal() } catch (t: Throwable) { false }
        setContent {
            DrawAssistTheme { DrawAssistApp(openCvOk = openCvOk) }
        }
    }
}
