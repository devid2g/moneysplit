package com.moneysplit.app

import android.content.Intent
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
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Link d'invito: moneysplit://join?j=… (pagina web) o https://devid2g.github.io/moneysplit/#j=… */
    private fun handleIntent(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_VIEW) return
        val data = intent.dataString ?: return
        vm.handleLink(data)
    }
}
