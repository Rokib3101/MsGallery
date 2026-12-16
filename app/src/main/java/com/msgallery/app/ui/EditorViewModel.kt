package com.msgallery.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.msgallery.app.data.BitmapOps
import com.msgallery.app.data.DrawStroke
import com.msgallery.app.data.FilterState
import com.msgallery.app.data.ImageOverlay
import com.msgallery.app.data.MagicColor
import com.msgallery.app.data.ScanFilter
import com.msgallery.app.data.Overlay
import com.msgallery.app.data.Overlays
import com.msgallery.app.data.TextOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds the photo being edited. Geometry edits (rotate / flip / crop / drawing) are baked into
 * [base]; colour adjustments live in [filter] and are applied on preview and on save.
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {

    @set:JvmName("setBaseProperty")
    var base by mutableStateOf<Bitmap?>(null)
        private set
    var filter by mutableStateOf(FilterState())
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    @set:JvmName("setSavingProperty")
    var saving by mutableStateOf(false)
        private set
    var canUndo by mutableStateOf(false)
        private set

    /** Magic Colour (CamScanner-style clean-scan look): on/off, its result, and how strongly it is mixed in. */
    var magicOn by mutableStateOf(false)
        private set
    /** Which clean-scan look is used while [magicOn]: Magic Colour or Clean Shadow. */
    @set:JvmName("setScanFilterProperty")
    var scanFilter by mutableStateOf(ScanFilter.MAGIC)
        private set
    var magic by mutableStateOf<Bitmap?>(null)
        private set
    var magicBusy by mutableStateOf(false)
        private set
    @set:JvmName("setMagicStrengthProperty")
    var magicStrength by mutableFloatStateOf(1f)
        private set
    private var magicJob: Job? = null

    val strokes = mutableStateListOf<DrawStroke>()

    /** Watermark text / photos laid on top. They stay editable until a rotate / flip / crop bakes them in, or the copy is saved. */
    val overlays = mutableStateListOf<Overlay>()
    var selectedOverlay by mutableStateOf<Long?>(null)
        private set
    private var nextOverlayId = 1L

    private val undoStack = ArrayDeque<Bitmap>()
    private var loadedUri: Uri? = null

    val hasChanges: Boolean
        get() = canUndo || strokes.isNotEmpty() || overlays.isNotEmpty() || !filter.isIdentity || magicOn

    fun load(uri: Uri) {
        if (loadedUri == uri) return
        loadedUri = uri
        viewModelScope.launch {
            loading = true
            val bmp = withContext(Dispatchers.IO) {
                try {
                    BitmapOps.decode(getApplication(), uri, 2560)
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
            updateBase(bmp)
            failed = bmp == null
            loading = false
        }
    }

    private fun pushUndo() {
        base?.let { undoStack.addLast(it) }
        while (undoStack.size > 4) undoStack.removeFirst()
        canUndo = undoStack.isNotEmpty()
    }

    /** Burns any pending strokes into the bitmap. */
    fun commitStrokes() {
        val b = base ?: return
        if (strokes.isEmpty()) return
        pushUndo()
        updateBase(BitmapOps.drawStrokes(b, strokes.toList()))
        strokes.clear()
    }

    fun addStroke(s: DrawStroke) {
        strokes.add(s)
    }

    private inline fun transform(block: (Bitmap) -> Bitmap) {
        commitStrokes()
        bakeOverlays()
        val b = base ?: return
        pushUndo()
        updateBase(block(b))
    }

    fun rotate(degrees: Float) = transform { BitmapOps.rotate(it, degrees) }
    fun flip(horizontal: Boolean) = transform { BitmapOps.flip(it, horizontal) }
    fun crop(r: Rect) = transform { BitmapOps.crop(it, r.left, r.top, r.right, r.bottom) }
    fun cropQuad(quad: List<Offset>) = transform { BitmapOps.perspectiveCrop(it, quad) }

    // --- Watermark text and photo overlays ---

    fun addText() {
        val o = TextOverlay(nextOverlayId++, "Watermark", 0xFFFFFFFF.toInt(), 0, 0.07f, 0.5f, 0.5f)
        overlays.add(o)
        selectedOverlay = o.id
    }

    fun addImageOverlay(uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try {
                    BitmapOps.decode(getApplication(), uri, 1280)
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
            val b = base
            if (bmp == null || b == null) return@launch
            val wFrac = 0.4f
            // Same pixel proportions as the photo being added.
            val hFrac = wFrac * b.width * bmp.height / (bmp.width * b.height.toFloat())
            val o = ImageOverlay(nextOverlayId++, bmp, wFrac, hFrac.coerceIn(0.02f, 2f), 0.5f, 0.5f)
            overlays.add(o)
            selectedOverlay = o.id
        }
    }

    fun selectOverlay(id: Long?) { selectedOverlay = id }

    fun updateOverlay(id: Long, block: (Overlay) -> Overlay) {
        val i = overlays.indexOfFirst { it.id == id }
        if (i >= 0) overlays[i] = block(overlays[i])
    }

    fun removeOverlay(id: Long) {
        overlays.removeAll { it.id == id }
        if (selectedOverlay == id) selectedOverlay = null
    }

    /** Drag ([dx], [dy] as fractions of the picture) and pinch ([zoom]) applied to the selected item. */
    fun transformSelected(dx: Float, dy: Float, zoom: Float, rotate: Float = 0f) {
        val id = selectedOverlay ?: return
        updateOverlay(id) { o ->
            val cx = (o.cx + dx).coerceIn(0f, 1f)
            val cy = (o.cy + dy).coerceIn(0f, 1f)
            when (o) {
                is TextOverlay -> o.copy(cx = cx, cy = cy, rotation = turn(o.rotation, rotate), sizeFrac = (o.sizeFrac * zoom).coerceIn(0.015f, 0.5f))
                is ImageOverlay -> o.copy(
                    cx = cx, cy = cy, rotation = turn(o.rotation, rotate),
                    wFrac = (o.wFrac * zoom).coerceIn(0.02f, 2f),
                    hFrac = (o.hFrac * zoom).coerceIn(0.02f, 2f),
                )
            }
        }
    }

    private fun turn(current: Float, delta: Float): Float = (((current + delta) % 360f) + 360f) % 360f

    /** Sets the angle (0..359 degrees) of a text or photo overlay. */
    fun setRotation(id: Long, degrees: Float) {
        updateOverlay(id) { o ->
            val r = turn(0f, degrees)
            when (o) {
                is TextOverlay -> o.copy(rotation = r)
                is ImageOverlay -> o.copy(rotation = r)
            }
        }
    }

    /** Sets a photo overlay's width and/or height; with "keep ratio" the other side follows. */
    fun setImageSize(id: Long, width: Float? = null, height: Float? = null) {
        updateOverlay(id) { o ->
            if (o !is ImageOverlay) return@updateOverlay o
            val b = base
            val ratio = if (b != null) o.bitmap.width * b.height / (o.bitmap.height * b.width.toFloat()) else 1f
            var w = width ?: o.wFrac
            var h = height ?: o.hFrac
            if (o.keepRatio) {
                if (width != null) h = w / ratio else if (height != null) w = h * ratio
            }
            o.copy(wFrac = w.coerceIn(0.02f, 2f), hFrac = h.coerceIn(0.02f, 2f))
        }
    }

    /** Burns the overlays into the bitmap (needed before the picture's shape changes). */
    private fun bakeOverlays() {
        val b = base ?: return
        if (overlays.isEmpty()) return
        val list = overlays.toList()
        overlays.clear()
        selectedOverlay = null
        updateBase(Overlays.burn(b, list))
    }

    /** Every change of [base] goes through here so the Magic Colour result never goes stale. */
    private fun updateBase(b: Bitmap?) {
        base = b
        if (magicOn) startMagic() else { magicJob?.cancel(); magic = null }
    }

    fun setMagic(on: Boolean) {
        if (on == magicOn) return
        magicOn = on
        if (on) filter = filter.copy(grayscale = false)
        if (on) startMagic() else { magicJob?.cancel(); magicBusy = false; magic = null }
    }

    fun setScanFilter(kind: ScanFilter) {
        if (magicOn && scanFilter == kind) return
        scanFilter = kind
        if (magicOn) startMagic() else setMagic(true)
    }

    fun setGrayscale(on: Boolean) {
        if (on) setMagic(false)
        filter = filter.copy(grayscale = on)
    }

    fun setMagicStrength(v: Float) { magicStrength = v.coerceIn(0f, 1f) }

    private fun startMagic() {
        val src = base ?: return
        val kind = scanFilter
        magicJob?.cancel()
        magic = null
        magicBusy = true
        magicJob = viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                try {
                    MagicColor.apply(src, kind)
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
            if (base === src && magicOn) {
                magic = result
                if (result == null) magicOn = false // not enough memory: fall back to the original
            }
            magicBusy = false
        }
    }

    fun setBrightness(v: Float) { filter = filter.copy(brightness = v) }
    fun setContrast(v: Float) { filter = filter.copy(contrast = v) }
    fun setSaturation(v: Float) { filter = filter.copy(saturation = v) }
    fun resetFilter() {
        filter = FilterState()
        setMagic(false)
    }

    fun undo() {
        if (strokes.isNotEmpty()) {
            strokes.removeAt(strokes.lastIndex)
            return
        }
        if (overlays.isNotEmpty()) {
            removeOverlay(overlays.last().id)
            return
        }
        undoStack.removeLastOrNull()?.let { updateBase(it) }
        canUndo = undoStack.isNotEmpty()
    }

    /** Renders the final bitmap (geometry + strokes + colour adjustments) off the main thread. */
    suspend fun render(): Bitmap? {
        commitStrokes()
        val src = base ?: return null
        val f = filter
        if (magicOn) magicJob?.join()
        val over = if (magicOn) magic else null
        val strength = magicStrength
        val layers = overlays.toList()
        return withContext(Dispatchers.Default) {
            val mixed = when {
                over == null -> src
                strength >= 0.99f -> over
                else -> MagicColor.blend(src, over, strength)
            }
            val coloured = if (f.isIdentity) mixed else BitmapOps.applyFilter(mixed, f.matrix())
            if (layers.isEmpty()) coloured else Overlays.burn(coloured, layers)
        }
    }

    fun setSaving(v: Boolean) { saving = v }
}
