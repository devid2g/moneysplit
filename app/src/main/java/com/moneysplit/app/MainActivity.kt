package com.moneysplit.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import com.moneysplit.app.ui.screens.EventsScreen
import com.moneysplit.app.ui.theme.MoneysplitTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MoneysplitTheme {
                Box(modifier = Modifier.statusBarsPadding()) {
                    EventsScreen()
                }
            }
        }
    }
}
