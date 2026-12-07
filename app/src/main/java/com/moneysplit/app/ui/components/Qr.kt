package com.moneysplit.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR generato sul telefono con ZXing (nessuna rete). */
@Composable
fun QrCodeImage(text: String, size: Dp = 260.dp, description: String = "QR d'invito") {
    val bitmap = remember(text) {
        val px = 720
        val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L)
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, hints)
        val pixels = IntArray(px * px) { i -> if (matrix[i % px, i / px]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        Bitmap.createBitmap(pixels, px, px, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Image(bitmap = bitmap, contentDescription = description, modifier = Modifier.size(size))
}

/** Scanner QR di Google Play Services: nessun permesso fotocamera richiesto all'app. */
@Composable
fun rememberQrScanner(onScanned: (String) -> Unit, onError: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val latestOnScanned by rememberUpdatedState(onScanned)
    val latestOnError by rememberUpdatedState(onError)
    return remember(context) {
        {
            val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue
                    if (raw.isNullOrBlank()) latestOnError("QR vuoto o illeggibile.") else latestOnScanned(raw)
                }
                .addOnFailureListener { e ->
                    latestOnError("Scanner QR non disponibile: ${e.message ?: "aggiorna Google Play Services"}.")
                }
        }
    }
}
