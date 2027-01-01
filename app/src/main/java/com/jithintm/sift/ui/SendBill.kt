package com.jithintm.sift.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*
import com.jithintm.sift.extras.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The bill as it will be sent, with the amount and the look of its QR code. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SendBill(model: AppModel, debt: Debt, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = model.prefs
    var upi by remember { mutableStateOf(prefs.upiId) }
    var typed by remember { mutableStateOf(Upi.plain(debt.owed).removeSuffix(".00")) }
    var style by remember { mutableStateOf(QrStyle.of(prefs.qrStyle)) }
    fun use(next: QrStyle) { style = next; prefs.qrStyle = next.toString() }
    // The photo look that was asked for, applied once a photo has been picked.
    var wanted by remember { mutableStateOf(QrFill.ART) }
    // Decided once: the field must not disappear while the ID is still being typed.
    val asking = remember { prefs.upiId.isEmpty() }
    var photos by remember { mutableIntStateOf(0) }
    val id = upi.trim().takeIf { Regex("[A-Za-z0-9._-]{2,}@[A-Za-z][A-Za-z0-9.-]+").matches(it) }.orEmpty()
    val amount = Upi.paise(typed)
    val pay = amount?.let { Payment(id, prefs.payeeName, it, style) }
    // Kept with what it was drawn from, so that a bill still being redrawn cannot be sent as the new one.
    var drawn by remember { mutableStateOf<Pair<Pair<Payment, Int>, com.jithintm.sift.extras.BillImage>?>(null) }
    LaunchedEffect(pay, photos) {
        pay ?: return@LaunchedEffect
        val made = withContext(Dispatchers.Default) { drawBill(context, debt, pay, model.today()) }
        drawn = (pay to photos) to made
    }
    val ready = drawn?.takeIf { pay != null && it.first == pay to photos }?.second
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            if (withContext(Dispatchers.IO) { saveQrPhoto(context, uri) }) { use(style.copy(fill = wanted)); photos++ }
        }
    }
    fun choosePhoto() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    Sheet("Bill for ${debt.person}", "Share", ready != null, {
        ready?.let {
            // Saved only now: while it is being typed, a shorter ID already looks like one.
            if (asking && id.isNotEmpty()) prefs.upiId = id
            context.startActivity(billIntent(context, debt, pay!!, it.bitmap)); close()
        }
    }, close) {
        Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.62f).dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            ready?.let {
                Image(it.bitmap.asImageBitmap(), "Preview of the bill", Modifier.fillMaxWidth().height(300.dp).align(Alignment.CenterHorizontally), contentScale = ContentScale.Fit)
            } ?: Box(Modifier.fillMaxWidth().height(300.dp), Alignment.Center) { if (pay == null) Note("Type an amount to see the bill.") else CircularProgressIndicator() }
            OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Amount to ask for") }, prefix = { Text("₹") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            if (asking) OutlinedTextField(upi, { upi = it },
                Modifier.fillMaxWidth(), label = { Text("Your UPI ID, to add a QR code") }, singleLine = true)
            if (id.isNotEmpty()) {
                Note("Dots")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QrShape.entries.forEach { shape -> Choice(shape.label, style.shape == shape) { use(style.copy(shape = shape)) } }
                }
                Note("Fill")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QrFill.entries.filter { Pro.UNLOCKED || !it.photo }.forEach { fill ->
                        Choice(fill.label, style.fill == fill) {
                            if (fill.photo && qrPhoto(context) == null) { wanted = fill; choosePhoto() } else use(style.copy(fill = fill))
                        }
                    }
                    if (style.fill.photo) Soft("Change photo", { wanted = style.fill; choosePhoto() })
                }
                if (ready?.plain == true) Note("That look could not be scanned reliably, so the plain code is used.")
                if ((amount ?: 0) > Upi.PICTURE_CAP) Note("Some UPI apps limit payments from a saved QR picture to ₹2,000. For more, your friend can type your UPI ID instead.")
            }
        }
    }
}
