package com.williamsfyi.porch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.williamsfyi.porch.Carriers
import com.williamsfyi.porch.Packages
import com.williamsfyi.porch.Pkg
import kotlinx.coroutines.launch

/**
 * Add a shipment: the tracking number (typed, pasted or scanned from the label's barcode), a name if you like,
 * and the carriers it could be, the likeliest picked. It's added to Post's Package Tracking and followed live.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddScreen(onBack: () -> Unit, onAdded: (Pkg?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var number by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var carrier by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val carriers = remember(number) { Carriers.recommend(number) }
    // The likeliest carrier is picked for you until you pick one.
    LaunchedEffect(carriers) { if (carrier == null || carriers.none { it.code == carrier }) carrier = carriers.firstOrNull()?.code }

    fun scan() {
        val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_DATA_MATRIX,
            Barcode.FORMAT_PDF417, Barcode.FORMAT_QR_CODE, Barcode.FORMAT_ITF, Barcode.FORMAT_CODE_93).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(ctx, opts).startScan()
            .addOnSuccessListener { b -> number = cleanScan(b.rawValue.orEmpty()) }
            .addOnFailureListener { error = "The scanner isn't available on this phone. Type the number instead." }
    }

    fun save() {
        busy = true; error = null
        scope.launch {
            val n = number.trim()
            Packages.add(n, title, carrier)
                .onSuccess { list -> busy = false; onAdded(list.firstOrNull { it.number.equals(n.uppercase().replace(" ", ""), true) }) }
                .onFailure { busy = false; error = it.message }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Add a shipment") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            OutlinedTextField(
                value = number, onValueChange = { number = it.take(44); error = null }, singleLine = true,
                label = { Text("Tracking number") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                trailingIcon = {
                    Row {
                        if (number.isNotEmpty()) IconButton(onClick = { number = "" }) { Icon(Icons.Rounded.Clear, "Clear") }
                        IconButton(onClick = { scan() }) { Icon(Icons.Rounded.QrCodeScanner, "Scan the label's barcode", tint = MaterialTheme.colorScheme.primary) }
                    }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            OutlinedTextField(title, { title = it.take(100) }, singleLine = true, label = { Text("Name (optional)") },
                placeholder = { Text("New boots") }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            if (carriers.isNotEmpty()) {
                Text("Recommended carriers", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp, bottom = 4.dp))
                carriers.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { carrier = c.code }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CarrierBadge(c.code)
                        Text(c.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 14.dp),
                            fontWeight = if (carrier == c.code) FontWeight.SemiBold else FontWeight.Normal)
                        RadioButton(selected = carrier == c.code, onClick = { carrier = c.code })
                    }
                }
            } else Text("Paste or scan a tracking number. Porch works out the carrier; 17TRACK follows almost any carrier in the world.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp)) }
            Button(onClick = { save() }, enabled = !busy && number.trim().length >= 5, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp).height(52.dp)) {
                if (busy) LoadingIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary) else Text("Track")
            }
        }
    }
}

/** Barcodes on labels often carry more than the number (USPS's routing prefix "420" + ZIP, for one). */
private fun cleanScan(raw: String): String {
    val s = raw.trim().replace(Regex("[^A-Za-z0-9]"), "")
    // USPS: 420 + 5- or 9-digit ZIP before the 20-22 digit number.
    Regex("^420\\d{5}(\\d{4})?(9[1-5]\\d{20,24})$").find(s)?.let { return it.groupValues[2] }
    // FedEx ground barcodes: the last 12 or 15 digits are the number.
    if (s.length in 32..34 && s.all { it.isDigit() }) return s.takeLast(12)
    return s
}

/** The carrier's initials on a tinted circle. */
@Composable
fun CarrierBadge(code: String) {
    val (bg, text) = when (code) {
        "ups" -> androidx.compose.ui.graphics.Color(0xFF5B3A1B) to "UPS"
        "usps" -> androidx.compose.ui.graphics.Color(0xFF2B4C8C) to "US"
        "fedex" -> androidx.compose.ui.graphics.Color(0xFF4D148C) to "Fx"
        "dhl" -> androidx.compose.ui.graphics.Color(0xFFFFCC00) to "DHL"
        "amazon" -> androidx.compose.ui.graphics.Color(0xFF232F3E) to "a"
        "ontrac", "lasership" -> androidx.compose.ui.graphics.Color(0xFF1A73C8) to "OT"
        else -> MaterialTheme.colorScheme.primary to "17"
    }
    androidx.compose.foundation.layout.Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            color = if (code == "dhl") androidx.compose.ui.graphics.Color(0xFFD40511) else androidx.compose.ui.graphics.Color.White)
    }
}

