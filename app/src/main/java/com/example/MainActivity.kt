package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.example.domain.enhancer.LunaEnhancerCoordinator
import com.example.ui.LunaApp
import com.example.ui.theme.LunaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LunaTheme {
                LunaApp()
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            LunaEnhancerCoordinator.getInstance(applicationContext).resetOpeningSplashForNextColdStart()
        }
        super.onDestroy()
    }
}
