package com.williamsfyi.porch

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.williamsfyi.porch.ui.AccountScreen
import com.williamsfyi.porch.ui.AddScreen
import com.williamsfyi.porch.ui.DetailScreen
import com.williamsfyi.porch.ui.PorchTheme
import com.williamsfyi.porch.ui.ShipmentsScreen
import com.williamsfyi.porch.ui.SignInScreen
import com.williamsfyi.porch.ui.SyncedDialog

/** Where you are: the two tabs, and the pages opened over them. */
sealed interface Page {
    data object Shipments : Page
    data object Account : Page
    data object Past : Page
    data object Add : Page
    data class Detail(val id: String) : Page
}

class MainActivity : ComponentActivity() {
    private val stack = mutableStateListOf<Page>(Page.Shipments)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        open(intent)
        setContent {
            PorchTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    val account by Accounts.account.collectAsState()
                    var synced by remember { mutableStateOf<Int?>(null) }
                    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                    if (account == null) {
                        SignInScreen(onSignedIn = {
                            Packages.schedule(applicationContext)
                            if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                            synced = -1
                        })
                    } else Home()
                    // Just signed in: fetch the list, then say how many came over (AfterShip's "records synced").
                    LaunchedEffect(synced) {
                        if (synced == -1) synced = Packages.refresh().getOrNull()?.count { !it.archived } ?: 0
                    }
                    synced?.takeIf { it >= 0 }?.let { n -> SyncedDialog(n) { synced = null } }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    /** A notification opens its package. */
    private fun open(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_PACKAGE) ?: return
        stack.clear(); stack.add(Page.Shipments); stack.add(Page.Detail(id))
    }

    @androidx.compose.runtime.Composable
    private fun Home() {
        val snackbar = remember { SnackbarHostState() }
        val top = stack.last()
        val tab = stack.first()
        fun push(p: Page) { stack.add(p) }
        fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
        BackHandler(enabled = stack.size > 1) { pop() }
        val showTabs = top == Page.Shipments || top == Page.Account
        Scaffold(
            bottomBar = {
                if (showTabs) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    listOf(
                        Triple(Page.Shipments, "Shipments", Icons.Rounded.Inventory2 to Icons.Outlined.Inventory2),
                        Triple(Page.Account, "Account", Icons.Rounded.AccountCircle to Icons.Outlined.AccountCircle),
                    ).forEach { (page, label, icons) ->
                        NavigationBarItem(
                            selected = tab == page, onClick = { stack.clear(); stack.add(page) },
                            icon = { Icon(if (tab == page) icons.first else icons.second, null) }, label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(bottom = if (showTabs) pad.calculateBottomPadding() else androidx.compose.ui.unit.Dp(0f))) {
                AnimatedContent(top, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "page") { page ->
                    when (page) {
                        Page.Shipments -> ShipmentsScreen(past = false, onOpen = { push(Page.Detail(it.id)) }, onAdd = { push(Page.Add) }, onPast = { push(Page.Past) }, onBack = { pop() }, snackbar = snackbar)
                        Page.Past -> ShipmentsScreen(past = true, onOpen = { push(Page.Detail(it.id)) }, onAdd = {}, onPast = {}, onBack = { pop() }, snackbar = snackbar)
                        Page.Account -> AccountScreen(snackbar)
                        Page.Add -> AddScreen(onBack = { pop() }, onAdded = { p -> pop(); if (p != null) push(Page.Detail(p.id)) })
                        is Page.Detail -> DetailScreen(page.id, onBack = { pop() }, snackbar = snackbar)
                    }
                }
            }
        }
    }

    companion object { const val EXTRA_PACKAGE = "package" }
}
