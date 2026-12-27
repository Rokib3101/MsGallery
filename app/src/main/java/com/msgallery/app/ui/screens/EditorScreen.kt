package com.msgallery.app.ui.screens

import android.content.ContentUris
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.msgallery.app.data.DrawStroke
import com.msgallery.app.data.ImageOverlay
import com.msgallery.app.data.Overlay
import com.msgallery.app.data.Overlays
import com.msgallery.app.data.ScanFilter
import com.msgallery.app.data.TextOverlay
import com.msgallery.app.ui.EditorViewModel
import com.msgallery.app.ui.GalleryViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

private enum class EditTab(val label: String, val icon: ImageVector) {
    ADJUST("Adjust", Icons.Outlined.RotateRight),
    CROP("Crop", Icons.Outlined.Crop),
    FILTERS("Filters", Icons.Outlined.Tune),
    DRAW("Draw", Icons.Outlined.Brush),
    MARK("Mark", Icons.Outlined.TextFields),
}

private fun rectQuad(r: Rect) = listOf(
    Offset(r.left, r.top), Offset(r.right, r.top), Offset(r.right, r.bottom), Offset(r.left, r.bottom)
)

/** Corner order everywhere: top-left, top-right, bottom-right, bottom-left. */
private val DEFAULT_QUAD = rectQuad(Rect(0.05f, 0.05f, 0.95f, 0.95f))

private val PEN_COLORS = listOf(
    Color.Red, Color(0xFFFFC107), Color(0xFF4CAF50), Color(0xFF2196F3),
    Color(0xFFE91E63), Color.White, Color.Black,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: GalleryViewModel, itemId: Long, onClose: () -> Unit) {
    val ed: EditorViewModel = viewModel()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val uri = remember(itemId) {
        ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, itemId)
    }
    LaunchedEffect(uri) { ed.load(uri) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null) ed.addImageOverlay(picked)
    }

    var tab by remember { mutableStateOf(EditTab.ADJUST) }
    var cropFree by remember { mutableStateOf(false) }
    var cropQuad by remember { mutableStateOf(DEFAULT_QUAD) }
    var penColor by remember { mutableIntStateOf(Color.Red.toArgb()) }
    var penSize by remember { mutableFloatStateOf(0.012f) }
    var confirmDiscard by remember { mutableStateOf(false) }

    val base = ed.base
    LaunchedEffect(base) {
        cropQuad = DEFAULT_QUAD
    }

    fun applyCrop() {
        if (cropFree) ed.cropQuad(cropQuad)
        else ed.crop(Rect(cropQuad[0].x, cropQuad[0].y, cropQuad[2].x, cropQuad[2].y))
    }

    /** True when the Crop tab is open and the user has moved the crop frame but not pressed "Apply crop". */
    fun hasPendingCrop() = tab == EditTab.CROP && cropQuad != DEFAULT_QUAD

    fun tryClose() {
        if (ed.hasChanges || hasPendingCrop()) confirmDiscard = true else onClose()
    }
    BackHandler { tryClose() }

    fun selectTab(t: EditTab) {
        if (tab == EditTab.DRAW && t != EditTab.DRAW) ed.commitStrokes()
        tab = t
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit") },
                navigationIcon = {
                    IconButton(onClick = { tryClose() }) { Icon(Icons.Filled.Close, "Close") }
                },
                actions = {
                    IconButton(
                        onClick = { ed.undo() },
                        enabled = ed.canUndo || ed.strokes.isNotEmpty() || ed.overlays.isNotEmpty(),
                    ) { Icon(Icons.AutoMirrored.Outlined.Undo, "Undo") }
                    IconButton(
                        enabled = !ed.saving && base != null,
                        onClick = {
                            // If a crop area is selected but "Apply crop" was not pressed, crop it now so the saved copy is cropped.
                            if (hasPendingCrop()) applyCrop()
                            scope.launch {
                                ed.setSaving(true)
                                val bitmap = ed.render()
                                val savedName = if (bitmap != null) vm.saveEdited(bitmap, "photo", vm.findPhoto(itemId)) else null
                                ed.setSaving(false)
                                Toast.makeText(
                                    context,
                                    if (savedName != null) "Saved as $savedName" else "Could not save the photo",
                                    Toast.LENGTH_SHORT
                                ).show()
                                if (savedName != null) onClose()
                            }
                        },
                    ) { Icon(Icons.Filled.Check, "Save as copy") }
                },
            )
        },
        bottomBar = {
            Column {
                if (base != null) {
                    Surface(tonalElevation = 2.dp) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            when (tab) {
                                EditTab.ADJUST -> AdjustPanel(ed)
                                EditTab.CROP -> CropPanel(
                                    free = cropFree,
                                    onMode = { free ->
                                        cropFree = free
                                        if (!free) {
                                            // Adjacent mode works on a straight rectangle: use the box around the current corners.
                                            val l = cropQuad.minOf { it.x }
                                            val t = cropQuad.minOf { it.y }
                                            val r = cropQuad.maxOf { it.x }
                                            val b = cropQuad.maxOf { it.y }
                                            cropQuad = rectQuad(Rect(l, t, r, b))
                                        }
                                    },
                                    onApply = { applyCrop() },
                                )
                                EditTab.FILTERS -> FilterPanel(ed)
                                EditTab.DRAW -> DrawPanel(
                                    color = penColor,
                                    onColor = { penColor = it },
                                    size = penSize,
                                    onSize = { penSize = it },
                                )
                                EditTab.MARK -> MarkPanel(
                                    ed = ed,
                                    onPickPhoto = {
                                        pickPhoto.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                NavigationBar {
                    EditTab.values().forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { selectTab(t) },
                            icon = { Icon(t.icon, t.label) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            when {
                ed.loading -> CircularProgressIndicator()
                base == null -> Text("This image could not be opened")
                else -> {
                    val imageBitmap = remember(base) { base.asImageBitmap() }
                    Box(
                        Modifier
                            .padding(8.dp)
                            .aspectRatio(base.width.toFloat() / base.height)
                    ) {
                        val tone = ColorFilter.colorMatrix(ComposeColorMatrix(ed.filter.matrix()))
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            colorFilter = tone,
                            modifier = Modifier.matchParentSize(),
                        )
                        val magic = ed.magic
                        if (ed.magicOn && magic != null) {
                            val magicImage = remember(magic) { magic.asImageBitmap() }
                            Image(
                                bitmap = magicImage,
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                colorFilter = tone,
                                alpha = ed.magicStrength,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                        DrawLayer(
                            strokes = ed.strokes,
                            enabled = tab == EditTab.DRAW,
                            color = penColor,
                            widthFraction = penSize,
                            onStroke = { ed.addStroke(it) },
                            modifier = Modifier.matchParentSize(),
                        )
                        OverlayLayer(
                            overlays = ed.overlays,
                            selectedId = ed.selectedOverlay,
                            enabled = tab == EditTab.MARK,
                            onSelect = { ed.selectOverlay(it) },
                            onTransform = { dx, dy, zoom, turn -> ed.transformSelected(dx, dy, zoom, turn) },
                            modifier = Modifier.matchParentSize(),
                        )
                        if (tab == EditTab.CROP) {
                            CropOverlay(
                                quad = cropQuad,
                                image = imageBitmap,
                                free = cropFree,
                                onQuadChange = { cropQuad = it },
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    }
                }
            }
            if (ed.saving || ed.magicBusy) CircularProgressIndicator()
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your edits have not been saved.") },
            confirmButton = { TextButton(onClick = onClose) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }
}

// --- Tool panels --------------------------------------------------------------------------

@Composable
private fun ToolButton(icon: ImageVector, label: String, rotation: Float = 0f, onClick: () -> Unit) {
    Column(
        Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, modifier = Modifier.rotate(rotation))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun AdjustPanel(ed: EditorViewModel) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        ToolButton(Icons.Outlined.RotateLeft, "Rotate left") { ed.rotate(-90f) }
        ToolButton(Icons.Outlined.RotateRight, "Rotate right") { ed.rotate(90f) }
        ToolButton(Icons.Outlined.Flip, "Flip horizontal") { ed.flip(horizontal = true) }
        ToolButton(Icons.Outlined.Flip, "Flip vertical", rotation = 90f) { ed.flip(horizontal = false) }
    }
}

@Composable
private fun CropPanel(free: Boolean, onMode: (Boolean) -> Unit, onApply: () -> Unit) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !free, onClick = { onMode(false) }, label = { Text("Adjacent") })
            FilterChip(selected = free, onClick = { onMode(true) }, label = { Text("Free") })
        }
        Text(
            if (free) "Drag each corner on its own to frame the exact area."
            else "Drag a corner; its neighbouring corners follow while the opposite corner stays fixed.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onApply, modifier = Modifier.fillMaxWidth()) { Text("Apply crop") }
    }
}

@Composable
private fun FilterPanel(ed: EditorViewModel) {
    val f = ed.filter
    Column {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = !ed.magicOn && !f.grayscale,
                onClick = { ed.setMagic(false); ed.setGrayscale(false) },
                label = { Text("Original") },
            )
            FilterChip(
                selected = f.grayscale,
                onClick = { ed.setGrayscale(true) },
                label = { Text("Grayscale") },
            )
            ScanFilter.values().forEach { kind ->
                FilterChip(
                    selected = ed.magicOn && ed.scanFilter == kind,
                    onClick = { ed.setScanFilter(kind) },
                    label = { Text(kind.label) },
                )
            }
        }
        if (ed.magicOn) {
            LabeledSlider("Strength", ed.magicStrength, 0f..1f) { ed.setMagicStrength(it) }
        }
        LabeledSlider("Brightness", f.brightness, -0.5f..0.5f) { ed.setBrightness(it) }
        LabeledSlider("Contrast", f.contrast, 0.5f..1.5f) { ed.setContrast(it) }
        if (!f.grayscale) LabeledSlider("Saturation", f.saturation, 0f..2f) { ed.setSaturation(it) }
        TextButton(onClick = { ed.resetFilter() }, enabled = !f.isIdentity || ed.magicOn) { Text("Reset") }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.size(width = 88.dp, height = 24.dp), style = MaterialTheme.typography.bodySmall)
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MarkPanel(ed: EditorViewModel, onPickPhoto: () -> Unit) {
    val selected = ed.overlays.firstOrNull { it.id == ed.selectedOverlay }
    Column(
        Modifier
            .heightIn(max = 300.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { ed.addText() }) { Text("Add text") }
            OutlinedButton(onClick = onPickPhoto) { Text("Add photo") }
        }
        when (selected) {
            null -> Text(
                if (ed.overlays.isEmpty()) "Add text or a photo, then drag it anywhere. Pinch to resize."
                else "Tap an item on the picture to edit it.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            is TextOverlay -> TextControls(ed, selected)
            is ImageOverlay -> PhotoControls(ed, selected)
        }
    }
}

@Composable
private fun TextControls(ed: EditorViewModel, o: TextOverlay) {
    Column {
        OutlinedTextField(
            value = o.text,
            onValueChange = { t -> ed.updateOverlay(o.id) { (it as? TextOverlay)?.copy(text = t) ?: it } },
            label = { Text("Text") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        LabeledSlider("Rotate ${o.rotation.toInt()}°", o.rotation, 0f..359f) { ed.setRotation(o.id, it) }
        LabeledSlider("Size", o.sizeFrac, 0.02f..0.3f) { v ->
            ed.updateOverlay(o.id) { (it as? TextOverlay)?.copy(sizeFrac = v) ?: it }
        }
        ColorRow("Text", o.color, allowNone = false) { c ->
            ed.updateOverlay(o.id) { (it as? TextOverlay)?.copy(color = c) ?: it }
        }
        ColorRow("Background", o.background, allowNone = true) { c ->
            ed.updateOverlay(o.id) { (it as? TextOverlay)?.copy(background = c) ?: it }
        }
        LabeledSlider("Opacity", o.alpha, 0.1f..1f) { v ->
            ed.updateOverlay(o.id) { (it as? TextOverlay)?.copy(alpha = v) ?: it }
        }
        TextButton(onClick = { ed.removeOverlay(o.id) }) { Text("Delete text") }
    }
}

@Composable
private fun PhotoControls(ed: EditorViewModel, o: ImageOverlay) {
    Column {
        LabeledSlider("Rotate ${o.rotation.toInt()}°", o.rotation, 0f..359f) { ed.setRotation(o.id, it) }
        LabeledSlider("Width", o.wFrac, 0.02f..1.5f) { ed.setImageSize(o.id, width = it) }
        if (!o.keepRatio) LabeledSlider("Height", o.hFrac, 0.02f..1.5f) { ed.setImageSize(o.id, height = it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = o.keepRatio,
                onCheckedChange = { on -> ed.updateOverlay(o.id) { (it as? ImageOverlay)?.copy(keepRatio = on) ?: it } },
            )
            Text("Keep proportions", style = MaterialTheme.typography.bodySmall)
        }
        LabeledSlider("Opacity", o.alpha, 0.1f..1f) { v ->
            ed.updateOverlay(o.id) { (it as? ImageOverlay)?.copy(alpha = v) ?: it }
        }
        TextButton(onClick = { ed.removeOverlay(o.id) }) { Text("Delete photo") }
    }
}

@Composable
private fun ColorRow(title: String, selected: Int, allowNone: Boolean, onPick: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(88.dp))
        if (allowNone) {
            FilterChip(selected = selected == 0, onClick = { onPick(0) }, label = { Text("None") })
        }
        PEN_COLORS.forEach { c ->
            val on = c.toArgb() == selected
            Box(
                Modifier
                    .size(if (on) 34.dp else 28.dp)
                    .background(c, CircleShape)
                    .border(
                        width = if (on) 3.dp else 1.dp,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
                    .clickable { onPick(c.toArgb()) }
            )
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun DrawPanel(color: Int, onColor: (Int) -> Unit, size: Float, onSize: (Float) -> Unit) {
    Column {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PEN_COLORS.forEach { c ->
                val selected = c.toArgb() == color
                Box(
                    Modifier
                        .size(if (selected) 36.dp else 30.dp)
                        .background(c, CircleShape)
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            shape = CircleShape,
                        )
                        .clickable { onColor(c.toArgb()) }
                )
            }
        }
        LabeledSlider("Brush size", size, 0.004f..0.04f, onSize)
    }
}

// --- Canvas layers ------------------------------------------------------------------------

@Composable
private fun DrawLayer(
    strokes: List<DrawStroke>,
    enabled: Boolean,
    color: Int,
    widthFraction: Float,
    onStroke: (DrawStroke) -> Unit,
    modifier: Modifier = Modifier,
) {
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val latestOnStroke by rememberUpdatedState(onStroke)

    Canvas(
        modifier.pointerInput(enabled, color, widthFraction) {
            if (enabled) {
                detectDragGestures(
                    onDragStart = { o ->
                        current = listOf(Offset(o.x / size.width, o.y / size.height))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        current = current + Offset(
                            change.position.x / size.width,
                            change.position.y / size.height
                        )
                    },
                    onDragEnd = {
                        if (current.size > 1) latestOnStroke(DrawStroke(current, color, widthFraction))
                        current = emptyList()
                    },
                    onDragCancel = { current = emptyList() },
                )
            }
        }
    ) {
        val minSide = min(size.width, size.height)
        fun render(points: List<Offset>, argb: Int, fraction: Float) {
            if (points.size < 2) return
            val path = Path().apply {
                moveTo(points[0].x * size.width, points[0].y * size.height)
                for (i in 1 until points.size) lineTo(points[i].x * size.width, points[i].y * size.height)
            }
            drawPath(
                path,
                Color(argb),
                style = Stroke(width = fraction * minSide, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        strokes.forEach { render(it.points, it.color, it.widthFraction) }
        render(current, color, widthFraction)
    }
}

/** Draws watermark text / photos. While the Mark tab is open: tap to select, drag to move, pinch to resize. */
@Composable
private fun OverlayLayer(
    overlays: List<Overlay>,
    selectedId: Long?,
    enabled: Boolean,
    onSelect: (Long?) -> Unit,
    onTransform: (Float, Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val select by rememberUpdatedState(onSelect)
    val transform by rememberUpdatedState(onTransform)
    val gestures = if (enabled) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    val hit = overlays.lastOrNull {
                        Overlays.hit(it, size.width.toFloat(), size.height.toFloat(), o.x, o.y)
                    }
                    select(hit?.id)
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, turn ->
                    transform(pan.x / size.width, pan.y / size.height, zoom, turn)
                }
            }
    } else Modifier

    Canvas(modifier.then(gestures)) {
        drawIntoCanvas { c -> Overlays.draw(c.nativeCanvas, size.width, size.height, overlays) }
        if (enabled) {
            overlays.firstOrNull { it.id == selectedId }?.let { o ->
                val r = Overlays.bounds(o, size.width, size.height)
                val topLeft = Offset(r.left, r.top)
                val box = androidx.compose.ui.geometry.Size(r.width(), r.height())
                withTransform({ rotate(o.rotation, Offset(r.centerX(), r.centerY())) }) {
                    drawRect(Color.Black, topLeft, box, style = Stroke(width = 3.dp.toPx()))
                    drawRect(
                        Color.White, topLeft, box,
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                    )
                }
            }
        }
    }
}

/** Four draggable corners. Free: each corner moves alone. Adjacent: the corners next to it follow. */
@Composable
private fun CropOverlay(
    quad: List<Offset>,
    image: androidx.compose.ui.graphics.ImageBitmap,
    free: Boolean,
    onQuadChange: (List<Offset>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentQuad by rememberUpdatedState(quad)
    val currentFree by rememberUpdatedState(free)
    val onChange by rememberUpdatedState(onQuadChange)
    var active by remember { mutableIntStateOf(-1) } // corner being dragged, or -1

    Canvas(
        modifier.pointerInput(Unit) {
            var corner = -1
            val grab = 44.dp.toPx()
            detectDragGestures(
                onDragStart = { o ->
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val near = currentQuad.indices.minByOrNull {
                        (Offset(currentQuad[it].x * w, currentQuad[it].y * h) - o).getDistance()
                    } ?: -1
                    corner = if (near >= 0 &&
                        (Offset(currentQuad[near].x * w, currentQuad[near].y * h) - o).getDistance() < grab
                    ) near else -1
                    active = corner
                },
                onDrag = { change, drag ->
                    if (corner >= 0) {
                        change.consume()
                        onChange(
                            dragCorner(
                                currentQuad, corner,
                                drag.x / size.width, drag.y / size.height,
                                currentFree,
                            )
                        )
                    }
                },
                onDragEnd = { corner = -1; active = -1 },
                onDragCancel = { corner = -1; active = -1 },
            )
        }
    ) {
        val pts = quad.map { Offset(it.x * size.width, it.y * size.height) }
        val area = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until 4) lineTo(pts[i].x, pts[i].y)
            close()
        }
        val shade = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
            addPath(area)
        }
        drawPath(shade, Color(0x99000000))
        drawPath(area, Color.White, style = Stroke(width = 2.dp.toPx()))
        pts.forEach { drawCircle(Color.White, radius = 10.dp.toPx(), center = it) }
        if (active in 0..3) drawLoupe(image, quad, pts, active)
    }
}

/**
 * Magnifier shown while a crop corner is dragged: a round window showing the picture around that corner,
 * enlarged, with the crop edges and a centre mark. It sits in a top corner, whichever is farther from the finger.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLoupe(
    image: androidx.compose.ui.graphics.ImageBitmap,
    quad: List<Offset>,
    pts: List<Offset>,
    active: Int,
) {
    val zoom = 3f
    val radius = 62.dp.toPx()
    val margin = 12.dp.toPx()
    val point = pts[active]

    val left = Offset(margin + radius, margin + radius)
    val right = Offset(size.width - margin - radius, margin + radius)
    val centre = if ((point - left).getDistance() >= (point - right).getDistance()) left else right
    val loupeTopLeft = Offset(centre.x - radius, centre.y - radius)

    val circle = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(centre.x - radius, centre.y - radius, centre.x + radius, centre.y + radius))
    }
    clipPath(circle) {
        drawRect(Color.Black, loupeTopLeft, androidx.compose.ui.geometry.Size(radius * 2, radius * 2))

        // The part of the picture around the corner, in picture pixels (may stick out past the edges).
        val scaleX = image.width / size.width
        val scaleY = image.height / size.height
        val srcW = 2f * radius / zoom * scaleX
        val srcH = 2f * radius / zoom * scaleY
        val sl = quad[active].x * image.width - srcW / 2f
        val st = quad[active].y * image.height - srcH / 2f
        val il = maxOf(0f, sl)
        val it = maxOf(0f, st)
        val ir = minOf(image.width.toFloat(), sl + srcW)
        val ib = minOf(image.height.toFloat(), st + srcH)
        if (ir > il && ib > it) {
            drawImage(
                image = image,
                srcOffset = androidx.compose.ui.unit.IntOffset(il.toInt(), it.toInt()),
                srcSize = androidx.compose.ui.unit.IntSize(
                    (ir - il).toInt().coerceAtLeast(1), (ib - it).toInt().coerceAtLeast(1)
                ),
                dstOffset = androidx.compose.ui.unit.IntOffset(
                    (loupeTopLeft.x + (il - sl) / srcW * radius * 2).toInt(),
                    (loupeTopLeft.y + (it - st) / srcH * radius * 2).toInt(),
                ),
                dstSize = androidx.compose.ui.unit.IntSize(
                    ((ir - il) / srcW * radius * 2).toInt().coerceAtLeast(1),
                    ((ib - it) / srcH * radius * 2).toInt().coerceAtLeast(1),
                ),
            )
        }

        // The two crop edges that meet at this corner, enlarged the same way.
        for (n in intArrayOf((active + 1) % 4, (active + 3) % 4)) {
            drawLine(Color.White, centre, centre + (pts[n] - point) * zoom, strokeWidth = 2.dp.toPx())
        }
        drawCircle(Color.Black, radius = 7.dp.toPx(), center = centre, style = Stroke(width = 3.dp.toPx()))
        drawCircle(Color.White, radius = 7.dp.toPx(), center = centre, style = Stroke(width = 1.5.dp.toPx()))
    }
    drawCircle(Color.Black, radius = radius, center = centre, style = Stroke(width = 4.dp.toPx()))
    drawCircle(Color.White, radius = radius, center = centre, style = Stroke(width = 2.dp.toPx()))
}

/**
 * Moves one corner. Free: only that corner. Adjacent: the rectangle's two edges meeting at that corner move,
 * so the corner beside it (sharing its x) follows horizontal drags, the corner above/below it (sharing its y)
 * follows vertical drags, and a diagonal drag moves both, while the opposite corner stays fixed.
 */
private fun dragCorner(q: List<Offset>, i: Int, dx: Float, dy: Float, free: Boolean): List<Offset> {
    if (free) {
        val moved = Offset((q[i].x + dx).coerceIn(0f, 1f), (q[i].y + dy).coerceIn(0f, 1f))
        val next = q.toMutableList().also { it[i] = moved }
        return if (isConvex(next)) next else q
    }
    val minSize = 0.08f
    var l = q[0].x
    var t = q[0].y
    var r = q[2].x
    var b = q[2].y
    // Corner order: 0 TL, 1 TR, 2 BR, 3 BL.
    if (i == 0 || i == 3) l = (l + dx).coerceIn(0f, r - minSize) else r = (r + dx).coerceIn(l + minSize, 1f)
    if (i == 0 || i == 1) t = (t + dy).coerceIn(0f, b - minSize) else b = (b + dy).coerceIn(t + minSize, 1f)
    return rectQuad(Rect(l, t, r, b))
}

/** True when the four corners (clockwise) form a proper convex shape, so the warp stays sane. */
private fun isConvex(p: List<Offset>): Boolean {
    for (i in 0 until 4) {
        val a = p[i]
        val b = p[(i + 1) % 4]
        val c = p[(i + 2) % 4]
        val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
        if (cross < 1e-4f) return false
    }
    return true
}
