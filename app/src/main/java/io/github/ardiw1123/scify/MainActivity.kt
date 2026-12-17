package io.github.ardiw1123.scify

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import io.github.ardiw1123.scify.ui.ScifyApp

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (applicationContext as ScifyApplication).container
        setContent {
            ScifyApp(container = container)
        }
    }
}
