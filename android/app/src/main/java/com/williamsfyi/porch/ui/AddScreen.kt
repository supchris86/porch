package com.williamsfyi.porch.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.williamsfyi.porch.Carriers
import com.williamsfyi.porch.Packages
import com.williamsfyi.porch.Pkg
import kotlinx.coroutines.launch

/**
 * Add a shipment. The carrier fills itself in as you type (from the number's shape), with the other carriers it
 * could be a tap away; a tracking number already on the clipboard is offered at the top; a pasted or shared text
 * (a shipping email, a tracking link) is searched for numbers; the label's barcode can be scanned.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddScreen(initial: String = "", onBack: () -> Unit, onAdded: (Pkg?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val shared = remember(initial) { Carriers.recognize(initial) }
    var number by rememberSaveable { mutableStateOf(shared.firstOrNull()?.number ?: initial.trim().take(44)) }
    var title by rememberSaveable { mutableStateOf("") }
    /** A carrier you picked yourself; until then the detected one is used. */
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val already = Packages.list.value.map { it.number.uppercase() }.toSet()

    // A tracking number on the clipboard (copied from an email or a store's page), offered once.
    var clip by remember { mutableStateOf<Carriers.Found?>(null) }
    LaunchedEffect(Unit) {
        if (initial.isBlank()) clip = readClipboard(ctx)?.let { Carriers.recognize(it).firstOrNull { f -> f.number !in already } }
        runCatching { focus.requestFocus() }
    }

    val candidates = remember(number) { Carriers.candidates(number) }
    val detected = candidates.firstOrNull()
    val carrier = picked?.let { p -> candidates.firstOrNull { it.code == p } } ?: detected
    // Typing a different number forgets a carrier picked for the last one, unless it still fits.
    LaunchedEffect(candidates) { if (picked != null && candidates.none { it.code == picked }) picked = null }
    val sure = carrier != null && Carriers.forNumber(number) == carrier.code

    fun scan() {
        val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_DATA_MATRIX,
            Barcode.FORMAT_PDF417, Barcode.FORMAT_QR_CODE, Barcode.FORMAT_ITF, Barcode.FORMAT_CODE_93).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(ctx, opts).startScan()
            .addOnSuccessListener { b -> number = Carriers.fromBarcode(b.rawValue.orEmpty()); picked = null }
            .addOnFailureListener { error = "The scanner isn't available on this phone. Type the number instead." }
    }

    fun save() {
        val n = number.trim().uppercase().replace(Regex("[\\s-]"), "")
        if (n in already) { error = "That one's already on your list."; return }
        busy = true; error = null
        scope.launch {
            Packages.add(n, title, carrier?.worker)
                .onSuccess { list -> busy = false; onAdded(list.firstOrNull { it.number.equals(n, true) }) }
                .onFailure { busy = false; error = it.message }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Add a shipment") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            // From the clipboard: one tap fills it in.
            AnimatedVisibility(clip != null && number.isBlank(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                clip?.let { c ->
                    Suggestion(Icons.Rounded.ContentPaste, "From your clipboard", c.number, c.carrier) { number = c.number; picked = null; clip = null }
                }
            }
            // A shared text with more than one number: pick which.
            if (shared.size > 1) {
                Text("Found ${shared.size} tracking numbers", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp))
                shared.forEach { f ->
                    Suggestion(Icons.Rounded.AutoAwesome, if (f.number == number) "Selected" else "Tap to use", f.number, f.carrier,
                        selected = f.number == number) { number = f.number; picked = null }
                }
            }

            OutlinedTextField(
                value = number, onValueChange = { number = it.take(44); error = null }, singleLine = true,
                label = { Text("Tracking number") },
                leadingIcon = {
                    AnimatedContent(carrier?.code, transitionSpec = { (scaleIn() + fadeIn()) togetherWith fadeOut() }, label = "carrier") { code ->
                        if (code != null) CarrierBadge(code, 28) else Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                supportingText = {
                    when {
                        carrier == null -> Text("The carrier fills itself in as you type")
                        sure || picked != null -> Text(carrier.name.substringBefore(" ("), color = Color(carrier.color).takeIf { carrier.code != "dhl" && carrier.code != "deutschepost" } ?: MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold)
                        carrier.code == "other" -> Text("17TRACK will work out the carrier")
                        else -> Text("Probably ${carrier.name} · could be others")
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Next),
                trailingIcon = {
                    Row {
                        if (number.isNotEmpty()) IconButton(onClick = { number = ""; picked = null }) { Icon(Icons.Rounded.Clear, "Clear") }
                        IconButton(onClick = { scan() }) { Icon(Icons.Rounded.QrCodeScanner, "Scan the label's barcode", tint = MaterialTheme.colorScheme.primary) }
                    }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            if (candidates.size > 1) TextButton(onClick = { choosing = !choosing }, modifier = Modifier.align(Alignment.End)) {
                Text(if (choosing) "Done" else "Not ${carrier?.name?.substringBefore(" (") ?: "right"}? Change carrier")
            }
            AnimatedVisibility(choosing && candidates.size > 1, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    candidates.forEach { c ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { picked = c.code; choosing = false }.padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CarrierBadge(c.code)
                            Text(c.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 14.dp),
                                fontWeight = if (carrier?.code == c.code) FontWeight.SemiBold else FontWeight.Normal)
                            RadioButton(selected = carrier?.code == c.code, onClick = { picked = c.code; choosing = false })
                        }
                    }
                }
            }
            OutlinedTextField(title, { title = it.take(100) }, singleLine = true, label = { Text("Name (optional)") },
                placeholder = { Text("New boots") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (number.trim().length >= 5 && !busy) save() }))
            if (number.isBlank() && clip == null && shared.isEmpty()) Text(
                "Type, paste or scan a tracking number — or share a shipping email or tracking link to Porch from any app. " +
                    "Porch recognises UPS, USPS, FedEx, DHL, Amazon and international post; 17TRACK follows almost any carrier in the world.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp)) }
            Button(onClick = { save() }, enabled = !busy && number.trim().length >= 5, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp).height(52.dp)) {
                if (busy) LoadingIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary)
                else Text(if (carrier != null && carrier.code != "other") "Track with ${carrier.name}" else "Track")
            }
        }
    }
}

/** A number Porch found for you (on the clipboard, in a shared text), to use with a tap. */
@Composable
private fun Suggestion(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, number: String, carrier: String, selected: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CarrierBadge(carrier)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(number, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Carriers.name(carrier).substringBefore(" ("), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun readClipboard(ctx: Context): String? = runCatching {
    val cm = ctx.getSystemService(ClipboardManager::class.java)
    cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.take(4000)
}.getOrNull()

/** The carrier's short name on a circle in its colour. */
@Composable
fun CarrierBadge(code: String, size: Int = 36) {
    val c = Carriers.get(code)
    val text = when (code) {
        "ups" -> "UPS"; "usps" -> "US"; "fedex" -> "Fx"; "dhl" -> "DHL"; "amazon" -> "a"; "ontrac" -> "OT"; "lasership" -> "LS"
        "royalmail" -> "RM"; "canadapost" -> "CP"; "chinapost" -> "CN"; "cainiao" -> "CN"; "yunexpress" -> "YT"; "auspost" -> "AP"
        "deutschepost" -> "DP"; "postnl" -> "NL"; "dpd" -> "DPD"; "gls" -> "GLS"; else -> "17"
    }
    val yellow = code == "dhl" || code == "deutschepost"
    Box(Modifier.size(size.dp).clip(CircleShape).background(if (code == "other") MaterialTheme.colorScheme.primary else Color(c.color)), contentAlignment = Alignment.Center) {
        Text(text, style = if (size < 32) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            color = if (yellow) Color(0xFFD40511) else Color.White, maxLines = 1)
    }
}
