package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.PartGuardApp
import com.example.ui.theme.PartGuardTheme
import com.example.viewmodel.PartGuardViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: PartGuardViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            DisposableEffect(uiState.isDarkTheme) {
                val barStyle = if (uiState.isDarkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose { }
            }

            PartGuardTheme(darkTheme = uiState.isDarkTheme) {
                PartGuardApp(
                    uiState = uiState,
                    viewModel = viewModel,
                )
            }
        }
    }
}
