package com.moneysplit.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.moneysplit.app.ui.AppRoot
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.theme.MoneysplitTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MoneysplitTheme {
                AppRoot(vm)
            }
        }
    }
}
