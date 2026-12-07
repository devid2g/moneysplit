package com.moneysplit.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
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

    // Sincronizzazione in rete locale solo con l'app visibile (niente servizi in background in 1.0).
    override fun onStart() {
        super.onStart()
        vm.lan.start()
    }

    override fun onStop() {
        vm.lan.stop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /**
     * - link: invito (`#j=`, moneysplit://join), aggiornamento (`#s=`, moneysplit://sync), QR rete (moneysplit://lan);
     * - file `.msync` aperto (VIEW content://) o condiviso verso l'app (SEND).
     */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                if (data.scheme == "content" || data.scheme == "file") vm.importFile(data) else vm.handleLink(data.toString())
            }
            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                when {
                    stream != null -> vm.importFile(stream)
                    !text.isNullOrBlank() -> vm.handleLink(text)
                }
            }
        }
    }
}
