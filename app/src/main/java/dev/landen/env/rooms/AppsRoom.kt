package dev.landen.env.rooms

import android.app.Activity
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.core.AppContainer
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.Notice
import dev.landen.env.home.AppEntry
import dev.landen.env.home.AppIcon
import dev.landen.env.settings.rememberReturns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The Apps room (optional, Settings → Rooms): your apps in a grid like a normal home screen, plus
 * Android widgets you can place and resize. Tap Edit (or hold an app) to move things around.
 */
@Composable
fun AppsRoom(container: AppContainer) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val apps by container.apps.apps.collectAsStateWithLifecycle()
    val pending by container.widgets.pending.collectAsStateWithLifecycle()
    val ready by container.widgets.ready.collectAsStateWithLifecycle()
    val saved = remember(settings.appGrid) { AppGrid.decode(settings.appGrid) }
    var editing by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var pickApp by remember { mutableStateOf(false) }
    var pickWidget by remember { mutableStateOf(false) }
    var cell by remember { mutableStateOf(80f to 92f) }

    fun save(g: AppGrid) {
        val text = g.encode()
        if (text != container.settings.current.appGrid) container.settings.update { it.copy(appGrid = text) }
    }

    // Things that are gone (an uninstalled app, a widget Android forgot) leave the grid.
    val appKeys = remember(apps) { apps.map { it.key }.toSet() }
    val labels = remember(apps) { apps.associate { it.key to it.label } }
    val fill = remember { AppsFill(context) }
    val returns = rememberReturns()
    val usage = remember(returns) { AppUsage.allowed(context) }
    var showTip by remember { mutableStateOf(!fill.hideUsageTip) }
    var openFolder by remember { mutableStateOf<String?>(null) }
    var addTo by remember { mutableStateOf<String?>(null) }
    var filling by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val grid = remember(saved, appKeys) {
        if (appKeys.isEmpty()) saved else saved.keepOnly(app = { it in appKeys }, widget = { container.widgets.info(it) != null })
    }
    LaunchedEffect(grid) {
        if (grid != saved) save(grid)
        container.widgets.cleanup(grid.widgetIds)
    }

    fun now() = AppGrid.decode(container.settings.current.appGrid)
    suspend fun fillWith(base: AppGrid): String = AppsLayout.fill(base, AppUsage.facts(context, container)).encode()
    // An empty room fills itself once. A room you've arranged is never touched.
    LaunchedEffect(appKeys.isEmpty(), usage) {
        if (appKeys.isEmpty()) return@LaunchedEffect
        val todo = fill.next(container.settings.current.appGrid, usage)
        if (todo == AppsFill.Todo.Nothing) return@LaunchedEffect
        val before = container.settings.current.appGrid
        filling = true
        val next = fillWith(AppGrid())
        // You may have put something there while it was looking.
        if (container.settings.current.appGrid == before) {
            container.settings.update { it.copy(appGrid = next) }
            fill.filled(next, byUse = usage)
        }
        filling = false
    }

    // Android's "Allow Phone Env to create widgets?" dialog.
    val bind = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        activity?.let { container.widgets.onBindResult(it, result.resultCode == Activity.RESULT_OK) }
    }
    LaunchedEffect(pending) {
        val p = pending
        if (p != null && p.needsBind && p.spot == Widgets.Spot.Apps) runCatching { bind.launch(container.widgets.bindIntent(p)) }.onFailure { container.widgets.cancelPending() }
    }
    // A widget that finished setting up goes in the first spot big enough.
    LaunchedEffect(ready) {
        val (id, info) = ready?.takeIf { it.spot == Widgets.Spot.Apps } ?: return@LaunchedEffect
        val (w, h) = Widgets.startSpan(info, cell.first, cell.second)
        save(AppGrid.decode(container.settings.current.appGrid).add(GridThing.Widget(id), w, h))
        container.widgets.takeReady()
        editing = true
    }

    EnvPanel(
        title = "Apps",
        subtitle = if (editing) "Drag to move, or onto a folder. Corners resize widgets" else null,
        onBack = null,
        actions = {
            if (editing) {
                Box {
                    IconButton(onClick = { addMenu = true }) { Icon(Icons.Filled.Add, contentDescription = "Add") }
                    DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                        DropdownMenuItem(text = { Text("Add an app") }, onClick = { addMenu = false; pickApp = true })
                        DropdownMenuItem(text = { Text("Add a widget") }, onClick = { addMenu = false; pickWidget = true })
                        DropdownMenuItem(text = { Text("New folder") }, onClick = {
                            addMenu = false
                            val next = now().addFolder("Folder")
                            save(next)
                            openFolder = next.items.mapNotNull { (it.thing as? GridThing.Folder)?.id }.maxByOrNull { it.toInt() }
                        })
                        DropdownMenuItem(text = { Text("Add the rest of my apps") }, onClick = {
                            addMenu = false
                            scope.launch { save(AppGrid.decode(fillWith(now()))) }
                        })
                    }
                }
                IconButton(onClick = { editing = false }) { Icon(Icons.Filled.Check, contentDescription = "Done") }
            } else {
                IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, contentDescription = "Edit") }
            }
        },
    ) {
        if (!usage && showTip && grid.items.isNotEmpty() && fill.next(container.settings.current.appGrid, usageAllowed = true) == AppsFill.Todo.SortByUse) {
            Notice(
                "Turn on usage access for Phone Env and the apps you use most go on top. It only looks here, on the phone.",
                title = "Most used first?",
                action = "Turn it on",
                onAction = { AppUsage.ask(context) },
                onDismiss = { fill.hideUsageTip = true; showTip = false },
            )
        }
        if (grid.items.isEmpty() && filling) {
            Text("Setting up your apps…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(24.dp))
        } else if (grid.items.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("A home screen of your own.", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Put apps here in a grid, and widgets you can size, like the clock, calendar or weather from your apps.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { save(AppGrid.decode(fillWith(now()))) } }) { Text("Fill it for me") }
                    OutlinedButton(onClick = { pickApp = true }) { Text("Add apps") }
                    OutlinedButton(onClick = { pickWidget = true }) { Text("Add a widget") }
                }
            }
        } else {
            GridView(
                container = container,
                grid = grid,
                editing = editing,
                labels = labels,
                onFolder = { openFolder = it },
                onCellSize = { cell = it },
                onOpen = { key -> container.apps.launch(key) },
                onEdit = { editing = true },
                onChange = ::save,
                onRemove = { item ->
                    (item.thing as? GridThing.Widget)?.let { container.widgets.delete(it.id) }
                    save(grid.remove(item.id))
                },
            )
        }
    }

    openFolder?.let { id -> grid.folder(id) }?.let { folder ->
        FolderDialog(
            folder = folder,
            labels = labels,
            editing = editing,
            onOpen = { key -> openFolder = null; container.apps.launch(key) },
            onEdit = { editing = true },
            onRename = { save(now().rename(folder.id, it)) },
            onTakeOut = { key -> save(now().takeOut(folder.id, key)) },
            onAddApps = { addTo = folder.id },
            onClose = { openFolder = null },
        )
    }
    if (pickApp || addTo != null) {
        val folder = addTo
        AppPicker(
            apps = apps.filter { !it.isPrivate },
            // In a folder's list, an app that sits elsewhere can still be picked: it moves.
            onPlaced = { app -> if (folder != null) grid.folder(folder)?.apps?.contains(app.key) == true else app.key in grid.appKeys },
            onPick = { app -> save(if (folder != null) now().putIn(folder, app.key) else now().add(GridThing.App(app.key))) },
            onDone = { pickApp = false; addTo = null },
        )
    }
    if (pickWidget) {
        WidgetPicker(container, onDismiss = { pickWidget = false }) { info ->
            pickWidget = false
            activity?.let { container.widgets.pick(it, info) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridView(
    container: AppContainer,
    grid: AppGrid,
    editing: Boolean,
    labels: Map<String, String>,
    onFolder: (String) -> Unit,
    onCellSize: (Pair<Float, Float>) -> Unit,
    onOpen: (String) -> Unit,
    onEdit: () -> Unit,
    onChange: (AppGrid) -> Unit,
    onRemove: (GridItem) -> Unit,
) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val cellW = maxWidth / AppGrid.COLUMNS
        val cellH = cellW * 1.15f
        val cellWpx = with(density) { cellW.toPx() }
        val cellHpx = with(density) { cellH.toPx() }
        LaunchedEffect(cellWpx, cellHpx) { onCellSize(cellWpx to cellHpx) }
        // While you drag: which thing, how far, and (for a widget's corner) the size it would take.
        var dragId by remember { mutableStateOf<String?>(null) }
        var drag by remember { mutableStateOf(Offset.Zero) }
        var resizeId by remember { mutableStateOf<String?>(null) }
        var resize by remember { mutableStateOf(Offset.Zero) }
        val rows = grid.rows + if (editing) 1 else 0
        Box(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .height(cellH * rows.coerceAtLeast(1) + 24.dp),
        ) {
            if (editing) {
                // Faint spots so you can see the grid while arranging.
                for (r in 0 until rows) for (c in 0 until AppGrid.COLUMNS) {
                    if (grid.fits(c, r, 1, 1)) {
                        Box(
                            Modifier
                                .offset(cellW * c, cellH * r)
                                .size(cellW, cellH)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)),
                        )
                    }
                }
            }
            for (item in grid.items) {
                val moving = dragId == item.id
                val sizing = resizeId == item.id
                val w = if (sizing) ((item.w * cellWpx + resize.x) / cellWpx).roundToInt().coerceIn(1, AppGrid.COLUMNS - item.col) else item.w
                val h = if (sizing) ((item.h * cellHpx + resize.y) / cellHpx).roundToInt().coerceIn(1, AppGrid.MAX_SPAN) else item.h
                Box(
                    Modifier
                        .offset { IntOffset((item.col * cellWpx + if (moving) drag.x else 0f).roundToInt(), (item.row * cellHpx + if (moving) drag.y else 0f).roundToInt()) }
                        .size(cellW * w, cellH * h)
                        .graphicsLayer { if (moving) { scaleX = 1.05f; scaleY = 1.05f; alpha = 0.9f } }
                        .padding(4.dp),
                ) {
                    when (val t = item.thing) {
                        is GridThing.App -> AppCell(
                            key = t.key,
                            label = labels[t.key] ?: "",
                            modifier = Modifier.fillMaxSize().combinedClickable(
                                onClick = { if (!editing) onOpen(t.key) },
                                onLongClick = onEdit,
                            ),
                        )
                        is GridThing.Folder -> FolderCell(t, Modifier.fillMaxSize().combinedClickable(onClick = { onFolder(t.id) }, onLongClick = onEdit))
                        is GridThing.Widget -> WidgetCell(container, t.id, cellW * w - 8.dp, cellH * h - 8.dp)
                    }
                    if (editing) {
                        // Covers the thing so a drag moves it (a widget doesn't get the touch while you arrange).
                        Box(
                            Modifier
                                .fillMaxSize()
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                .then((item.thing as? GridThing.Folder)?.let { f -> Modifier.clickable(onClickLabel = "Edit the folder") { onFolder(f.id) } } ?: Modifier)
                                .pointerInput(item.id, grid) {
                                    detectDragGestures(
                                        onDragStart = { dragId = item.id; drag = Offset.Zero },
                                        onDragEnd = {
                                            val col = ((item.col * cellWpx + drag.x) / cellWpx).roundToInt()
                                            val row = ((item.row * cellHpx + drag.y) / cellHpx).roundToInt()
                                            onChange(grid.move(item.id, col, row))
                                            dragId = null; drag = Offset.Zero
                                        },
                                        onDragCancel = { dragId = null; drag = Offset.Zero },
                                        onDrag = { change, amount -> change.consume(); drag += amount },
                                    )
                                },
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .clickable { onRemove(item) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Close, contentDescription = "Remove", tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp)) }
                        if (item.thing is GridThing.Widget) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .pointerInput(item.id, grid) {
                                        detectDragGestures(
                                            onDragStart = { resizeId = item.id; resize = Offset.Zero },
                                            onDragEnd = {
                                                val nw = ((item.w * cellWpx + resize.x) / cellWpx).roundToInt()
                                                val nh = ((item.h * cellHpx + resize.y) / cellHpx).roundToInt()
                                                onChange(grid.resize(item.id, nw, nh))
                                                resizeId = null; resize = Offset.Zero
                                            },
                                            onDragCancel = { resizeId = null; resize = Offset.Zero },
                                            onDrag = { change, amount -> change.consume(); resize += amount },
                                        )
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppCell(key: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AppIcon(key, 52.dp)
        Spacer(Modifier.height(6.dp))
        CellLabel(label)
    }
}

@Composable
internal fun WidgetCell(container: AppContainer, id: Int, width: Dp, height: Dp) {
    val info = remember(id) { container.widgets.info(id) }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp))) {
        if (info == null) {
            Text("This widget is gone", style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.Center))
        } else {
            AndroidView(
                factory = { ctx -> container.widgets.createView(ctx, id, info) },
                update = { view -> Widgets.setSize(view, width.value, height.value) },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun AppPicker(apps: List<AppEntry>, onPlaced: (AppEntry) -> Boolean, onPick: (AppEntry) -> Unit, onDone: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(apps, query) { apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }.sortedBy { it.label.lowercase() } }
    Dialog(onDismissRequest = onDone) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(16.dp),
        ) {
            Text("Add apps", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(query, { query = it }, placeholder = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(shown, key = { it.key }) { app ->
                    val placed = onPlaced(app)
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !placed) { onPick(app) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(app.key, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(app.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (placed) Text("Added", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            TextButton(onClick = onDone, modifier = Modifier.align(Alignment.End)) { Text("Done") }
        }
    }
}

@Composable
internal fun WidgetPicker(container: AppContainer, title: String = "Add a widget", only: String? = null, onDismiss: () -> Unit, onPick: (AppWidgetProviderInfo) -> Unit) {
    val context = LocalContext.current
    val providers by produceState<List<AppWidgetProviderInfo>?>(null) {
        value = withContext(Dispatchers.IO) { container.widgets.providers(context).filter { only == null || it.provider.packageName == only } }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(
                "The first time, Android asks whether Phone Env may show that app's widgets.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            val list = providers
            when {
                list == null -> Text("Loading…", modifier = Modifier.padding(vertical = 16.dp))
                list.isEmpty() -> Text("There are no widgets to pick from.", modifier = Modifier.padding(vertical = 16.dp))
                else -> LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.provider.flattenToString() + it.profile.hashCode() }) { info -> WidgetRow(container, info) { onPick(info) } }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
        }
    }
}

@Composable
private fun WidgetRow(container: AppContainer, info: AppWidgetProviderInfo, onClick: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val label = remember(info) { runCatching { info.loadLabel(context.packageManager) }.getOrDefault("") }
    val app = remember(info) { container.widgets.appLabel(context, info) }
    val preview by produceState<ImageBitmap?>(null, info) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val d = info.loadPreviewImage(context, (density * 160).toInt()) ?: info.loadIcon(context, (density * 160).toInt())
                d?.let {
                    val iw = it.intrinsicWidth.takeIf { w -> w > 0 } ?: 240
                    val ih = it.intrinsicHeight.takeIf { h -> h > 0 } ?: 160
                    val scale = minOf(1f, 480f / iw, 320f / ih)
                    it.toBitmap((iw * scale).toInt().coerceAtLeast(1), (ih * scale).toInt().coerceAtLeast(1)).asImageBitmap()
                }
            }.getOrNull()
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 96.dp, height = 64.dp), contentAlignment = Alignment.Center) {
            preview?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val span = if (info.targetCellWidth > 0) "${info.targetCellWidth}×${info.targetCellHeight}" else null
            Text(listOfNotNull(app, span).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
