package com.williamsfyi.porch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.williamsfyi.porch.Packages
import com.williamsfyi.porch.Pkg
import com.williamsfyi.porch.statusLine
import kotlinx.coroutines.launch

private enum class ShipTab(val label: String) { All("All"), Shipping("Shipping"), ToShip("To be shipped"), Delivered("Delivered") }

/**
 * Shipments: tabs for All / Shipping / To be shipped / Delivered, grouped sections, each package with its box,
 * name, store and carrier, and a coloured status line; past (archived) shipments at the bottom; a round + to add.
 * [past] shows the archived ones instead.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShipmentsScreen(past: Boolean, onOpen: (Pkg) -> Unit, onAdd: () -> Unit, onPast: () -> Unit, onBack: () -> Unit, snackbar: SnackbarHostState) {
    val all by Packages.list.collectAsState()
    val unseen by Packages.unseen.collectAsState()
    val syncing by Packages.syncing.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(ShipTab.All) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    fun refresh() = scope.launch {
        Packages.refresh().onFailure { snackbar.showSnackbar(it.message ?: "Couldn't refresh") }
    }
    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(searching) { if (searching) runCatching { focus.requestFocus() } }

    val q = query.trim().lowercase()
    val pool = all.filter { it.archived == past }.filter { p ->
        q.isEmpty() || listOf(p.title, p.number, p.store, p.carrierName).any { it.lowercase().contains(q) }
    }
    val shown = when (tab) {
        ShipTab.All -> pool
        ShipTab.Shipping -> pool.filter { it.shipping }
        ShipTab.ToShip -> pool.filter { it.toBeShipped }
        ShipTab.Delivered -> pool.filter { it.delivered }
    }
    // Arriving today first, then by the newest scan.
    val sorted = shown.sortedWith(compareByDescending<Pkg> { it.arrivingToday }.thenByDescending { it.updated })
    val pastCount = all.count { it.archived }

    Scaffold(
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    title = {
                        if (searching) TextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            placeholder = { Text("Search shipments") },
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        ) else Text(if (past) "Past shipments" else "Shipments", fontWeight = FontWeight.SemiBold)
                    },
                    navigationIcon = {
                        if (past) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    },
                    actions = {
                        IconButton(onClick = { if (searching) { searching = false; query = "" } else searching = true }) {
                            Icon(if (searching) Icons.Rounded.Clear else Icons.Rounded.Search, if (searching) "Close search" else "Search", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
                PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
                    ShipTab.entries.forEach { t ->
                        Tab(selected = tab == t, onClick = { tab = t },
                            text = { Text(t.label, maxLines = 1, fontWeight = if (tab == t) FontWeight.SemiBold else FontWeight.Normal) },
                            selectedContentColor = MaterialTheme.colorScheme.primary, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        floatingActionButton = {
            if (!past) FloatingActionButton(onClick = onAdd, shape = CircleShape, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(64.dp)) { Icon(Icons.Rounded.Add, "Add a shipment", Modifier.size(32.dp)) }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        PullToRefreshBox(isRefreshing = syncing, onRefresh = { refresh() }, modifier = Modifier.fillMaxSize().padding(pad)) {
            if (sorted.isEmpty()) {
                EmptyShipments(past = past, searching = q.isNotEmpty(), tab = tab.label, onPast = if (!past && pastCount > 0) onPast else null)
                return@PullToRefreshBox
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 112.dp)) {
                if (tab == ShipTab.All) {
                    val groups = listOf(
                        "Shipping" to sorted.filter { it.shipping },
                        "To be shipped" to sorted.filter { it.toBeShipped },
                        "Delivered" to sorted.filter { it.delivered },
                    )
                    groups.forEach { (name, list) ->
                        if (list.isEmpty()) return@forEach
                        item(key = "h-$name") { SectionHeader(name) }
                        items(list, key = { it.id }) { p -> ShipmentRow(p, p.id in unseen) { onOpen(p) } }
                    }
                } else items(sorted, key = { it.id }) { p -> ShipmentRow(p, p.id in unseen) { onOpen(p) } }
                if (!past && pastCount > 0) item(key = "past") {
                    Row(Modifier.fillMaxWidth().clickable(onClick = onPast).padding(vertical = 28.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text("View past shipment(s)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 20.dp, vertical = 10.dp))
}

/**
 * One package: its box (with a dot when it changed since you looked), name, store · carrier, the status line,
 * the day counter, and the last two scans when it needs attention. A package that just changed glows briefly.
 */
@Composable
fun ShipmentRow(p: Pkg, unseen: Boolean, onClick: () -> Unit) {
    val glow = remember { androidx.compose.animation.core.Animatable(if (unseen) 1f else 0f) }
    LaunchedEffect(unseen, p.status) {
        if (unseen) { glow.snapTo(1f); glow.animateTo(0f, androidx.compose.animation.core.tween(2400, delayMillis = 400)) }
    }
    val tint = statusColor(p.status).copy(alpha = 0.14f * glow.value)
    Column(Modifier.background(tint)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.Top) {
            Box {
                BoxFace(p.status, 48.dp)
                if (unseen) Box(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(12.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface).padding(2.dp).clip(CircleShape).background(PorchColors.transit))
            }
            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    com.williamsfyi.porch.dayLabel(p)?.takeIf { !p.archived }?.let { d ->
                        Text(d, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
                if (p.byLine.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(com.williamsfyi.porch.Carriers.color(p.carrier))))
                    Text(p.byLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp))
                }
                Text(statusLine(p), style = MaterialTheme.typography.bodyMedium, color = statusColor(p.status), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Needs attention: the last two scans, so you can see what happened without opening it.
                if (p.problem) p.timeline.take(2).forEach { e ->
                    Text("• " + e.what + (e.where.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 86.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@Composable
private fun EmptyShipments(past: Boolean, searching: Boolean, tab: String, onPast: (() -> Unit)?) {
    // In a LazyColumn so pull-to-refresh still works on an empty list.
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 72.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(150.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    BigBox(if (searching) "ordered" else "delivered", 96.dp)
                }
                Spacer(Modifier.height(24.dp))
                Text(when { searching -> "Nothing matches"; past -> "No past shipments"; tab != "All" -> "Nothing here"; else -> "No packages yet" },
                    style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    when {
                        searching -> "Try another name or tracking number."
                        past -> "Shipments you archive end up here."
                        tab != "All" -> "No shipments are ${tab.lowercase()} right now."
                        else -> "Shipping emails in Post show up here by themselves. You can also add a tracking number with +."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp).width(300.dp),
                )
                if (onPast != null) Row(Modifier.padding(top = 24.dp).clickable(onClick = onPast), verticalAlignment = Alignment.CenterVertically) {
                    Text("View past shipment(s)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
