package com.williamsfyi.porch.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.williamsfyi.porch.Event
import com.williamsfyi.porch.Geo
import com.williamsfyi.porch.Packages
import com.williamsfyi.porch.Pkg
import com.williamsfyi.porch.eventTime
import com.williamsfyi.porch.headline
import com.williamsfyi.porch.statusLine
import kotlinx.coroutines.launch
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.Marker

/**
 * A package: the map of where it's been (OpenStreetMap), a floating card with back, share and more, and a
 * sheet with the status, a progress bar and the timeline (the latest two, then "See all updates").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(id: String, onBack: () -> Unit, snackbar: SnackbarHostState) {
    val list by Packages.list.collectAsState()
    val p = list.firstOrNull { it.id == id }
    LaunchedEffect(id) { Packages.seen(id) }
    if (p == null) { LaunchedEffect(Unit) { onBack() }; return }
    val ctx = LocalContext.current
    val route by produceState(emptyList<Geo.Point>(), p.events) { value = Geo.route(ctx, p) }
    val sheet = rememberBottomSheetScaffoldState(rememberStandardBottomSheetState(initialValue = SheetValue.PartiallyExpanded))

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = maxHeight
        val peek = full * 0.56f
        BottomSheetScaffold(
            scaffoldState = sheet,
            sheetPeekHeight = peek,
            sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            sheetShadowElevation = 8.dp,
            snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
            sheetContent = { Sheet(p) },
        ) {
            Box(Modifier.fillMaxSize()) {
                if (route.isNotEmpty()) RouteMap(route, p.status, Modifier.fillMaxSize().padding(bottom = peek - 24.dp))
                else MapStandIn(p, Modifier.fillMaxWidth().height(full - peek + 24.dp))
                TopCard(p, onBack, Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }
}

/** Back, the package's name and carrier, share, and the menu (rename, copy number, carrier's page, archive, delete). */
@Composable
private fun TopCard(p: Pkg, onBack: () -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun report(r: Result<*>, done: String) { Toast.makeText(ctx, r.exceptionOrNull()?.message ?: done, Toast.LENGTH_SHORT).show() }
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)) {
        Row(Modifier.padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(p.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(p.byLine.ifBlank { p.carrierName }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            IconButton(onClick = {
                val text = listOfNotNull(p.title, statusLine(p), "${p.carrierName} ${p.number}".trim(), p.url.ifBlank { null }).joinToString("\n")
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }) { Icon(Icons.Rounded.Share, "Share") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem(text = { Text("Copy tracking number") }, onClick = {
                        menu = false
                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Tracking number", p.number))
                    })
                    if (p.url.isNotBlank()) DropdownMenuItem(text = { Text("Open on ${p.carrierName}'s site") }, onClick = {
                        menu = false; runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.url))) }
                    })
                    DropdownMenuItem(text = { Text(if (p.archived) "Move back to shipments" else "Archive") }, onClick = {
                        menu = false; scope.launch { report(Packages.archive(p, !p.archived), if (p.archived) "Moved back" else "Archived") }
                    })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleting = true })
                }
            }
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(p.title) }
        AlertDialog(onDismissRequest = { renaming = false }, title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { renaming = false; scope.launch { report(Packages.rename(p, name.trim()), "Renamed") } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } })
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete ${p.title}?") },
        text = { Text("It's removed from Post's Package Tracking too. A shipping email about it later adds it again.") },
        confirmButton = { TextButton(onClick = { deleting = false; scope.launch { val r = Packages.delete(p); report(r, "Deleted"); if (r.isSuccess) onBack() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
}

/** The sheet: status headline, progress, when, the tracking number, and the timeline. */
@Composable
private fun Sheet(p: Pkg) {
    var all by remember(p.id) { mutableStateOf(false) }
    val events = p.timeline
    val color = statusColor(p.status)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(headline(p), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(statusLine(p), style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.padding(top = 2.dp))
            }
            BoxFace(p.status, 52.dp)
        }
        LinearProgressIndicator(
            progress = { p.progress }, color = color, trackColor = color.copy(alpha = 0.18f), strokeCap = StrokeCap.Round,
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp).height(10.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("Ordered", "On the way", "Out for delivery", "Delivered").forEachIndexed { i, s ->
                val reached = p.progress >= listOf(0.1f, 0.45f, 0.8f, 1f)[i]
                Text(s, style = MaterialTheme.typography.labelSmall, color = if (reached) color else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp)) {
            Info("Carrier", p.carrierName.ifBlank { "—" }, Modifier.weight(1f))
            Info("Tracking number", p.number, Modifier.weight(1.6f))
            com.williamsfyi.porch.dayLabel(p)?.let { Info(if (p.delivered) "Journey" else "On the way", it.removePrefix("Took "), Modifier.weight(0.9f)) }
        }
        Spacer(Modifier.height(12.dp))
        if (events.isEmpty()) Text("No scans yet. Updates show up here as the carrier scans it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val shown = if (all || events.size <= 3) events else events.take(2)
        shown.forEachIndexed { i, e ->
            TimelineRow(e, first = i == 0, last = i == shown.lastIndex && (all || events.size <= 3), color = color)
            if (!all && events.size > 3 && i == 1) {
                Text("SEE ALL UPDATES (${events.size})", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 28.dp, top = 4.dp, bottom = 12.dp).clickable { all = true })
                // The first scan, as AfterShip shows it under the fold.
                TimelineRow(events.last(), first = false, last = true, color = color)
            }
        }
    }
}

@Composable
private fun Info(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A scan: a dot on the line (the latest filled in the status colour), what happened, where, and when. */
@Composable
private fun TimelineRow(e: Event, first: Boolean, last: Boolean, color: Color) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(28.dp).fillMaxHeight()) {
            Canvas(Modifier.fillMaxSize()) {
                val x = 8.dp.toPx(); val y = 12.dp.toPx()
                if (!last) drawLine(line, Offset(x, y), Offset(x, size.height), 2.dp.toPx())
                if (first) drawCircle(color, 7.dp.toPx(), Offset(x, y))
                else { drawCircle(Color.White, 6.dp.toPx(), Offset(x, y)); drawCircle(line, 6.dp.toPx(), Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) }
            }
        }
        Column(Modifier.padding(bottom = 18.dp)) {
            Text(e.what.ifBlank { "Update" }, style = MaterialTheme.typography.titleSmall, fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal)
            if (e.where.isNotBlank()) Text(e.where, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(eventTime(e.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The map: the route between the places it was scanned, a pin where it is now. */
@Composable
private fun RouteMap(route: List<Geo.Point>, status: String, modifier: Modifier) {
    val color = statusColor(status).toArgb()
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
                isTilesScaledToDpi = true
            }
        },
        update = { map ->
            map.overlays.clear()
            val pts = route.map { GeoPoint(it.lat, it.lon) }
            if (pts.size > 1) map.overlays.add(Polyline(map).apply { setPoints(pts); outlinePaint.color = color; outlinePaint.strokeWidth = 10f })
            pts.forEachIndexed { i, g ->
                map.overlays.add(Marker(map).apply {
                    position = g; title = route[i].place
                    setAnchor(Marker.ANCHOR_CENTER, if (i == pts.lastIndex) Marker.ANCHOR_BOTTOM else Marker.ANCHOR_CENTER)
                    if (i != pts.lastIndex) icon = android.graphics.drawable.ShapeDrawable(android.graphics.drawable.shapes.OvalShape()).apply {
                        intrinsicWidth = 28; intrinsicHeight = 28; paint.color = color
                    }
                })
            }
            map.post {
                if (pts.size == 1) { map.controller.setZoom(11.0); map.controller.setCenter(pts[0]) }
                else runCatching { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts).increaseByScale(1.4f), false) }
            }
            map.invalidate()
        },
    )
}

/** When no scan names a place (yet): Porch's box on a warm background instead of an empty map. */
@Composable
private fun MapStandIn(p: Pkg, modifier: Modifier) {
    Box(modifier.background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surface))), contentAlignment = Alignment.Center) {
        Box(Modifier.size(150.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            BigBox(p.status, 100.dp)
        }
    }
}
