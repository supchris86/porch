package com.williamsfyi.porch.ui

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.williamsfyi.porch.Accounts
import com.williamsfyi.porch.Alerts
import com.williamsfyi.porch.BuildConfigLite
import com.williamsfyi.porch.Packages
import com.williamsfyi.porch.SignInException
import kotlinx.coroutines.launch

/** Account: who's signed in, syncing with Post, notifications, signing out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(snackbar: SnackbarHostState) {
    val account by Accounts.account.collectAsState()
    val syncedAt by Packages.syncedAt.collectAsState()
    val syncing by Packages.syncing.collectAsState()
    val alerts by Packages.alerts.collectAsState()
    val list by Packages.list.collectAsState()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    Scaffold(topBar = { CenterAlignedTopAppBar(title = { Text("Account", fontWeight = FontWeight.SemiBold) }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(60.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Text(account?.email?.firstOrNull()?.uppercase() ?: "P", color = MaterialTheme.colorScheme.onPrimary, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.padding(start = 16.dp)) {
                    Text(account?.email ?: "", style = MaterialTheme.typography.titleMedium)
                    Text("Post · ${account?.host ?: ""}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ListItem(
                headlineContent = { Text("Synced with Post Packages") },
                supportingContent = {
                    Text(
                        (if (syncedAt == 0L) "Not synced yet" else "Last synced " + DateUtils.getRelativeTimeSpanString(syncedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)) +
                            " · ${list.count { !it.archived }} shipments · the same list as Post on the web, Windows and Porch on Pebble",
                    )
                },
                leadingContent = { Icon(Icons.Rounded.Sync, null, tint = MaterialTheme.colorScheme.primary) },
                trailingContent = {
                    FilledTonalButton(enabled = !syncing, onClick = { scope.launch { Packages.refresh().onFailure { snackbar.showSnackbar(it.message ?: "Couldn't sync") } } }) {
                        Text(if (syncing) "Syncing…" else "Sync now")
                    }
                },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Notify me when a package…", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
            listOf(
                Triple("Is found in a shipping email", alerts.found) { v: Boolean -> alerts.copy(found = v) },
                Triple("Is out for delivery", alerts.outForDelivery) { v: Boolean -> alerts.copy(outForDelivery = v) },
                Triple("Is delivered", alerts.delivered) { v: Boolean -> alerts.copy(delivered = v) },
                Triple("Has a problem or is delayed", alerts.delayed) { v: Boolean -> alerts.copy(delayed = v) },
            ).forEach { (label, on, change) ->
                ListItem(headlineContent = { Text(label) }, trailingContent = { Switch(checked = on, onCheckedChange = { Packages.setAlerts(change(it)) }) })
            }
            ListItem(
                headlineContent = { Text("Quiet hours") },
                supportingContent = {
                    if (alerts.quiet) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("From ")
                        HourPicker(alerts.quietFrom) { Packages.setAlerts(alerts.copy(quietFrom = it)) }
                        Text(" to ")
                        HourPicker(alerts.quietTo) { Packages.setAlerts(alerts.copy(quietTo = it)) }
                    } else Text("Notifications come any time")
                },
                trailingContent = { Switch(checked = alerts.quiet, onCheckedChange = { Packages.setAlerts(alerts.copy(quiet = it)) }) },
            )
            if (alerts.quiet) Text("Updates overnight wait and arrive together when quiet hours end.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ListItem(
                headlineContent = { Text("About Porch") },
                supportingContent = { Text("Version ${BuildConfigLite.version(LocalContext.current)} · packages from Post's Package Tracking, live status from 17TRACK, maps © OpenStreetMap contributors") },
            )
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.padding(20.dp)) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text("Sign out")
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, title = { Text("Sign out of Porch?") },
        text = { Text("Your packages stay in Post. Porch's device key is removed from your Post account.") },
        confirmButton = { TextButton(onClick = { confirm = false; scope.launch { Accounts.signOut() } }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

/** An hour ("10 PM") that opens a menu of hours. */
@Composable
private fun HourPicker(hour: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun label(h: Int) = when { h == 0 -> "12 AM"; h < 12 -> "$h AM"; h == 12 -> "12 PM"; else -> "${h - 12} PM" }
    Box {
        Text(label(hour), color = MaterialTheme.colorScheme.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            modifier = Modifier.clickable { open = true }.padding(vertical = 4.dp))
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (0..23).forEach { h -> androidx.compose.material3.DropdownMenuItem(text = { Text(label(h)) }, onClick = { open = false; onPick(h) }) }
        }
    }
}

/** Signing in: Continue with Post, Sign in with Mailflare (browser), or email and password. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SignInScreen(onSignedIn: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val postReady by produceState(false) { value = Accounts.postSignedIn() }
    val incoming by Accounts.incoming.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var passwordWay by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(Accounts.DEFAULT_HOST) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var needsCode by remember { mutableStateOf(false) }

    fun attempt(block: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            try { block(); onSignedIn() }
            catch (e: SignInException) { error = e.message; needsCode = needsCode || e.needsCode }
            finally { busy = false }
        }
    }
    // Back from the browser with a code.
    LaunchedEffect(incoming) {
        val uri = incoming ?: return@LaunchedEffect
        Accounts.incoming.value = null
        attempt { Accounts.finishBrowser(uri) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Box(Modifier.size(150.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            BigBox("delivered", 100.dp)
        }
        Text("Porch", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp))
        Text("Every package from your Post, tracked live, in one place", style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 32.dp))
        if (postReady) Button(onClick = { attempt { Accounts.viaPost() } }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("Continue with Post") }
        val browser = { error = null; Accounts.beginBrowser(ctx, host.trim().ifEmpty { Accounts.DEFAULT_HOST }) }
        if (postReady) OutlinedButtonWide("Sign in with Mailflare", !busy, browser) else FilledButtonWide("Sign in with Mailflare", !busy, browser)
        TextButton(onClick = { passwordWay = !passwordWay }, modifier = Modifier.padding(top = 4.dp)) { Text(if (passwordWay) "Hide email and password" else "Use email and password") }
        AnimatedVisibility(passwordWay) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(email, { email = it }, label = { Text("Post email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (needsCode) OutlinedTextField(code, { code = it.filter { c -> c.isDigit() }.take(8) }, label = { Text("6-digit code") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                OutlinedTextField(host, { host = it.trim() }, label = { Text("Server") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Your password goes only to this server and isn't kept; Porch keeps a device key you can remove in Post.") })
                Button(enabled = !busy && email.isNotBlank() && (password.isNotBlank() || needsCode), modifier = Modifier.fillMaxWidth().height(52.dp), onClick = {
                    attempt { if (needsCode && code.length >= 6) Accounts.withCode(host, email, code) else Accounts.withPassword(host, email, password) }
                }) { Text(if (needsCode) "Verify" else "Sign in") }
            }
        }
        if (busy) LoadingIndicator(Modifier.padding(top = 20.dp).size(40.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp)) }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun FilledButtonWide(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text(label) }
}

@Composable
private fun OutlinedButtonWide(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(54.dp)) { Text(label) }
}

/** After signing in, like AfterShip's: how many shipments came over from Post. */
@Composable
fun SyncedDialog(count: Int, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        icon = { BoxFace("out_for_delivery", 64.dp) },
        title = { Text("Shipment records synced!", textAlign = TextAlign.Center) },
        text = { Text(if (count == 0) "You're all set. Packages from your shipping emails in Post will show up here." else "$count shipment${if (count == 1) " was" else "s were"} synced from your Post account.", textAlign = TextAlign.Center) },
        confirmButton = { Button(onClick = onDone, colors = ButtonDefaults.buttonColors()) { Text("GOT IT") } },
    )
}
