package com.trainig.measure

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.trainig.measure.ui.MeasureNavHost
import com.trainig.measure.ui.theme.MeasureTheme
import dagger.hilt.android.AndroidEntryPoint

/** Single activity; AppCompat so the per-app language setting works on all supported versions. */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MeasureTheme {
                MeasureNavHost()
            }
        }
    }
}
