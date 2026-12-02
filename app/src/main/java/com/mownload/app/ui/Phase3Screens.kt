package com.mownload.app.ui

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.mownload.app.History
import com.mownload.app.R
import com.mownload.app.share.ShareHttp
import com.mownload.app.share.ShareServer

/** QR code image for [text] (black on white, with a small quiet zone). */
fun qrBitmap(text: String, size: Int = 600): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

// ====================================================================== Send to PC

@Composable
fun SendToPcScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val items by History.items.collectAsState()
    val title = stringResource(R.string.web_title)
    val dl = stringResource(R.string.tab_download)
    val rtl = LocalConfiguration.current.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    // only a private Wi-Fi / hotspot address, never mobile data (security fix #1)
    val ip = remember { ShareServer.lanAddress(ctx) }
    val openWifi = remember { ShareServer.isOpenWifi(ctx) }
    var url by remember { mutableStateOf<String?>(null) }

    // the server runs only while this screen is open, and closes itself after 10 minutes
    DisposableEffect(ip) {
        var server: ShareServer? = null
        if (ip != null) {
            server = ShareServer(ctx, { History.items.value }) { list ->
                ShareHttp.indexHtml(list, server!!.token, title, dl, rtl) { Formatter.formatShortFileSize(ctx, it) }
            }
            val port = server.start(ip)
            url = "http://${ip.hostAddress}:$port/${server.token}/"
        }
        onDispose { server?.stop() }
    }
    LaunchedEffect(url) {
        if (url != null) { kotlinx.coroutines.delay(10 * 60_000L); onClose() }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.send_title), fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        Spacer(Modifier.height(8.dp))
        if (url == null) {
            Text(stringResource(R.string.send_no_wifi), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(stringResource(R.string.send_steps), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (openWifi) Text("⚠ " + stringResource(R.string.send_open_wifi), color = Coral, fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(R.string.send_security_note), color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(16.dp))
            val qr = remember(url) { qrBitmap(url!!) }
            Image(qr.asImageBitmap(), null, Modifier.size(260.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(8.dp))
            Spacer(Modifier.height(12.dp))
            SelectionContainer { Text(url!!, fontFamily = FontFamily.Monospace, fontSize = 15.sp, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.send_running, items.size), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onClose, colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                Text(stringResource(R.string.send_stop))
            }
        }
    }
}

// ====================================================================== PIN dialog (Kids-safe mode)

/**
 * Asks for a 4-digit PIN. [confirm] = ask twice (when creating one).
 * [onDone] says if the PIN was accepted, wrong, or locked out after too many wrong tries (security fix #9).
 */
@Composable
fun PinDialog(title: String, confirm: Boolean, onDismiss: () -> Unit, onDone: (String) -> com.mownload.app.PinResult) {
    var pin by remember { mutableStateOf("") }
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val wrong = stringResource(R.string.kids_wrong_pin)
    val lockedTpl = stringResource(R.string.kids_locked_out, 999_999)
    val mismatch = stringResource(R.string.kids_pin_mismatch)
    val again = stringResource(R.string.kids_confirm_pin)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (first != null) again else title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = pin, onValueChange = { v -> if (v.length <= 4 && v.all { it.isDigit() }) pin = v },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center, letterSpacing = 12.sp),
                    modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = Coral) }
            }
        },
        confirmButton = {
            TextButton(enabled = pin.length == 4, onClick = {
                when {
                    confirm && first == null -> { first = pin; pin = ""; error = null }
                    confirm && first != pin -> { first = null; pin = ""; error = mismatch }
                    else -> when (val r = onDone(pin)) {
                        com.mownload.app.PinResult.Ok -> {}
                        com.mownload.app.PinResult.Wrong -> { pin = ""; error = wrong }
                        is com.mownload.app.PinResult.LockedOut -> { pin = ""; error = lockedTpl.replace("999999", r.seconds.toString()) }
                    }
                }
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
