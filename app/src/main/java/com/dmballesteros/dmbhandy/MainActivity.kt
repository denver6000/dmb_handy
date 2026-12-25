package com.dmballesteros.dmbhandy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.dmballesteros.dmbhandy.navigation.AppNavHost
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DMBHandyTheme {
                AppNavHost()
            }
        }
    }
}
