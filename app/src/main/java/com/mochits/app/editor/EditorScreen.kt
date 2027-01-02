package com.mochits.app.editor
import com.mochits.app.util.Logger

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.provider.OpenableColumns
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
import com.mochits.app.text.snapToWords
import com.mochits.app.text.splitToRuns
import androidx.compose.ui.text.style.TextOverflow
import com.mochits.app.font.FontItem
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.DashPathEffect
import android.graphics.Paint as AndroidPaint
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.mochits.app.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.mochits.app.model.EditorPanel
import com.mochits.app.model.Layer
import com.mochits.app.model.MaskToolMode
import com.mochits.app.model.ColorStop
import com.mochits.app.model.LayerBlendMode
import com.mochits.app.model.RadialBlurMode
import com.mochits.app.model.StrokeSpec
import com.mochits.app.model.TextStyleConfig
import com.mochits.app.model.TexturePreset
import com.mochits.app.imaging.Perspective
import androidx.documentfile.provider.DocumentFile
import com.mochits.app.text.TextRenderer
import com.mochits.app.ui.color.CustomColorPanel
import com.mochits.app.ui.color.ColorUtils
import com.mochits.app.settings.DownloadErrorDialog
import com.mochits.app.ui.theme.Dimens
import com.mochits.app.ui.theme.Spacing
import java.io.File
import kotlin.math.roundToInt

private enum class TextHandleType {
    RESIZE, ROTATE, DELETE, STRETCH_V, STRETCH_H, BODY_MOVE
}

/**
 * Fraction of the window height treated as the soft keyboard when the
 * platform consumes IME insets (decor-fits-system-windows mode).
 */
private const val KEYBOARD_HEIGHT_FRACTION = 0.15f

/** Batas ukuran huruf, dipakai slider dan handle resize agar konsisten. */
private const val MIN_FONT_SIZE = 8f
private const val MAX_FONT_SIZE = 600f

/**
 * Bounding box of a text layer in canvas-viewport pixels, including rotation.
 * Rotation happens around the layer bounds center, matching the selection frame.
 */
private fun textLayerScreenBounds(
    bounds: RectF,
    rotationDeg: Float,
    scale: Float,
    offsetX: Float,
    offsetY: Float
): RectF {
    if (rotationDeg == 0f) {
        return RectF(
            bounds.left * scale + offsetX,
            bounds.top * scale + offsetY,
            bounds.right * scale + offsetX,
            bounds.bottom * scale + offsetY
        )
    }
    val centerX = bounds.centerX()
    val centerY = bounds.centerY()
    val rad = Math.toRadians(rotationDeg.toDouble())
    val cosA = kotlin.math.cos(rad).toFloat()
    val sinA = kotlin.math.sin(rad).toFloat()
    val corners = arrayOf(
        bounds.left to bounds.top,
        bounds.right to bounds.top,
        bounds.right to bounds.bottom,
        bounds.left to bounds.bottom
    )
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for ((px, py) in corners) {
        val dx = px - centerX
        val dy = py - centerY
        val sx = (centerX + dx * cosA - dy * sinA) * scale + offsetX
        val sy = (centerY + dx * sinA + dy * cosA) * scale + offsetY
        if (sx < minX) minX = sx
        if (sx > maxX) maxX = sx
        if (sy < minY) minY = sy
        if (sy > maxY) maxY = sy
    }
    return RectF(minX, minY, maxX, maxY)
}

/**
 * Minimal shift on one axis so [start]..[end] fits inside 0..viewport with
 * [margin] on both sides. Content larger than the viewport aligns to the start.
 */
private fun visibilityShift(start: Float, end: Float, viewport: Float, margin: Float): Float {
    if (viewport <= margin * 2f) return 0f
    val available = viewport - margin * 2f
    val span = end - start
    return when {
        span >= available -> margin - start
        start < margin -> margin - start
        end > viewport - margin -> (viewport - margin) - end
        else -> 0f
    }
}

/**
 * Empat sudut quad perspektif dalam koordinat kanvas. [quad] null =
 * persegi penuh; rotasi teks ikut diputar (seperti frame seleksi).
 */
private fun perspCanvasCorners(
    quad: List<Float>?,
    box: RectF,
    rotationDeg: Float
): List<Offset> {
    val q = if (quad != null && quad.size == 8) quad
    else listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
    val cx = box.centerX()
    val cy = box.centerY()
    val rad = Math.toRadians(rotationDeg.toDouble())
    val cosA = kotlin.math.cos(rad)
    val sinA = kotlin.math.sin(rad)
    return (0 until 4).map { i ->
        val lx = box.left + q[i * 2].coerceIn(-0.5f, 1.5f) * box.width()
        val ly = box.top + q[i * 2 + 1].coerceIn(-0.5f, 1.5f) * box.height()
        if (rotationDeg == 0f) {
            Offset(lx, ly)
        } else {
            val dx = (lx - cx).toDouble()
            val dy = (ly - cy).toDouble()
            Offset(
                (cx + dx * cosA - dy * sinA).toFloat(),
                (cy + dx * sinA + dy * cosA).toFloat()
            )
        }
    }
}
/** Index titik terdekat dalam [radiusPx], atau -1 bila tidak ada. */
private fun hitTestPerspCorner(
    touchCanvas: Offset,
    corners: List<Offset>,
    radiusPx: Float
): Int {
    var best = -1
    var bestD = radiusPx * radiusPx
    for (i in corners.indices) {
        val dx = touchCanvas.x - corners[i].x
        val dy = touchCanvas.y - corners[i].y
        val d = dx * dx + dy * dy
        if (d <= bestD) {
            bestD = d
            best = i
        }
    }
    return best
}

/**
 * Titik grid mesh 4x4 dalam koordinat kanvas (rotasi teks diikuti).
 * [grid] null = grid seragam.
 */
private fun meshCanvasPoints(
    grid: List<Float>?,
    box: RectF,
    rotationDeg: Float
): List<Offset> {
    val n = com.mochits.app.imaging.Perspective.MESH_N
    val g = if (grid != null && grid.size == 2 * n * n) grid
    else com.mochits.app.imaging.Perspective.identityGrid()
    val cx = box.centerX()
    val cy = box.centerY()
    val rad = Math.toRadians(rotationDeg.toDouble())
    val cosA = kotlin.math.cos(rad)
    val sinA = kotlin.math.sin(rad)
    return (0 until n * n).map { k ->
        val lx = box.left + g[k * 2].coerceIn(-0.5f, 1.5f) * box.width()
        val ly = box.top + g[k * 2 + 1].coerceIn(-0.5f, 1.5f) * box.height()
        if (rotationDeg == 0f) {
            Offset(lx, ly)
        } else {
            val dx = (lx - cx).toDouble()
            val dy = (ly - cy).toDouble()
            Offset(
                (cx + dx * cosA - dy * sinA).toFloat(),
                (cy + dx * sinA + dy * cosA).toFloat()
            )
        }
    }
}

private fun handleAnchors(bounds: RectF, scale: Float): List<Pair<TextHandleType, Offset>> {
    // Gap pill stretch dibuat lebih besar dari radius ikon resize (24/scale)
    // agar jangkar tidak tumpang tindih pada kotak teks kecil/baru.
    val gap = 40f / scale
    return listOf(
        TextHandleType.DELETE to Offset(bounds.left, bounds.top),
        TextHandleType.ROTATE to Offset(bounds.right, bounds.top),
        TextHandleType.RESIZE to Offset(bounds.right, bounds.bottom),
        TextHandleType.STRETCH_V to Offset(bounds.centerX(), bounds.bottom + gap),
        TextHandleType.STRETCH_H to Offset(bounds.right + gap, bounds.centerY())
    )
}

private fun hitTestTextHandles(
    touchCanvas: Offset,
    layer: Layer.TextLayer,
    bounds: RectF,
    scale: Float
): TextHandleType? = hitTestRotatedHandles(touchCanvas, layer.rotation, bounds, scale)

/** Hit-test handle serupa [hitTestTextHandles], generik rotasi derajat —
 * dipakai kotak teks dan layer gambar. */
private fun hitTestRotatedHandles(
    touchCanvas: Offset,
    rotationDeg: Float,
    bounds: RectF,
    scale: Float
): TextHandleType? {
    val cx = bounds.centerX()
    val cy = bounds.centerY()
    val rad = Math.toRadians(-rotationDeg.toDouble())
    val cosA = kotlin.math.cos(rad)
    val sinA = kotlin.math.sin(rad)
    val dx = (touchCanvas.x - cx).toDouble()
    val dy = (touchCanvas.y - cy).toDouble()
    val local = Offset(
        (cx + (dx * cosA - dy * sinA)).toFloat(),
        (cy + (dx * sinA + dy * cosA)).toFloat()
    )

    val slop = 48f / scale
    val anchors = handleAnchors(bounds, scale)

    // Handle sudut (DELETE/ROTATE/RESIZE) diberi bonus ~12 screen-px agar
    // menang saat hasil seri: pada teks baru yang kecil, radius slop mencakup
    // RESIZE sekaligus pill STRETCH, dan jarak-mentah bisa salah memilih
    // STRETCH saat sentuhan sedikit meleset (efek: teks malah stretch, bukan
    // membesar). Tap yang benar-benar tepat di pill tetap menang karena
    // jarak pill-stretch ke sudut jauh lebih besar dari bonus ini.
    val cornerBonus = 12f / scale
    val cornerTypes = setOf(TextHandleType.DELETE, TextHandleType.ROTATE, TextHandleType.RESIZE)

    return anchors
        .map { (type, pos) ->
            val dist = (local - pos).getDistance()
            val adjusted = if (type in cornerTypes) dist - cornerBonus else dist
            Triple(type, dist, adjusted)
        }
        .filter { it.second <= slop }
        .minByOrNull { it.third }
        ?.first
}
private fun isPointInsideTextLayer(
    layer: Layer.TextLayer,
    touchCanvasPt: Offset,
    textRenderer: TextRenderer
): Boolean {
    val bounds = textRenderer.getTextBounds(layer)
    val paddedBounds = RectF(bounds.left - 16f, bounds.top - 16f, bounds.right + 16f, bounds.bottom + 16f)
    if (layer.rotation == 0f) {
        return paddedBounds.contains(touchCanvasPt.x, touchCanvasPt.y)
    } else {
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        val rad = Math.toRadians(-layer.rotation.toDouble())
        val cosA = kotlin.math.cos(rad)
        val sinA = kotlin.math.sin(rad)
        val dx = (touchCanvasPt.x - cx).toDouble()
        val dy = (touchCanvasPt.y - cy).toDouble()
        val unrotatedX = (cx + dx * cosA - dy * sinA).toFloat()
        val unrotatedY = (cy + dx * sinA + dy * cosA).toFloat()
        return paddedBounds.contains(unrotatedX, unrotatedY)
    }
}

/**
 * Hit-test layer gambar: titik di dalam kotak konten TERSKALA (scaleX/scaleY)
 * dengan pivot kiri-atas x/y, sadar ROTASI di sekitar pusat kotak, plus
 * toleransi jari 16px. Box warp/perspektif diabaikan (v1).
 */
private fun isPointInsideImageLayer(
    layer: Layer.ImageLayer,
    touchCanvasPt: Offset,
    bitmapW: Float,
    bitmapH: Float
): Boolean {
    val w = bitmapW * layer.scaleX
    val h = bitmapH * layer.scaleY
    val padded = RectF(
        layer.x - 16f, layer.y - 16f,
        layer.x + w + 16f, layer.y + h + 16f
    )
    if (layer.rotation == 0f) {
        return padded.contains(touchCanvasPt.x, touchCanvasPt.y)
    }
    val cx = layer.x + w / 2f
    val cy = layer.y + h / 2f
    val rad = Math.toRadians(-layer.rotation.toDouble())
    val cosA = kotlin.math.cos(rad)
    val sinA = kotlin.math.sin(rad)
    val dx = (touchCanvasPt.x - cx).toDouble()
    val dy = (touchCanvasPt.y - cy).toDouble()
    val unrotatedX = (cx + dx * cosA - dy * sinA).toFloat()
    val unrotatedY = (cy + dx * sinA + dy * cosA).toFloat()
    return unrotatedX >= padded.left && unrotatedX <= padded.right &&
        unrotatedY >= padded.top && unrotatedY <= padded.bottom
}


private fun performExportToTreeUri(
    context: android.content.Context,
    viewModel: EditorViewModel,
    treeUri: android.net.Uri,
    saveName: String,
    selectedFormat: String,
    exportQuality: Float
) {
    val ext = selectedFormat.lowercase()
    val mimeType = when (selectedFormat.uppercase()) {
        "JPEG", "JPG" -> "image/jpeg"
        "WEBP" -> "image/webp"
        else -> "image/png"
    }

    val docTree = DocumentFile.fromTreeUri(context, treeUri)
    if (docTree == null || !docTree.canWrite()) {
        android.widget.Toast.makeText(context, "Tidak dapat menulis ke folder tujuan", android.widget.Toast.LENGTH_SHORT).show()
        return
    }

    docTree.findFile("$saveName.$ext")?.delete()

    val createdFile = docTree.createFile(mimeType, "$saveName.$ext")
    if (createdFile?.uri != null) {
        val tempFile = File(context.cacheDir, "temp_export_${System.currentTimeMillis()}.$ext")

        try {
            val compressFormat = when (selectedFormat.uppercase()) {
                "JPEG", "JPG" -> android.graphics.Bitmap.CompressFormat.JPEG
                "WEBP" -> if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    android.graphics.Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    android.graphics.Bitmap.CompressFormat.WEBP
                }
                else -> android.graphics.Bitmap.CompressFormat.PNG
            }

            viewModel.exportProject(tempFile, compressFormat, exportQuality.toInt()) { success ->
                if (success && tempFile.exists() && tempFile.length() > 0) {
                    try {
                        context.contentResolver.openFileDescriptor(createdFile.uri, "w")?.use { pfd ->
                            java.io.FileOutputStream(pfd.fileDescriptor).use { output ->
                                tempFile.inputStream().use { input ->
                                    val buffer = ByteArray(8192)
                                    var bytesRead: Int
                                    while (input.read(buffer).also { bytesRead = it } != -1) {
                                        output.write(buffer, 0, bytesRead)
                                    }
                                    output.flush()
                                }
                            }
                        }
                        android.widget.Toast.makeText(context, "Berhasil diekspor!", android.widget.Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        com.mochits.app.util.Logger.e("Export copy error: ${e.message}", e)
                        android.widget.Toast.makeText(context, "Gagal menyalin file: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
                        createdFile.delete()
                    } finally {
                        tempFile.delete()
                    }
                } else {
                    android.widget.Toast.makeText(context, "Gagal membuat file export", android.widget.Toast.LENGTH_SHORT).show()
                    createdFile.delete()
                    tempFile.delete()
                }
            }
        } catch (e: Exception) {
            com.mochits.app.util.Logger.e("Export error: ${e.message}", e)
            android.widget.Toast.makeText(context, "Error: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            tempFile.delete()
        }
    } else {
        android.widget.Toast.makeText(context, "Gagal membuat file di folder tujuan", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    onNavigateBack: () -> Unit,
    viewModel: EditorViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val project by viewModel.project.collectAsState()
    val baseBitmap by viewModel.baseBitmap.collectAsState()
    val layers by viewModel.layers.collectAsState()
    val selectedLayerId by viewModel.selectedLayerId.collectAsState()
    val perspEditId by viewModel.perspEditId.collectAsState()
    val meshEditId by viewModel.meshEditId.collectAsState()
    val activePanel by viewModel.activePanel.collectAsState()
    val maskToolMode by viewModel.maskToolMode.collectAsState()
    val brushSize by viewModel.brushSize.collectAsState()
    val magicWandTolerance by viewModel.magicWandTolerance.collectAsState()
    val magicWandExpand by viewModel.magicWandExpand.collectAsState()
    val wandSeedColor by viewModel.lastWandSeed.collectAsState()
    val isProcessingInpaint by viewModel.isProcessingInpaint.collectAsState()
    val selectedInpaintModel by viewModel.selectedInpaintModel.collectAsState()
    val isDownloadingLaMaModel by viewModel.isDownloadingLaMaModel.collectAsState()
    val lamaDownloadProgress by viewModel.lamaDownloadProgress.collectAsState()
    val userMessage by viewModel.userMessage.collectAsState()
    val historyRevision by viewModel.historyRevision.collectAsState()
val defaultTextStyle by viewModel.defaultTextStyle.collectAsState()
val defaultTextShape by viewModel.defaultTextShape.collectAsState()
val stylePresets by viewModel.stylePresets.collectAsState()
val pinnedPresetIds by viewModel.pinnedPresetIds.collectAsState()
val allFonts by viewModel.allFonts.collectAsState()
val favoriteFontKeys by viewModel.favoriteFontKeys.collectAsState()
val imageEffectRevision by viewModel.imageEffectRevision.collectAsState()
    val editorSettingsRepo = remember { com.mochits.app.settings.EditorSettingsRepository(context) }
    val snapToCenter by editorSettingsRepo.snapToCenter.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val scriptQueue by viewModel.scriptQueue.collectAsState()

    // Picker simpan bundel .mts proyek ini.
    val bundleExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                viewModel.exportBundleToUri(uri)
            }
        }
    }

    // Picker file script TL (.txt / .docx).
    val scriptFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = getFileNameFromUri(context, uri)
            viewModel.loadScriptFile(uri, name)
        }
    }
    val isEyedropperActive by viewModel.isEyedropperActive.collectAsState()
    val eyedropperCanvasPt by viewModel.eyedropperCanvasPt.collectAsState()
    val sampledColorPreview by viewModel.sampledColorPreview.collectAsState()
    val isLoadingImage by viewModel.isLoadingImage.collectAsState()
    val lastDownloadError by viewModel.lamaModelManager.lastDownloadError.collectAsState()
    var showDownloadErrorDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isDownloadingLaMaModel) {
        if (!isDownloadingLaMaModel && lastDownloadError != null && !viewModel.lamaModelManager.isModelDownloaded()) {
            showDownloadErrorDialog = true
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.flushToDisk()
            } else if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.ensureBaseBitmapLoaded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(userMessage) {
        userMessage?.let { msg ->
            val result = snackbarHostState.showSnackbar(
                message = msg.text,
                actionLabel = if (msg.detail != null) "Detail" else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && msg.detail != null) {
                snackbarHostState.showSnackbar(msg.detail, duration = SnackbarDuration.Long)
            }
            viewModel.clearUserMessage()
        }
    }

    val textRenderer = remember(allFonts) {        TextRenderer(context).apply {
            customFontPathResolver = { name ->
                allFonts.find { it.name == name }?.filePath
                    ?: allFonts.find { it.name.equals(name, ignoreCase = true) }?.filePath
            }
        }
    }
    // Samakan resolver font untuk jalur ekspor (instance TextRenderer terpisah).
    LaunchedEffect(allFonts) {
        viewModel.exportFontLookup = { name ->
            allFonts.find { it.name == name }?.filePath
                ?: allFonts.find { it.name.equals(name, ignoreCase = true) }?.filePath
        }
    }
    var triggerRedraw by remember { mutableIntStateOf(0) }
    // Whether the erase mask currently holds a selection. Updated only on
    // mask-mutating events (never per-recompose: hasMask() scans the bitmap).
    var hasMaskState by remember { mutableStateOf(false) }
    var isProcessingMagicWand by remember { mutableStateOf(false) }
    // Overlay wand hanya bila proses >400ms (operasi cepat tak berkedip).
    var showWandOverlay by remember { mutableStateOf(false) }
    LaunchedEffect(isProcessingMagicWand) {
        if (isProcessingMagicWand) {
            kotlinx.coroutines.delay(400)
            showWandOverlay = true
        } else {
            showWandOverlay = false
        }
    }
    fun refreshMaskState() {
        hasMaskState = viewModel.maskSelectionTools?.hasMask() == true
    }
    // Ketuk saat sibuk dibuang (seperti dulu): antrean tap basi justru
    // menimbulkan seleksi basi di titik lama setelah undo/geser.
    // Ketuk wand yang antre: titik + epoch mask saat antre.
    var queuedWandTap by remember { mutableStateOf<Pair<Offset, Long>?>(null) }
    fun launchWandTap(canvasPt: Offset) {
        val startTol = magicWandTolerance
        val startExp = magicWandExpand.toInt()
        isProcessingMagicWand = true
        coroutineScope.launch(Dispatchers.Default) {
            try {
                viewModel.saveUndoSnapshot()
                // Flatten + flood dalam satu lock VM (anti recycle tengah jalan).
                val wandRes = viewModel.runMagicWand(
                    point = canvasPt,
                    tolerance = startTol,
                    expandPixels = startExp
                )
                if (!wandRes.ok) {
                    viewModel.rollbackUndoSnapshot()
                }
                withContext(Dispatchers.Main) {
                    refreshMaskState()
                    triggerRedraw++
                }
            } catch (t: Throwable) {
                com.mochits.app.util.Logger.e("Magic wand gagal: ${t.message}", t)
            } finally {
                isProcessingMagicWand = false
                // Tap yang antre saat sibuk dijalankan bila mask belum
                // berubah (undo/redo/pindah panel membatalkannya).
                val q = queuedWandTap
                queuedWandTap = null
                if (q != null && q.second == viewModel.maskEpoch) {
                    launchWandTap(q.first)
                }
            }
        }
    }
    // Re-sync the erase status hint whenever the erase panel opens (mask may
    // have changed via undo/redo while another panel was active).
    // Pindah panel membatalkan tap wand yang antre.
    LaunchedEffect(activePanel) {
        queuedWandTap = null
        if (activePanel == EditorPanel.ERASE || activePanel == EditorPanel.MASK || activePanel == EditorPanel.INPAINT) {
            refreshMaskState()
        }
    }

    // Inpaint clears the mask on success: refresh the hint when it finishes.
    LaunchedEffect(isProcessingInpaint) {
        if (!isProcessingInpaint) {
            refreshMaskState()
        }
    }

    // Dialog & Dropdown Menu States
    var showAddMenu by remember { mutableStateOf(false) }
    // Panel yang diciutkan (minimize seperti dulu: tinggal baris judul).
    var collapsedPanels by remember { mutableStateOf(setOf<EditorPanel>()) }
    fun togglePanelCollapse(panel: EditorPanel) {
        collapsedPanels = if (panel in collapsedPanels) collapsedPanels - panel else collapsedPanels + panel
    }
    var showAddTextDialog by remember { mutableStateOf(false) }
    var newTextValue by remember { mutableStateOf("") }
    var newTextShape by remember { mutableStateOf(com.mochits.app.model.TextContainerShape.BOX) }
    var currentViewportW by remember { mutableFloatStateOf(1080f) }
    var currentViewportH by remember { mutableFloatStateOf(1920f) }

    var showExportDialog by remember { mutableStateOf(false) }
    var outputFileName by remember { mutableStateOf(project?.title ?: "export") }
    var projectTitleName by remember { mutableStateOf(project?.title ?: "") }
    var selectedFormat by remember { mutableStateOf("PNG") }
    var exportQuality by remember { mutableFloatStateOf(100f) }

    LaunchedEffect(project?.title) {
        project?.title?.let { title ->
            if (outputFileName.isBlank() || outputFileName == "export") {
                outputFileName = title
            }
            projectTitleName = title
        }
    }

    var pendingExportSaveName by remember { mutableStateOf<String?>(null) }
    var pendingExportFormat by remember { mutableStateOf("PNG") }
    var pendingExportQuality by remember { mutableFloatStateOf(100f) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) {
            // Picker cancelled: drop stale pending export or the next flow reuses it.
            pendingExportSaveName = null
            return@rememberLauncherForActivityResult
        }
        uri.let { pickedUri ->
            viewModel.saveExportFolderUri(pickedUri)
            val pendingName = pendingExportSaveName
            if (pendingName != null) {
                performExportToTreeUri(
                    context = context,
                    viewModel = viewModel,
                    treeUri = pickedUri,
                    saveName = pendingName,
                    selectedFormat = pendingExportFormat,
                    exportQuality = pendingExportQuality
                )
                pendingExportSaveName = null
            }
        }
    }

    // Image Picker Launchers
    val baseImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            val inputStream = context.contentResolver.openInputStream(it)
            val bmp = BitmapFactory.decodeStream(inputStream)
            bmp?.let { loadedBmp ->
                viewModel.saveUndoSnapshot()
                viewModel.setBaseImage(loadedBmp)
            }
        }
    }

    val addImageLayerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            val inputStream = context.contentResolver.openInputStream(it)
            val bmp = BitmapFactory.decodeStream(inputStream)
            bmp?.let { loadedBmp ->
                viewModel.addImageLayer(loadedBmp)
            }
        }
    }



        val fontImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val fileName = getFileNameFromUri(context, uri)
                val result = viewModel.fontRepository.importCustomFont(uri, fileName)
                if (result.isSuccess) {
                    Toast.makeText(context, "Font kustom berhasil diimpor", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, result.exceptionOrNull()?.message ?: "Gagal mengimpor font", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    var shouldFocusTextField by remember { mutableStateOf(false) }
    var isNavigatingBack by remember { mutableStateOf(false) }

    androidx.activity.compose.BackHandler(enabled = !isNavigatingBack) {
        if (!isNavigatingBack) {
            isNavigatingBack = true
            // Tunggu save selesai dulu: navigasi langsung = teks terakhir hilang.
            coroutineScope.launch {
                try {
                    viewModel.flushBlocking()
                } finally {
                    onNavigateBack()
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (!isNavigatingBack) {
                                isNavigatingBack = true
                                coroutineScope.launch {
                                    try {
                                        viewModel.flushBlocking()
                                    } finally {
                                        onNavigateBack()
                                    }
                                }
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    // Undo Button
                    IconButton(
                        onClick = {
                            viewModel.undo()
                            refreshMaskState()
                        },
                        enabled = canUndo
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Urungkan")
                    }
                    // Redo Button
                    IconButton(
                        onClick = {
                            viewModel.redo()
                            refreshMaskState()
                        },
                        enabled = canRedo
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Ulangi")
                    }
                    // Script TL Button (panel bawah)
                    IconButton(
                        onClick = {
                            viewModel.setActivePanel(
                                if (activePanel == EditorPanel.SCRIPT) EditorPanel.NONE else EditorPanel.SCRIPT
                            )
                        }
                    ) {
                        Icon(
                            Icons.Default.List,
                            contentDescription = "Script TL",
                            tint = if (activePanel == EditorPanel.SCRIPT) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    // Add Menu (+)
                    Box {
                        IconButton(onClick = { showAddMenu = true }) {
                            Icon(Icons.Default.Add, contentDescription = "Tambah Layer")
                        }
                        DropdownMenu(
                            expanded = showAddMenu,
                            onDismissRequest = { showAddMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Tambah Teks") },
                                leadingIcon = { Icon(Icons.Default.TextFields, contentDescription = null) },
                                onClick = {
                                    showAddMenu = false
                                    showAddTextDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Tambah Gambar") },
                                leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) },
                                onClick = {
                                    showAddMenu = false
                                    addImageLayerLauncher.launch("image/*")
                                }
                            )
                        }
                    }
                    // Layers Shortcut Button (satu-satunya jalan ke panel Layers)
                    IconButton(onClick = { viewModel.setActivePanel(EditorPanel.LAYERS) }) {
                        Icon(Icons.Default.Layers, contentDescription = "Layers")
                    }
                    // Save As / Rename Menu
                    IconButton(onClick = { showExportDialog = true }) {
                        Icon(Icons.Default.Save, contentDescription = "Simpan")
                    }
                }
            )
        },
        bottomBar = {
            Column {
                when (activePanel) {
                    EditorPanel.ERASE, EditorPanel.MASK, EditorPanel.INPAINT -> EraseToolPanel(
                        mode = maskToolMode,
                        brushSize = brushSize,
                        magicWandTolerance = magicWandTolerance,
                        magicWandExpand = magicWandExpand,
                        selectedModel = selectedInpaintModel,
                        isProcessing = isProcessingInpaint || isProcessingMagicWand,
                        isDownloading = isDownloadingLaMaModel,
                        downloadProgress = lamaDownloadProgress,
                        hasMask = hasMaskState,
                        onModeSelected = {
                            // Mask dipertahankan: ganti alat tidak menghapus seleksi.
                            viewModel.setMaskToolMode(it)
                        },
                        onModelSelected = { viewModel.setInpaintModel(it) },
                        onSizeChange = { viewModel.setBrushSize(it) },
                        onToleranceChange = { viewModel.setMagicWandTolerance(it) },
                        onExpandChange = {
                            viewModel.setMagicWandExpand(it)
                            triggerRedraw++
                        },
                        seedColor = wandSeedColor,
                        onClear = {
                            viewModel.saveUndoSnapshot()
                            viewModel.maskSelectionTools?.clearMask()
                            hasMaskState = false
                            triggerRedraw++
                        },
                        onInvert = {
                            viewModel.saveUndoSnapshot()
                            viewModel.maskSelectionTools?.invertMask()
                            refreshMaskState()
                            triggerRedraw++
                        },
                        onRunErase = {
                            viewModel.runEraseInpaint()
                            triggerRedraw++
                        },
                        isCollapsed = EditorPanel.ERASE in collapsedPanels,
                        onToggleCollapse = { togglePanelCollapse(EditorPanel.ERASE) }
                    )
                    EditorPanel.TEXT -> Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        TextToolPanel(
                            selectedLayer = layers.find { it.id == selectedLayerId } as? Layer.TextLayer,
                            defaultStyle = defaultTextStyle,
                            defaultShape = defaultTextShape,
                            onAddText = { text, shape -> viewModel.addTextLayer(text, shape = shape, viewportWidth = currentViewportW, viewportHeight = currentViewportH) },
                            onUpdateTextContent = { text -> viewModel.updateSelectedTextContent(text, saveUndo = false) },
                            onEditStart = { viewModel.saveUndoSnapshot() },
                            onRequestAutosave = { viewModel.autoSave() },
                            historyRevision = historyRevision,
                            onUpdateStyle = { style, saveUndo -> viewModel.updateSelectedTextLayerStyle(style, saveUndo = saveUndo) },
                            onUpdateContainerShape = { shape -> viewModel.updateSelectedTextLayerContainerShape(shape) },
                            onCapitalizationTransform = { transformType -> viewModel.applyCapitalizationTransform(transformType) },
                            autoFocus = shouldFocusTextField,
                            onFocused = { shouldFocusTextField = false },
                            allFonts = allFonts,
                            onApplySpan = { s, e, fn, fst, fs, tc, saveUndo -> viewModel.applySpanStyle(s, e, fn, fst, fs, tc, saveUndo) },
                            onClearSpan = { s, e -> viewModel.clearSpanStyle(s, e) },
                            onStartEyedropper = { cb -> viewModel.startEyedropper(cb) },
                            isCollapsed = EditorPanel.TEXT in collapsedPanels,
                            onToggleCollapse = { togglePanelCollapse(EditorPanel.TEXT) }
                        )
                    }
                    EditorPanel.FONT -> FontToolPanel(
                        allFonts = allFonts,
                        selectedLayer = layers.find { it.id == selectedLayerId } as? Layer.TextLayer,
                        defaultStyle = defaultTextStyle,
                        onUpdateStyle = { style, saveUndo -> viewModel.updateSelectedTextLayerStyle(style, saveUndo = saveUndo) },
                        onImportCustomFont = { fontImportLauncher.launch("*/*") },
                        onSliderDragStart = { viewModel.onSliderDragStart() },
                        onSliderDragEnd = { viewModel.onSliderDragEnd() },
                        favoriteKeys = favoriteFontKeys,
                        onToggleFavorite = { key -> viewModel.toggleFontFavorite(key) },
                        isCollapsed = EditorPanel.FONT in collapsedPanels,
                        onToggleCollapse = { togglePanelCollapse(EditorPanel.FONT) }
                    )
                    EditorPanel.STYLE -> StylePresetPanel(
                        presets = stylePresets,
                        selectedLayer = layers.find { it.id == selectedLayerId } as? Layer.TextLayer,
                        onApplyPreset = { preset -> viewModel.applyStylePreset(preset) },
                        onSavePreset = { name -> viewModel.saveStylePreset(name) },
                        onDeletePreset = { id -> viewModel.deleteStylePreset(id) },
                        onDeleteAllBuiltIns = { viewModel.deleteAllBuiltInPresets() },
                        pinnedIds = pinnedPresetIds.toSet(),
                        onTogglePin = { id -> viewModel.togglePinnedPreset(id) },
                        isCollapsed = EditorPanel.STYLE in collapsedPanels,
                        onToggleCollapse = { togglePanelCollapse(EditorPanel.STYLE) }
                    )
                    EditorPanel.EFFECT -> EffectToolPanel(
                        selectedLayer = layers.find { it.id == selectedLayerId },
                        onUpdateOpacity = { opacity, saveUndo -> viewModel.updateSelectedLayerOpacity(opacity, saveUndo = saveUndo) },
                        onUpdateStyle = { style, saveUndo -> viewModel.updateSelectedTextLayerStyle(style, saveUndo = saveUndo) },
                        onSliderDragStart = { viewModel.onSliderDragStart() },
                        onSliderDragEnd = { viewModel.onSliderDragEnd() },
                        onStartEyedropper = { onColorSelected -> viewModel.startEyedropper(onColorSelected) },
                        onUpdateImageLayer = { updated, saveUndo -> viewModel.updateImageLayer(updated, saveUndo) },
                        onUpdateBlendMode = { viewModel.updateSelectedLayerBlendMode(it) },
                        onImportTexture = { uri ->
                            viewModel.importTextureAsset(uri) { name ->
                                if (name != null) {
                                    val sel = viewModel.layers.value
                                        .firstOrNull { it.id == viewModel.selectedLayerId.value }
                                    when (sel) {
                                        is Layer.TextLayer -> {
                                            val st = sel.style
                                            viewModel.updateSelectedTextLayerStyle(
                                                st.copy(
                                                    texturePreset = com.mochits.app.model.TexturePreset.CUSTOM,
                                                    textureAsset = name,
                                                    textureStrength = if (st.textureStrength > 0f) st.textureStrength else 0.6f
                                                ),
                                                true
                                            )
                                        }
                                        is Layer.ImageLayer -> {
                                            viewModel.updateImageLayer(
                                                sel.copy(
                                                    texturePreset = com.mochits.app.model.TexturePreset.CUSTOM,
                                                    textureAsset = name,
                                                    textureStrength = if (sel.textureStrength > 0f) sel.textureStrength else 0.6f
                                                ),
                                                true
                                            )
                                        }
                                        else -> {}
                                    }
                                }
                            }
                        },
                        perspEditId = perspEditId,
                        onTogglePerspEdit = { id ->
                            viewModel.setPerspEdit(if (viewModel.perspEditId.value == id) null else id)
                        },
                        onResetPerspective = { viewModel.resetPerspective(it) },
                        onClearPerspEdit = { viewModel.setPerspEdit(null) },
                        meshEditId = meshEditId,
                        onToggleMeshEdit = { id ->
                            viewModel.setMeshEdit(if (viewModel.meshEditId.value == id) null else id)
                        },
                        onResetMesh = { viewModel.resetMesh(it) },
                        onClearMeshEdit = { viewModel.setMeshEdit(null) },
                        isCollapsed = EditorPanel.EFFECT in collapsedPanels,
                        onToggleCollapse = { togglePanelCollapse(EditorPanel.EFFECT) }
                    )
                    EditorPanel.LAYERS -> LayersToolPanel(
                        layers = layers,
                        selectedId = selectedLayerId,
                        onSelectLayer = { viewModel.selectLayer(it) },
                        onMoveLayer = { id, dir -> viewModel.moveLayer(id, dir) },
                        onToggleVisibility = { viewModel.toggleLayerVisibility(it) },
                        onDeleteLayer = { viewModel.deleteLayer(it) },
                        onDuplicateLayer = { viewModel.duplicateLayer(it) },
                        onToggleClipping = { viewModel.toggleLayerClippingMask(it) },
                        onLoadBaseImage = { baseImagePickerLauncher.launch("image/*") },
                        onDuplicateBackground = { viewModel.duplicateBackground() },
                        isCollapsed = EditorPanel.LAYERS in collapsedPanels,
                        onToggleCollapse = { togglePanelCollapse(EditorPanel.LAYERS) },
                        backgroundLabel = baseBitmap?.let { "${it.width} x ${it.height}" } ?: ""
                    )
                    EditorPanel.SCRIPT -> ScriptPanel(
                        scriptQueue = scriptQueue,
                        hasSelection = selectedLayerId != null,
                        onLoadScriptFile = {
                            scriptFilePickerLauncher.launch(
                                arrayOf(
                                    com.mochits.app.script.ScriptFileReader.TXT_MIME,
                                    com.mochits.app.script.ScriptFileReader.DOCX_MIME
                                )
                            )
                        },
                        onApplyScriptLine = { viewModel.applyScriptCurrent() },
                        onSkipScriptLine = { viewModel.skipScriptLine() },
                        onScriptPage = { viewModel.setScriptPage(it) },
                        onScriptLine = { viewModel.setScriptLine(it) },
                        isCollapsed = EditorPanel.SCRIPT in collapsedPanels,
                        onToggleCollapse = { togglePanelCollapse(EditorPanel.SCRIPT) }
                    )
                    else -> {}
                }

                EditorBottomBarAutoHide(
                    activePanel = activePanel,
                    onPanelSelect = { viewModel.setActivePanel(it) }
                )
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .background(Color.DarkGray)
        ) {
            val canvasDensity = LocalDensity.current
            val viewportW = with(canvasDensity) { maxWidth.toPx() }
            val viewportH = with(canvasDensity) { maxHeight.toPx() }
            LaunchedEffect(viewportW, viewportH) {
                if (viewportW > 0f && viewportH > 0f) {
                    currentViewportW = viewportW
                    currentViewportH = viewportH
                }
            }
            // Saat panel bawah terbuka atau berubah tinggi, geser kanvas
            // secukupnya agar teks terpilih tetap terlihat di atas panel.
            LaunchedEffect(activePanel, selectedLayerId, viewportW, viewportH) {
                if (activePanel == EditorPanel.NONE || viewportW <= 0f || viewportH <= 0f) {
                    return@LaunchedEffect
                }
                val layer = viewModel.layers.value
                    .firstOrNull { it.id == viewModel.selectedLayerId.value } as? Layer.TextLayer
                    ?: return@LaunchedEffect
                val canvasState = viewModel.canvasState
                if (!canvasState.isTransformInitialized) return@LaunchedEffect
                val bounds = textRenderer.getTextBounds(layer)
                if (bounds.width() <= 0f || bounds.height() <= 0f) return@LaunchedEffect
                val screenBounds = textLayerScreenBounds(
                    bounds = bounds,
                    rotationDeg = layer.rotation,
                    scale = canvasState.scale,
                    offsetX = canvasState.offsetX,
                    offsetY = canvasState.offsetY
                )
                val margin = with(canvasDensity) { Spacing.md.toPx() }
                val shiftX = visibilityShift(screenBounds.left, screenBounds.right, viewportW, margin)
                val shiftY = visibilityShift(screenBounds.top, screenBounds.bottom, viewportH, margin)
                if (shiftX != 0f || shiftY != 0f) {
                    canvasState.updateTransform(
                        canvasState.scale,
                        canvasState.offsetX + shiftX,
                        canvasState.offsetY + shiftY
                    )
                    triggerRedraw++
                }
            }
            var lastTouchCanvasPt by remember { mutableStateOf(Offset.Zero) }
            var isMaskDrawingActive by remember { mutableStateOf(false) }
            var magicWandTouchStartPt by remember { mutableStateOf<Offset?>(null) }
            var magicWandMovedDistance by remember { mutableFloatStateOf(0f) }
            var isMagicWandPending by remember { mutableStateOf(false) }

            // NOTE: gesture handling below intentionally does NOT use a captured
            // selected-layer compose val (it would go stale inside pointerInput(Unit)).
            // It reads fresh state via viewModel.selectedLayerId/layers instead.

            var activeHandleType by remember { mutableStateOf<TextHandleType?>(null) }
            var initialDragDist by remember { mutableFloatStateOf(0f) }
            var initialFontSize by remember { mutableFloatStateOf(36f) }
            var initialTextRotation by remember { mutableFloatStateOf(0f) }
            var initialTouchAngle by remember { mutableFloatStateOf(0f) }
            var initialTextX by remember { mutableFloatStateOf(0f) }
            var initialTextY by remember { mutableFloatStateOf(0f) }
            var initialTextCenterX by remember { mutableFloatStateOf(0f) }
            var initialTextCenterY by remember { mutableFloatStateOf(0f) }
            var initialTouchCanvasPt by remember { mutableStateOf(Offset.Zero) }
            var initialBoxW by remember { mutableFloatStateOf(0f) }
            var initialBoxH by remember { mutableFloatStateOf(0f) }
            var initialMinW by remember { mutableFloatStateOf(30f) }
            var initialMinH by remember { mutableFloatStateOf(20f) }
            var initialBoundsLeft by remember { mutableFloatStateOf(0f) }
            var initialBoundsTop by remember { mutableFloatStateOf(0f) }
            // Initial layer gambar: skala & ukuran asli bitmap (handle box).
            var initialImageScaleX by remember { mutableFloatStateOf(1f) }
            var initialImageScaleY by remember { mutableFloatStateOf(1f) }
            var initialImageBmpW by remember { mutableFloatStateOf(1f) }
            var initialImageBmpH by remember { mutableFloatStateOf(1f) }
            // Garis panduan saat layer dijepit ke tengah kanvas.
            var snapGuideX by remember { mutableFloatStateOf(Float.NaN) }
            var snapGuideY by remember { mutableFloatStateOf(Float.NaN) }
            var deleteHandlePressTime by remember { mutableLongStateOf(0L) }
            var pendingDeleteLayerId by remember { mutableStateOf<String?>(null) }

            var lastTapTimestamp by remember { mutableLongStateOf(0L) }
            var lastTapLayerId by remember { mutableStateOf<String?>(null) }

            var pendingBodyMoveLayer by remember { mutableStateOf<Layer?>(null) }
            var initialTouchScreenPt by remember { mutableStateOf(Offset.Zero) }
            var isBodyMoveDragging by remember { mutableStateOf(false) }

            var panAccumulator by remember { mutableFloatStateOf(0f) }
            // Tap-vs-pan yang tahan jitter: jumlah jarak per-event (panAccumulator)
            // bisa jebol >10px hanya dari getar jari, apalagi di layar 120Hz.
            // Sebagai jaring pengaman, lacak juga simpangan MAKSIMUM dari titik
            // tekan; ketukan asli tidak pernah jauh dari titik tekannya.
            var gestureDownPt by remember { mutableStateOf(Offset.Zero) }
            var gestureMaxDisplacement by remember { mutableFloatStateOf(0f) }
            var gestureMultiTouch by remember { mutableStateOf(false) }

            val outlinePaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; isAntiAlias = true; color = AndroidColor.RED } }
            val maskPaintCache = remember { AndroidPaint().apply { colorFilter = android.graphics.PorterDuffColorFilter(AndroidColor.argb(64, 255, 0, 0), android.graphics.PorterDuff.Mode.SRC_IN) } }
            val lassoPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.RED; isAntiAlias = true } }
            val lassoPathCache = remember { android.graphics.Path() }
            val fillPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.FILL; isAntiAlias = true } }
            val strokePaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.WHITE; isAntiAlias = true } }
            val eyedropperPathCache = remember { android.graphics.Path() }
            val loupeBitmapPaint = remember { AndroidPaint().apply { isFilterBitmap = false; isAntiAlias = false } }
            val loupeRingDarkPaint = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.BLACK; isAntiAlias = true } }
            val alphaPaintCache = remember { AndroidPaint() }
            // Bitmap warp perspektif: upscale halus + alpha/tone per draw.
            val perspPaintCache = remember { AndroidPaint().apply { isFilterBitmap = true } }
            val boxPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.parseColor("#3F51B5") } }
            val handleFillPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.FILL; color = AndroidColor.WHITE } }
            val handleStrokePaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.parseColor("#3F51B5") } }
            val resizeFillPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.FILL; color = AndroidColor.parseColor("#3F51B5"); isAntiAlias = true } }
            val resizeIconPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.WHITE; isAntiAlias = true; strokeCap = AndroidPaint.Cap.ROUND; strokeJoin = AndroidPaint.Join.ROUND } }
            val deleteFillPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.FILL; color = AndroidColor.parseColor("#E53935"); isAntiAlias = true } }
            val xPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.WHITE; isAntiAlias = true; strokeCap = AndroidPaint.Cap.ROUND } }
            val rotateFillPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.FILL; color = AndroidColor.parseColor("#4CAF50"); isAntiAlias = true } }
            val rotateArcPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.WHITE; isAntiAlias = true; strokeCap = AndroidPaint.Cap.ROUND } }
            val rotateArrowPathCache = remember { android.graphics.Path() }
            val rotateArrowPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.FILL; color = AndroidColor.WHITE; isAntiAlias = true } }
            val vArrowPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.parseColor("#3F51B5"); isAntiAlias = true; strokeCap = AndroidPaint.Cap.ROUND; strokeJoin = AndroidPaint.Join.ROUND } }
            val hArrowPaintCache = remember { AndroidPaint().apply { style = AndroidPaint.Style.STROKE; color = AndroidColor.parseColor("#3F51B5"); isAntiAlias = true; strokeCap = AndroidPaint.Cap.ROUND; strokeJoin = AndroidPaint.Join.ROUND } }
            val arcRectCache = remember { RectF() }
            val pillRectCache = remember { RectF() }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                        .pointerInput(Unit) {
                            var perspDragIndex = -1
                            var meshDragIndex = -1
                            awaitPointerEventScope {
                                while (true) {
                                val event = awaitPointerEvent()
                                val changes = event.changes
                                if (changes.isEmpty()) continue

                                if (isProcessingMagicWand) {
                                    changes.forEach { it.consume() }
                                    continue
                                }

                                // 0. PERSPECTIVE CORNER DRAG (mode edit titik aktif).
                                if (perspEditId != null) {
                                    val pLayer = viewModel.layers.value.find { it.id == perspEditId }
                                    val pDragQuad: List<Float>? = when (pLayer) {
                                        is Layer.TextLayer -> pLayer.perspQuad
                                        is Layer.ImageLayer -> pLayer.perspQuad
                                        else -> null
                                    }
                                    val pBox: RectF? = when (pLayer) {
                                        is Layer.TextLayer -> textRenderer.getWarpBounds(pLayer)
                                        is Layer.ImageLayer -> viewModel.resolveImageBitmap(pLayer)?.let { b ->
                                            if (b.isRecycled) null else RectF(
                                                pLayer.x, pLayer.y,
                                                pLayer.x + b.width, pLayer.y + b.height
                                            )
                                        }
                                        else -> null
                                    }
                                    if (pLayer != null && pBox != null && pBox.width() > 1f && pBox.height() > 1f) {
                                        val pScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                                        val pRot = if (pLayer is Layer.TextLayer) pLayer.rotation else 0f
                                        val firstP = changes.first()
                                        val touchOff = viewModel.canvasState.mapper.screenToCanvas(
                                            firstP.position.x, firstP.position.y
                                        )
                                        if (perspDragIndex == -1) {
                                            if (firstP.pressed) {
                                                val corners = perspCanvasCorners(pDragQuad, pBox, pRot)
                                                val hit = hitTestPerspCorner(touchOff, corners, 56f / pScale)
                                                if (hit != -1) {
                                                    perspDragIndex = hit
                                                    viewModel.onSliderDragStart()
                                                    firstP.consume()
                                                    triggerRedraw++
                                                    continue
                                                }
                                            }
                                        } else {
                                            if (!firstP.pressed) {
                                                perspDragIndex = -1
                                                viewModel.onSliderDragEnd()
                                                continue
                                            }
                                            // Kanvas -> lokal box (lepas rotasi teks dulu).
                                            var lx = touchOff.x
                                            var ly = touchOff.y
                                            if (pRot != 0f) {
                                                val rad = Math.toRadians((-pRot).toDouble())
                                                val cosA = kotlin.math.cos(rad)
                                                val sinA = kotlin.math.sin(rad)
                                                val dx = (lx - pBox.centerX()).toDouble()
                                                val dy = (ly - pBox.centerY()).toDouble()
                                                lx = (pBox.centerX() + dx * cosA - dy * sinA).toFloat()
                                                ly = (pBox.centerY() + dx * sinA + dy * cosA).toFloat()
                                            }
                                            if (pBox.width() > 0f && pBox.height() > 0f) {
                                                viewModel.updatePerspectiveCorner(
                                                    pLayer.id,
                                                    perspDragIndex,
                                                    (lx - pBox.left) / pBox.width(),
                                                    (ly - pBox.top) / pBox.height()
                                                )
                                            }
                                            firstP.consume()
                                            triggerRedraw++
                                            continue
                                        }
                                    } else if (perspDragIndex != -1) {
                                        perspDragIndex = -1
                                        viewModel.onSliderDragEnd()
                                    }
                                } else if (perspDragIndex != -1) {
                                    perspDragIndex = -1
                                    viewModel.onSliderDragEnd()
                                }

                                // 0b. WARP MESH DRAG (mode edit mesh aktif).
                                if (meshEditId != null) {
                                    val mLayer = viewModel.layers.value.find { it.id == meshEditId }
                                    val mGrid: List<Float>? = when (mLayer) {
                                        is Layer.TextLayer -> mLayer.meshGrid
                                        is Layer.ImageLayer -> mLayer.meshGrid
                                        else -> null
                                    }
                                    val mBox: RectF? = when (mLayer) {
                                        is Layer.TextLayer -> textRenderer.getWarpBounds(mLayer)
                                        is Layer.ImageLayer -> viewModel.resolveImageBitmap(mLayer)?.let { b ->
                                            if (b.isRecycled) null else RectF(
                                                mLayer.x, mLayer.y,
                                                mLayer.x + b.width, mLayer.y + b.height
                                            )
                                        }
                                        else -> null
                                    }
                                    if (mLayer != null && mBox != null && mBox.width() > 1f && mBox.height() > 1f) {
                                        val mScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                                        val mRot = if (mLayer is Layer.TextLayer) mLayer.rotation else 0f
                                        val firstM = changes.first()
                                        val touchM = viewModel.canvasState.mapper.screenToCanvas(
                                            firstM.position.x, firstM.position.y
                                        )
                                        if (meshDragIndex == -1) {
                                            if (firstM.pressed) {
                                                val pts = meshCanvasPoints(mGrid, mBox, mRot)
                                                val hit = hitTestPerspCorner(touchM, pts, 44f / mScale)
                                                if (hit != -1) {
                                                    meshDragIndex = hit
                                                    viewModel.onSliderDragStart()
                                                    firstM.consume()
                                                    triggerRedraw++
                                                    continue
                                                }
                                            }
                                        } else {
                                            if (!firstM.pressed) {
                                                meshDragIndex = -1
                                                viewModel.onSliderDragEnd()
                                                continue
                                            }
                                            var lx = touchM.x
                                            var ly = touchM.y
                                            if (mRot != 0f) {
                                                val rad = Math.toRadians((-mRot).toDouble())
                                                val cosA = kotlin.math.cos(rad)
                                                val sinA = kotlin.math.sin(rad)
                                                val dx = (lx - mBox.centerX()).toDouble()
                                                val dy = (ly - mBox.centerY()).toDouble()
                                                lx = (mBox.centerX() + dx * cosA - dy * sinA).toFloat()
                                                ly = (mBox.centerY() + dx * sinA + dy * cosA).toFloat()
                                            }
                                            if (mBox.width() > 0f && mBox.height() > 0f) {
                                                viewModel.updateMeshPoint(
                                                    mLayer.id,
                                                    meshDragIndex,
                                                    (lx - mBox.left) / mBox.width(),
                                                    (ly - mBox.top) / mBox.height()
                                                )
                                            }
                                            firstM.consume()
                                            triggerRedraw++
                                            continue
                                        }
                                    } else if (meshDragIndex != -1) {
                                        meshDragIndex = -1
                                        viewModel.onSliderDragEnd()
                                    }
                                } else if (meshDragIndex != -1) {
                                    meshDragIndex = -1
                                    viewModel.onSliderDragEnd()
                                }

                                // 0. EYEDROPPER MODE ACTIVE: penanda (kaca pembesar)
                                // MELAYANG di atas jari supaya bisa diarahkan tanpa
                                // tertutup jari; LEPAS jari = warna langsung
                                // terpakai (tanpa tombol konfirmasi).
                                if (isEyedropperActive) {
                                    val firstChange = changes.first()
                                    val touchCanvasPt = viewModel.canvasState.mapper.screenToCanvas(firstChange.position.x, firstChange.position.y)
                                    val probeScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                                    val probeLift = 96.dp.toPx() / probeScale
                                    viewModel.updateEyedropperPosition(
                                        touchCanvasPt.copy(y = (touchCanvasPt.y - probeLift).coerceAtLeast(0f))
                                    )
                                    firstChange.consume()
                                    triggerRedraw++
                                    if (event.changes.all { !it.pressed }) {
                                        viewModel.confirmEyedropper()
                                    }
                                    continue
                                }











                                // 1. MASK TOOL ACTIVE: Handle mask drawing strokes (1 finger) vs Pan/Zoom (2+ fingers)
                                // INPAINT ikut: panel EraseToolPanel yang sama menampilkan
                                // alat seleksi (brush/eraser/lasso/wand) — dulu panel ini
                                // tidak pernah ditangani sehingga 1 jari MENGGESER kanvas,
                                // bukan menggambar seleksi.
                                if (activePanel == EditorPanel.ERASE || activePanel == EditorPanel.MASK || activePanel == EditorPanel.INPAINT) {
                                    val pressedList = changes.filter { it.pressed }
                                    val totalPointerCount = event.changes.size

                                    if (totalPointerCount >= 2 || pressedList.size >= 2) {
                                        // Multi-touch detected: Cancel any pending Magic Wand tap instantly (0ms overhead)
                                        if (isMagicWandPending) {
                                            isMagicWandPending = false
                                            magicWandTouchStartPt = null
                                            magicWandMovedDistance = 0f
                                        }
                                        // If mask stroke was started by 1st finger (Brush/Eraser/Lasso), roll it back immediately
                                        if (isMaskDrawingActive) {
                                            viewModel.rollbackUndoSnapshot()
                                            isMaskDrawingActive = false
                                        }

                                        if (pressedList.size >= 2) {
                                            // 2+ fingers: Pinch zoom / pan canvas
                                            val p0 = pressedList[0].position
                                            val p1 = pressedList[1].position
                                            val prevP0 = pressedList[0].previousPosition
                                            val prevP1 = pressedList[1].previousPosition

                                            val center = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
                                            val prevCenter = Offset((prevP0.x + prevP1.x) / 2f, (prevP0.y + prevP1.y) / 2f)

                                            val currentDist = kotlin.math.hypot(p0.x - p1.x, p0.y - p1.y)
                                            val prevDist = kotlin.math.hypot(prevP0.x - prevP1.x, prevP0.y - prevP1.y)

                                            val zoomFactor = if (prevDist > 0f) currentDist / prevDist else 1f
                                            val panDelta = center - prevCenter

                                            viewModel.canvasState.onGestureTransform(center, panDelta, zoomFactor)
                                            triggerRedraw++
                                        }
                                        event.changes.forEach { it.consume() }
                                    } else if (pressedList.size == 1) {
                                        val firstChange = pressedList[0]
                                        val isJustDown = !firstChange.previousPressed && firstChange.pressed
                                        if (maskToolMode == MaskToolMode.MAGIC_WAND) {
                                            if (isJustDown) {
                                                magicWandTouchStartPt = firstChange.position
                                                magicWandMovedDistance = 0f
                                                isMagicWandPending = true
                                            } else if (isMagicWandPending) {
                                                val moveDelta = (firstChange.position - firstChange.previousPosition).getDistance()
                                                magicWandMovedDistance += moveDelta
                                                if (magicWandMovedDistance > 15f) {
                                                    // Drag threshold exceeded: Cancel pending Magic Wand tap and perform canvas pan
                                                    isMagicWandPending = false
                                                    val panDelta = firstChange.position - firstChange.previousPosition
                                                    viewModel.canvasState.onGestureTransform(firstChange.position, panDelta, 1f)
                                                    triggerRedraw++
                                                }
                                            }
                                        } else {
                                            if (isJustDown) {
                                                viewModel.saveUndoSnapshot()
                                                val canvasPt = viewModel.canvasState.mapper.screenToCanvas(firstChange.position.x, firstChange.position.y)
                                                lastTouchCanvasPt = canvasPt
                                                viewModel.maskSelectionTools?.startStroke(canvasPt, maskToolMode, brushSize)
                                                isMaskDrawingActive = true
                                                // Brush draws immediately; eraser may clear the last bit.
                                                refreshMaskState()
                                                triggerRedraw++
                                            } else if (isMaskDrawingActive) {
                                                val canvasPt = viewModel.canvasState.mapper.screenToCanvas(firstChange.position.x, firstChange.position.y)
                                                lastTouchCanvasPt = canvasPt
                                                viewModel.maskSelectionTools?.updateStroke(canvasPt, maskToolMode, brushSize)
                                                triggerRedraw++
                                            }
                                        }
                                        firstChange.consume()
                                    } else {
                                        // Finger released
                                        val releasedChange = changes.find { it.previousPressed && !it.pressed }
                                        if (releasedChange != null) {
                                            if (maskToolMode == MaskToolMode.MAGIC_WAND) {
                                                if (isMagicWandPending && magicWandMovedDistance <= 15f && magicWandTouchStartPt != null && !isProcessingMagicWand) {
                                                    val startPt = magicWandTouchStartPt!!
                                                    val canvasPt = viewModel.canvasState.mapper.screenToCanvas(startPt.x, startPt.y)
                                                    // Ignore taps outside the image instead of pushing a useless
                                                    // undo step / flood-filling from a clamped edge pixel.
                                                    val base = viewModel.baseBitmap.value
                                                    val insideImage = base != null && !base.isRecycled &&
                                                        canvasPt.x >= 0f && canvasPt.y >= 0f &&
                                                        canvasPt.x < base.width.toFloat() && canvasPt.y < base.height.toFloat()
                                                    if (insideImage) {
                                                        if (isProcessingMagicWand) {
                                                            queuedWandTap = canvasPt to viewModel.maskEpoch
                                                        } else {
                                                            launchWandTap(canvasPt)
                                                        }
                                                    }
                                                }
                                                isMagicWandPending = false
                                                magicWandTouchStartPt = null
                                                magicWandMovedDistance = 0f
                                            } else if (isMaskDrawingActive) {
                                                viewModel.maskSelectionTools?.endStroke(lastTouchCanvasPt, maskToolMode, brushSize)
                                                isMaskDrawingActive = false
                                                refreshMaskState()
                                                triggerRedraw++
                                            }
                                        }
                                    }
                                    continue
                                }

                                // 2. TEXT HANDLES INTERCEPTION: Check hit-testing on handles
                                val firstChange = changes.first()
                                val touchCanvasPt = viewModel.canvasState.mapper.screenToCanvas(firstChange.position.x, firstChange.position.y)
                                // NOTE: do NOT use the captured `selectedTextLayer` / `layers` compose vals
                                // here. pointerInput(Unit) never restarts, so those would stay stale after
                                // selection changes and all drags would silently no-op (only tap-select +
                                // double-tap-to-edit, which use pendingBodyMoveLayer, would still work).
                                // Always read fresh state from the ViewModel inside the gesture loop.
                                val freshSelectedLayer = viewModel.selectedLayerId.value?.let { sid ->
                                    viewModel.layers.value.find { it.id == sid }
                                }

                                if (activeHandleType == null && pendingBodyMoveLayer == null) {
                                    val isJustDown = !firstChange.previousPressed && firstChange.pressed
                                    if (isJustDown) {
                                        panAccumulator = 0f
                                        gestureDownPt = firstChange.position
                                        gestureMaxDisplacement = 0f
                                        gestureMultiTouch = false
                                        var hitHandle = false
                                        val handleLayer = freshSelectedLayer
                                        if (handleLayer is Layer.ImageLayer) {
                                            // ---- Kotak handle layer gambar (scale/rotate/stretch) ----
                                            val imgB = viewModel.resolveImageBitmap(handleLayer) ?: handleLayer.bitmap
                                            if (imgB != null && !imgB.isRecycled) {
                                                val bw = imgB.width * handleLayer.scaleX
                                                val bh = imgB.height * handleLayer.scaleY
                                                val bounds = RectF(
                                                    handleLayer.x, handleLayer.y,
                                                    handleLayer.x + bw, handleLayer.y + bh
                                                )
                                                val chosenHandle = hitTestRotatedHandles(
                                                    touchCanvasPt,
                                                    handleLayer.rotation,
                                                    bounds,
                                                    viewModel.canvasState.scale
                                                )
                                                val imgCenterX = bounds.centerX()
                                                val imgCenterY = bounds.centerY()
                                                val unrotatedPt = if (handleLayer.rotation != 0f) {
                                                    val rad = Math.toRadians(-handleLayer.rotation.toDouble())
                                                    val cosA = kotlin.math.cos(rad)
                                                    val sinA = kotlin.math.sin(rad)
                                                    val dx = (touchCanvasPt.x - imgCenterX).toDouble()
                                                    val dy = (touchCanvasPt.y - imgCenterY).toDouble()
                                                    Offset(
                                                        (imgCenterX + dx * cosA - dy * sinA).toFloat(),
                                                        (imgCenterY + dx * sinA + dy * cosA).toFloat()
                                                    )
                                                } else {
                                                    touchCanvasPt
                                                }
                                                when (chosenHandle) {
                                                    TextHandleType.DELETE -> {
                                                        viewModel.saveUndoSnapshot()
                                                        viewModel.deleteLayer(handleLayer.id)
                                                        viewModel.selectLayer(null)
                                                        hitHandle = true
                                                        firstChange.consume()
                                                        triggerRedraw++
                                                        continue
                                                    }
                                                    TextHandleType.ROTATE -> {
                                                        activeHandleType = TextHandleType.ROTATE
                                                        viewModel.saveUndoSnapshot()
                                                        initialTextCenterX = imgCenterX
                                                        initialTextCenterY = imgCenterY
                                                        initialTouchAngle = Math.toDegrees(
                                                            kotlin.math.atan2(
                                                                (touchCanvasPt.y - imgCenterY).toDouble(),
                                                                (touchCanvasPt.x - imgCenterX).toDouble()
                                                            )
                                                        ).toFloat()
                                                        initialTextRotation = handleLayer.rotation
                                                        hitHandle = true
                                                        firstChange.consume()
                                                        continue
                                                    }
                                                    TextHandleType.RESIZE -> {
                                                        activeHandleType = TextHandleType.RESIZE
                                                        viewModel.saveUndoSnapshot()
                                                        initialTextCenterX = imgCenterX
                                                        initialTextCenterY = imgCenterY
                                                        initialDragDist = kotlin.math.hypot(
                                                            unrotatedPt.x - imgCenterX,
                                                            unrotatedPt.y - imgCenterY
                                                        ).coerceAtLeast(40f)
                                                        initialImageScaleX = handleLayer.scaleX
                                                        initialImageScaleY = handleLayer.scaleY
                                                        initialImageBmpW = imgB.width.toFloat()
                                                        initialImageBmpH = imgB.height.toFloat()
                                                        hitHandle = true
                                                        firstChange.consume()
                                                        continue
                                                    }
                                                    TextHandleType.STRETCH_V -> {
                                                        activeHandleType = TextHandleType.STRETCH_V
                                                        viewModel.saveUndoSnapshot()
                                                        initialTextX = handleLayer.x
                                                        initialTextY = handleLayer.y
                                                        initialImageScaleX = handleLayer.scaleX
                                                        initialImageScaleY = handleLayer.scaleY
                                                        initialImageBmpW = imgB.width.toFloat()
                                                        initialImageBmpH = imgB.height.toFloat()
                                                        hitHandle = true
                                                        firstChange.consume()
                                                        continue
                                                    }
                                                    TextHandleType.STRETCH_H -> {
                                                        activeHandleType = TextHandleType.STRETCH_H
                                                        viewModel.saveUndoSnapshot()
                                                        initialTextX = handleLayer.x
                                                        initialTextY = handleLayer.y
                                                        initialImageScaleX = handleLayer.scaleX
                                                        initialImageScaleY = handleLayer.scaleY
                                                        initialImageBmpW = imgB.width.toFloat()
                                                        initialImageBmpH = imgB.height.toFloat()
                                                        hitHandle = true
                                                        firstChange.consume()
                                                        continue
                                                    }
                                                    else -> {}
                                                }
                                            }
                                        } else if (handleLayer is Layer.TextLayer) {
                                            val bounds = textRenderer.getTextBounds(handleLayer)
                                            val textCenterX = bounds.centerX()
                                            val textCenterY = bounds.centerY()

                                            val chosenHandle = hitTestTextHandles(
                                                touchCanvasPt,
                                                handleLayer,
                                                bounds,
                                                viewModel.canvasState.scale
                                            )

                                            val unrotatedPt = if (handleLayer.rotation != 0f) {
                                                val rad = Math.toRadians(-handleLayer.rotation.toDouble())
                                                val cosA = kotlin.math.cos(rad)
                                                val sinA = kotlin.math.sin(rad)
                                                val dx = (touchCanvasPt.x - textCenterX).toDouble()
                                                val dy = (touchCanvasPt.y - textCenterY).toDouble()
                                                Offset(
                                                    (textCenterX + dx * cosA - dy * sinA).toFloat(),
                                                    (textCenterY + dx * sinA + dy * cosA).toFloat()
                                                )
                                            } else {
                                                touchCanvasPt
                                            }

                                            when (chosenHandle) {
                                                TextHandleType.DELETE -> {
                                                    viewModel.saveUndoSnapshot()
                                                    viewModel.deleteLayer(handleLayer.id)
                                                    viewModel.selectLayer(null)
                                                    hitHandle = true
                                                    firstChange.consume()
                                                    triggerRedraw++
                                                    continue
                                                }
                                                TextHandleType.ROTATE -> {
                                                    activeHandleType = TextHandleType.ROTATE
                                                    viewModel.saveUndoSnapshot()
                                                    initialTextCenterX = textCenterX
                                                    initialTextCenterY = textCenterY
                                                    initialTouchAngle = Math.toDegrees(kotlin.math.atan2((touchCanvasPt.y - textCenterY).toDouble(), (touchCanvasPt.x - textCenterX).toDouble())).toFloat()
                                                    initialTextRotation = handleLayer.rotation
                                                    hitHandle = true
                                                    firstChange.consume()
                                                    continue
                                                }
                                                TextHandleType.RESIZE -> {
                                                    activeHandleType = TextHandleType.RESIZE
                                                    viewModel.saveUndoSnapshot()
                                                    initialTextCenterX = textCenterX
                                                    initialTextCenterY = textCenterY
                                                    initialDragDist = kotlin.math.hypot(unrotatedPt.x - textCenterX, unrotatedPt.y - textCenterY)
                                                        // Batas bawah agar resize teks mungil tidak meledak:
                                                        // sentuhan di tengah kotak kecil bikin penyebut ~0.
                                                        .coerceAtLeast(40f)
                                                    initialFontSize = handleLayer.style.fontSize
                                                    initialBoxW = handleLayer.boxWidth ?: bounds.width()
                                                    initialBoxH = handleLayer.boxHeight ?: bounds.height()
                                                    initialBoundsLeft = bounds.left
                                                    initialBoundsTop = bounds.top
                                                    hitHandle = true
                                                    firstChange.consume()
                                                    continue
                                                }
                                                TextHandleType.STRETCH_V -> {
                                                    activeHandleType = TextHandleType.STRETCH_V
                                                    viewModel.saveUndoSnapshot()
                                                    initialTextX = handleLayer.x
                                                    initialTextY = handleLayer.y
                                                    initialTextCenterX = textCenterX
                                                    initialTextCenterY = textCenterY
                                                    initialBoxW = handleLayer.boxWidth ?: bounds.width()
                                                    initialBoxH = handleLayer.boxHeight ?: bounds.height()
                                                    initialMinH = textRenderer.getMinBoxHeight(handleLayer)
                                                    initialBoundsLeft = bounds.left
                                                    initialBoundsTop = bounds.top
                                                    hitHandle = true
                                                    firstChange.consume()
                                                    continue
                                                }
                                                TextHandleType.STRETCH_H -> {
                                                    activeHandleType = TextHandleType.STRETCH_H
                                                    viewModel.saveUndoSnapshot()
                                                    initialTextX = handleLayer.x
                                                    initialTextY = handleLayer.y
                                                    initialTextCenterX = textCenterX
                                                    initialTextCenterY = textCenterY
                                                    initialBoxW = handleLayer.boxWidth ?: bounds.width()
                                                    initialBoxH = handleLayer.boxHeight ?: bounds.height()
                                                    initialMinW = textRenderer.getMinBoxWidth(handleLayer)
                                                    initialBoundsLeft = bounds.left
                                                    initialBoundsTop = bounds.top
                                                    hitHandle = true
                                                    firstChange.consume()
                                                    continue
                                                }
                                                else -> {}
                                            }
                                        }
                                        if (!hitHandle) {
                                            // Layer yang sedang dipilih di panel
                                            // diutamakan: bila titik sentuh ada di
                                            // dalam bounds-nya, langsung pegang layer
                                            // itu. Ini memungkinkan clipping-mask layer
                                            // yang tertutup layer lain tetap bisa
                                            // digeser (pilih dulu di panel, lalu geser).
                                            val selIdNow = viewModel.selectedLayerId.value
                                            val selectedNow = selIdNow?.let { id ->
                                                viewModel.layers.value.firstOrNull { it.id == id }
                                            }
                                            val selHit = when (selectedNow) {
                                                is Layer.TextLayer ->
                                                    selectedNow.isVisible &&
                                                        isPointInsideTextLayer(selectedNow, touchCanvasPt, textRenderer)
                                                is Layer.ImageLayer -> {
                                                    val bmp = viewModel.resolveImageBitmap(selectedNow) ?: selectedNow.bitmap
                                                    selectedNow.isVisible && bmp != null && !bmp.isRecycled &&
                                                        isPointInsideImageLayer(
                                                            selectedNow,
                                                            touchCanvasPt,
                                                            bmp.width.toFloat(),
                                                            bmp.height.toFloat()
                                                        )
                                                }
                                                else -> false
                                            }
                                            if (selectedNow != null && selHit) {
                                                pendingBodyMoveLayer = selectedNow
                                                initialTouchScreenPt = firstChange.position
                                                initialTouchCanvasPt = touchCanvasPt
                                                initialTextX = selectedNow.x
                                                initialTextY = selectedNow.y
                                                isBodyMoveDragging = false
                                                hitHandle = true
                                                firstChange.consume()
                                                Logger.d("Touch intercepted by selected layer: ${selectedNow.id}")
                                            } else {
                                            val hitTextLayer = viewModel.layers.value.reversed().filterIsInstance<Layer.TextLayer>().firstOrNull { layer ->
                                                layer.isVisible && isPointInsideTextLayer(layer, touchCanvasPt, textRenderer)
                                            }
                                            if (hitTextLayer != null) {
                                                pendingBodyMoveLayer = hitTextLayer
                                                initialTouchScreenPt = firstChange.position
                                                initialTouchCanvasPt = touchCanvasPt
                                                initialTextX = hitTextLayer.x
                                                initialTextY = hitTextLayer.y
                                                isBodyMoveDragging = false
                                                hitHandle = true
                                                firstChange.consume()
                                                Logger.d("Touch intercepted by text layer: ${hitTextLayer.id}")
                                            } else {
                                                // Layer gambar juga bisa dipegang/digeser (mis. salinan background).
                                                val hitImageLayer = viewModel.layers.value.reversed().filterIsInstance<Layer.ImageLayer>().firstOrNull { layer ->
                                                    if (!layer.isVisible) {
                                                        false
                                                    } else {
                                                        val bmp = viewModel.resolveImageBitmap(layer) ?: layer.bitmap
                                                        bmp != null && !bmp.isRecycled &&
                                                            isPointInsideImageLayer(
                                                                layer,
                                                                touchCanvasPt,
                                                                bmp.width.toFloat(),
                                                                bmp.height.toFloat()
                                                            )
                                                    }
                                                }
                                                if (hitImageLayer != null) {
                                                    pendingBodyMoveLayer = hitImageLayer
                                                    initialTouchScreenPt = firstChange.position
                                                    initialTouchCanvasPt = touchCanvasPt
                                                    initialTextX = hitImageLayer.x
                                                    initialTextY = hitImageLayer.y
                                                    isBodyMoveDragging = false
                                                    hitHandle = true
                                                    firstChange.consume()
                                                    Logger.d("Touch intercepted by image layer: ${hitImageLayer.id}")
                                                } else {
                                                    activeHandleType = null
                                                }
                                            }
                                            }
                                        }
                                    }
                                }
                                // Check pending body move drag threshold
                                if (pendingBodyMoveLayer != null && firstChange.pressed && activeHandleType == null) {
                                    firstChange.consume()
                                    val moveDist = (firstChange.position - initialTouchScreenPt).getDistance()
                                    if (moveDist > 15f || isBodyMoveDragging) {
                                        if (!isBodyMoveDragging) {
                                            isBodyMoveDragging = true
                                            activeHandleType = TextHandleType.BODY_MOVE
                                            viewModel.selectLayer(pendingBodyMoveLayer!!.id)
                                            viewModel.saveUndoSnapshot()
                                        }
                                    }
                                }

                                // Handle active drag on text handles
                                if (activeHandleType != null && firstChange.pressed) {
                                    event.changes.forEach { it.consume() }
                                    Logger.d("Text handle drag active: type=$activeHandleType, consumed touches=${event.changes.size}")
                                    // Fresh lookup: the captured compose val would be stale here.
                                    val dragLayer = viewModel.selectedLayerId.value?.let { sid ->
                                        viewModel.layers.value.find { it.id == sid } as? Layer.TextLayer
                                    }
                                    val unrotatedCurrentPt = if (dragLayer != null && dragLayer.rotation != 0f) {
                                        val rad = Math.toRadians(-dragLayer.rotation.toDouble())
                                        val cosA = kotlin.math.cos(rad)
                                        val sinA = kotlin.math.sin(rad)
                                        val dx = (touchCanvasPt.x - initialTextCenterX).toDouble()
                                        val dy = (touchCanvasPt.y - initialTextCenterY).toDouble()
                                        Offset(
                                            (initialTextCenterX + dx * cosA - dy * sinA).toFloat(),
                                            (initialTextCenterY + dx * sinA + dy * cosA).toFloat()
                                        )
                                    } else {
                                        touchCanvasPt
                                    }
                                    // Untuk layer gambar: titik yang sudah di-unrotate
                                    // terhadap rotasi layer itu sendiri (dragLayer null).
                                    val freshImageLayer = viewModel.selectedLayerId.value?.let { sid ->
                                        viewModel.layers.value.find { it.id == sid } as? Layer.ImageLayer
                                    }
                                    val unrotatedImagePt = if (freshImageLayer != null && freshImageLayer.rotation != 0f) {
                                        val bw = (viewModel.resolveImageBitmap(freshImageLayer)?.width?.toFloat() ?: 1f) *
                                            freshImageLayer.scaleX
                                        val bh = (viewModel.resolveImageBitmap(freshImageLayer)?.height?.toFloat() ?: 1f) *
                                            freshImageLayer.scaleY
                                        val centerCX = freshImageLayer.x + bw / 2f
                                        val centerCY = freshImageLayer.y + bh / 2f
                                        val rad = Math.toRadians(-freshImageLayer.rotation.toDouble())
                                        val cosA = kotlin.math.cos(rad)
                                        val sinA = kotlin.math.sin(rad)
                                        val dx = (touchCanvasPt.x - centerCX).toDouble()
                                        val dy = (touchCanvasPt.y - centerCY).toDouble()
                                        Offset(
                                            (centerCX + dx * cosA - dy * sinA).toFloat(),
                                            (centerCY + dx * sinA + dy * cosA).toFloat()
                                        )
                                    } else {
                                        touchCanvasPt
                                    }
                                    when (activeHandleType) {
                                        TextHandleType.RESIZE -> {
                                            if (dragLayer != null) {
                                                val currentDist = kotlin.math.hypot(unrotatedCurrentPt.x - initialTextCenterX, unrotatedCurrentPt.y - initialTextCenterY)
                                                if (initialDragDist > 0f) {
                                                    // Batasi skala oleh limit fontSize (10..300) supaya
                                                    // kotak & font SELALU proporsional. Tanpa ini, saat
                                                    // font mentok tapi kotak terus membesar, teks reflow
                                                    // mendadak = posisi kalimat meloncat/glitch (paling
                                                    // kelihatan di kotak OVAL).
                                                    val baseFs = initialFontSize.coerceAtLeast(0.1f)
                                                    // Pangkat 0.85 memberi kontrol lebih halus di ukuran
                                                    // kecil (di mana jari menutupi handle) tanpa
                                                    // mengorbankan kecepatan di ukuran besar.
                                                    val raw = (currentDist / initialDragDist).coerceIn(0.02f, 50f)
                                                    val scaleFactor = Math.pow(raw.toDouble(), 0.85).toFloat()
                                                        .coerceIn(MIN_FONT_SIZE / baseFs, MAX_FONT_SIZE / baseFs)
                                                    val newSize = (initialFontSize * scaleFactor)
                                                        .coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
                                                    val isOval = dragLayer.textContainerShape == com.mochits.app.model.TextContainerShape.OVAL
                                                    val newBoxW = if (dragLayer.boxWidth != null || isOval) {
                                                        (initialBoxW * scaleFactor).coerceAtLeast(30f)
                                                    } else null
                                                    val newBoxH = if (dragLayer.boxHeight != null || isOval) {
                                                        (initialBoxH * scaleFactor).coerceAtLeast(20f)
                                                    } else null

                                                    viewModel.updateSelectedTextLayerResize(
                                                        fontSize = newSize,
                                                        boxWidth = newBoxW,
                                                        boxHeight = newBoxH,
                                                        // Jangkar tengah awal drag supaya kalimat
                                                        // membesar/mengecil di tempat, bukan melar
                                                        // ke kanan-bawah.
                                                        anchorCenterX = initialTextCenterX,
                                                        anchorCenterY = initialTextCenterY,
                                                        saveUndo = false
                                                    )
                                                    triggerRedraw++
                                                }
                                            } else if (freshImageLayer != null && initialDragDist > 0f) {
                                                // Layer gambar: skala proporsional dgn jangkar PUSAT
                                                // (serupa kotak teks) — x/y digeser agar pusat tetap.
                                                val currentDist = kotlin.math.hypot(
                                                    unrotatedImagePt.x - initialTextCenterX,
                                                    unrotatedImagePt.y - initialTextCenterY
                                                )
                                                val scaleFactor = currentDist / initialDragDist
                                                val newSx = (initialImageScaleX * scaleFactor).coerceIn(0.02f, 12f)
                                                val newSy = (initialImageScaleY * scaleFactor).coerceIn(0.02f, 12f)
                                                val newX = initialTextCenterX - initialImageBmpW * newSx / 2f
                                                val newY = initialTextCenterY -
                                                    initialImageBmpH * newSy / 2f
                                                viewModel.updateImageLayer(
                                                    freshImageLayer.copy(
                                                        x = newX, y = newY,
                                                        scaleX = newSx, scaleY = newSy
                                                    ),
                                                    false
                                                )
                                                triggerRedraw++
                                            }
                                        }
                                        TextHandleType.ROTATE -> {
                                            if (dragLayer != null) {
                                                val currentAngle = Math.toDegrees(kotlin.math.atan2((touchCanvasPt.y - initialTextCenterY).toDouble(), (touchCanvasPt.x - initialTextCenterX).toDouble())).toFloat()
                                                val deltaAngle = currentAngle - initialTouchAngle
                                                var newRotation = (initialTextRotation + deltaAngle) % 360f
                                                if (newRotation < 0f) newRotation += 360f
                                                viewModel.updateSelectedTextLayerRotation(newRotation, saveUndo = false)
                                                triggerRedraw++
                                            } else if (freshImageLayer != null) {
                                                val currentAngle = Math.toDegrees(
                                                    kotlin.math.atan2(
                                                        (touchCanvasPt.y - initialTextCenterY).toDouble(),
                                                        (touchCanvasPt.x - initialTextCenterX).toDouble()
                                                    )
                                                ).toFloat()
                                                val deltaAngle = currentAngle - initialTouchAngle
                                                var newRotation = (initialTextRotation + deltaAngle) % 360f
                                                if (newRotation < 0f) newRotation += 360f
                                                viewModel.updateImageLayer(
                                                    freshImageLayer.copy(rotation = newRotation),
                                                    false
                                                )
                                                triggerRedraw++
                                            }
                                        }
                                        TextHandleType.STRETCH_V -> {
                                            if (dragLayer != null) {
                                                val baseH = viewModel.baseBitmap.value
                                                val maxCanvasHeight = if (baseH != null && !baseH.isRecycled) baseH.height.toFloat() else (viewModel.project.value?.height?.toFloat() ?: 1920f)
                                                val currentBoxW = dragLayer.boxWidth
                                                val rawBoxH = unrotatedCurrentPt.y - initialTextY
                                                val newBoxH = rawBoxH.coerceIn(initialMinH, maxCanvasHeight)
                                                viewModel.updateSelectedTextLayerStretch(
                                                    boxWidth = currentBoxW,
                                                    boxHeight = newBoxH,
                                                    newX = initialTextX,
                                                    newY = initialTextY,
                                                    saveUndo = false
                                                )
                                                triggerRedraw++
                                            } else if (freshImageLayer != null) {
                                                // Gambar: bilah bawah mengikuti jari, atas tetap.
                                                val rawSy = (unrotatedImagePt.y - initialTextY) /
                                                    (initialImageBmpH.coerceAtLeast(1f))
                                                val newSy = rawSy.coerceIn(0.02f, 12f)
                                                viewModel.updateImageLayer(
                                                    freshImageLayer.copy(scaleY = newSy),
                                                    false
                                                )
                                                triggerRedraw++
                                            }
                                        }
                                        TextHandleType.STRETCH_H -> {
                                            if (dragLayer != null) {
                                                val baseW = viewModel.baseBitmap.value
                                                val maxCanvasWidth = if (baseW != null && !baseW.isRecycled) baseW.width.toFloat() else (viewModel.project.value?.width?.toFloat() ?: 1080f)
                                                val currentBoxH = dragLayer.boxHeight
                                                val distFromCenter = kotlin.math.abs(unrotatedCurrentPt.x - initialTextCenterX)
                                                val rawBoxW = distFromCenter * 2f
                                                val newBoxW = rawBoxW.coerceIn(initialMinW, maxCanvasWidth)
                                                val newX = initialTextCenterX - (newBoxW / 2f)
                                                viewModel.updateSelectedTextLayerStretch(
                                                    boxWidth = newBoxW,
                                                    boxHeight = currentBoxH,
                                                    newX = newX,
                                                    newY = initialTextY,
                                                    saveUndo = false
                                                )
                                                triggerRedraw++
                                            } else if (freshImageLayer != null) {
                                                // Gambar: bilah kanan mengikuti jari, kiri tetap.
                                                val rawSx = (unrotatedImagePt.x - initialTextX) /
                                                    (initialImageBmpW.coerceAtLeast(1f))
                                                val newSx = rawSx.coerceIn(0.02f, 12f)
                                                viewModel.updateImageLayer(
                                                    freshImageLayer.copy(scaleX = newSx),
                                                    false
                                                )
                                                triggerRedraw++
                                            }
                                        }
                                        TextHandleType.BODY_MOVE -> {
                                            // dragLayer null-check not needed: position update targets the
                                            // selected id; skip only if selection was cleared mid-drag.
                                            if (dragLayer != null) {
                                                val deltaX = touchCanvasPt.x - initialTouchCanvasPt.x
                                                val deltaY = touchCanvasPt.y - initialTouchCanvasPt.y
                                                var nx = initialTextX + deltaX
                                                var ny = initialTextY + deltaY
                                                val b = textRenderer.getTextBounds(dragLayer)
                                                val cw = viewModel.baseBitmap.value?.width?.toFloat()
                                                    ?: viewModel.project.value?.width?.toFloat() ?: 1080f
                                                val chh = viewModel.baseBitmap.value?.height?.toFloat()
                                                    ?: viewModel.project.value?.height?.toFloat() ?: 1920f
                                                val threshold = 10f / viewModel.canvasState.scale.coerceAtLeast(0.1f)
                                                snapGuideX = Float.NaN
                                                snapGuideY = Float.NaN
                                                if (snapToCenter) {
                                                    val centerX = nx + b.width() / 2f
                                                    if (kotlin.math.abs(centerX - cw / 2f) <= threshold) {
                                                        nx += cw / 2f - centerX
                                                        snapGuideX = cw / 2f
                                                    }
                                                    val centerY = ny + b.height() / 2f
                                                    if (kotlin.math.abs(centerY - chh / 2f) <= threshold) {
                                                        ny += chh / 2f - centerY
                                                        snapGuideY = chh / 2f
                                                    }
                                                }
                                                viewModel.updateSelectedTextLayerPosition(nx, ny, saveUndo = false)
                                                triggerRedraw++
                                            } else {
                                                // Layer gambar yang dipegang: geser x/y (tanpa jepit).
                                                val dragImageLayer = viewModel.selectedLayerId.value?.let { sid ->
                                                    viewModel.layers.value.find { it.id == sid } as? Layer.ImageLayer
                                                }
                                                if (dragImageLayer != null) {
                                                    val deltaX = touchCanvasPt.x - initialTouchCanvasPt.x
                                                    val deltaY = touchCanvasPt.y - initialTouchCanvasPt.y
                                                    val bmp = viewModel.resolveImageBitmap(dragImageLayer)
                                                        ?: dragImageLayer.bitmap
                                                    val bw = (bmp?.width?.toFloat() ?: 100f).coerceAtLeast(20f)
                                                    val bh = (bmp?.height?.toFloat() ?: 100f).coerceAtLeast(20f)
                                                    val canvasW = viewModel.baseBitmap.value?.width?.toFloat()
                                                        ?: viewModel.project.value?.width?.toFloat() ?: 1080f
                                                    val canvasH = viewModel.baseBitmap.value?.height?.toFloat()
                                                        ?: viewModel.project.value?.height?.toFloat() ?: 1920f
                                                    var newX = (initialTextX + deltaX).coerceIn(-bw + 20f, canvasW - 20f)
                                                    var newY = (initialTextY + deltaY).coerceIn(-bh + 20f, canvasH - 20f)
                                                    val threshold = 10f / viewModel.canvasState.scale.coerceAtLeast(0.1f)
                                                    val imgW = bw * dragImageLayer.scaleX
                                                    val imgH = bh * dragImageLayer.scaleY
                                                    snapGuideX = Float.NaN
                                                    snapGuideY = Float.NaN
                                                    if (snapToCenter) {
                                                        val centerX = newX + imgW / 2f
                                                        if (kotlin.math.abs(centerX - canvasW / 2f) <= threshold) {
                                                            newX += canvasW / 2f - centerX
                                                            snapGuideX = canvasW / 2f
                                                        }
                                                        val centerY = newY + imgH / 2f
                                                        if (kotlin.math.abs(centerY - canvasH / 2f) <= threshold) {
                                                            newY += canvasH / 2f - centerY
                                                            snapGuideY = canvasH / 2f
                                                        }
                                                    }
                                                    viewModel.updateImageLayer(
                                                        dragImageLayer.copy(x = newX, y = newY),
                                                        false
                                                    )
                                                    triggerRedraw++
                                                }
                                            }
                                        }
                                        else -> {}
                                    }
                                    continue
                                }

                                if (changes.none { it.pressed }) {
                                    if (activeHandleType == TextHandleType.DELETE) {
                                        val pressDuration = System.currentTimeMillis() - deleteHandlePressTime
                                        if (pressDuration < 300L && pendingDeleteLayerId != null) {
                                            viewModel.deleteLayer(pendingDeleteLayerId!!)
                                            viewModel.selectLayer(null)
                                        }
                                        activeHandleType = null
                                        pendingDeleteLayerId = null
                                        deleteHandlePressTime = 0L
                                        triggerRedraw++
                                        continue
                                    } else if (activeHandleType != null || isBodyMoveDragging) {
                                        viewModel.finalizeTextTransform()
                                        activeHandleType = null
                                        isBodyMoveDragging = false
                                        pendingBodyMoveLayer = null
                                        snapGuideX = Float.NaN
                                        snapGuideY = Float.NaN
                                        continue
                                    } else if (pendingBodyMoveLayer != null) {
                                        val targetLayer = pendingBodyMoveLayer!!
                                        pendingBodyMoveLayer = null
                                        val now = System.currentTimeMillis()
                                        val isDoubleTap = (lastTapLayerId == targetLayer.id) && (now - lastTapTimestamp < 400L)
                                        viewModel.selectLayer(targetLayer.id)
                                        // Double-tap buka editor teks hanya untuk layer teks.
                                        if (isDoubleTap && targetLayer is Layer.TextLayer) {
                                            shouldFocusTextField = true
                                            viewModel.setActivePanel(EditorPanel.TEXT)
                                            lastTapTimestamp = 0L
                                            lastTapLayerId = null
                                        } else {
                                            lastTapTimestamp = now
                                            lastTapLayerId = targetLayer.id
                                        }
                                        triggerRedraw++
                                        continue
                                    }
                                }

                                // 3. CANVAS PAN/ZOOM & TAP-SELECT / TAP-DESELECT
                                if (activeHandleType == null) {
                                    val pressedList = changes.filter { it.pressed }
                                    if (pressedList.size >= 2) {
                                        // Second finger down: this is a pinch, not a text tap.
                                        // Drop any pending text tap so release doesn't mis-fire select.
                                        pendingBodyMoveLayer = null
                                        isBodyMoveDragging = false
                                        // Pinch zoom / pan gesture with 2+ fingers
                                        val p0 = pressedList[0].position
                                        val p1 = pressedList[1].position
                                        val prevP0 = pressedList[0].previousPosition
                                        val prevP1 = pressedList[1].previousPosition

                                        val center = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
                                        val prevCenter = Offset((prevP0.x + prevP1.x) / 2f, (prevP0.y + prevP1.y) / 2f)

                                        val currentDist = kotlin.math.hypot(p0.x - p1.x, p0.y - p1.y)
                                        val prevDist = kotlin.math.hypot(prevP0.x - prevP1.x, prevP0.y - prevP1.y)

                                        val zoomFactor = if (prevDist > 0f) currentDist / prevDist else 1f
                                        val panDelta = center - prevCenter

                                        panAccumulator += panDelta.getDistance()
                                        gestureMultiTouch = true
                                        Logger.d("Canvas Multi-Finger Gesture Transform: panDelta=$panDelta, zoomFactor=$zoomFactor")
                                        viewModel.canvasState.onGestureTransform(center, panDelta, zoomFactor)
                                        triggerRedraw++
                                        pressedList.forEach { it.consume() }
                                    } else if (pressedList.size == 1) {
                                        val c = pressedList[0]
                                        // Touch started on a text body and hasn't passed the move
                                        // threshold yet: hold still, don't pan the canvas underneath.
                                        // Once it passes 15px the pending block above promotes it to
                                        // BODY_MOVE; if released first it becomes tap-select below.
                                        if (pendingBodyMoveLayer != null) {
                                            c.consume()
                                        } else {
                                            val panDelta = c.position - c.previousPosition
                                            val moved = panDelta.getDistance() > 1.5f
                                            if (moved) {
                                                panAccumulator += panDelta.getDistance()
                                                val displacement = (c.position - gestureDownPt).getDistance()
                                                if (displacement > gestureMaxDisplacement) {
                                                    gestureMaxDisplacement = displacement
                                                }
                                                Logger.d("Canvas Single-Finger Pan Transform: panDelta=$panDelta")
                                                viewModel.canvasState.onGestureTransform(c.position, panDelta, 1f)
                                                triggerRedraw++
                                                c.consume()
                                            }
                                        }
                                    } else {
                                        // Finger released
                                        val releasedChange = changes.find { it.previousPressed && !it.pressed }
                                        if (releasedChange != null) {
                                            val isTap = panAccumulator <= 10f ||
                                                (!gestureMultiTouch && gestureMaxDisplacement <= 24f)
                                            if (isTap) {
                                                val releaseCanvasPt = viewModel.canvasState.mapper.screenToCanvas(releasedChange.position.x, releasedChange.position.y)
                                                val hitTextLayer = viewModel.layers.value.reversed().filterIsInstance<Layer.TextLayer>().firstOrNull { layer ->
                                                    layer.isVisible && isPointInsideTextLayer(layer, releaseCanvasPt, textRenderer)
                                                }
                                                val now = System.currentTimeMillis()
                                                if (hitTextLayer != null) {
                                                    val isDoubleTap = (lastTapLayerId == hitTextLayer.id) && (now - lastTapTimestamp < 400L)
                                                    viewModel.selectLayer(hitTextLayer.id)
                                                    if (isDoubleTap) {
                                                        shouldFocusTextField = true
                                                        viewModel.setActivePanel(EditorPanel.TEXT)
                                                        lastTapTimestamp = 0L
                                                        lastTapLayerId = null
                                                    } else {
                                                        lastTapTimestamp = now
                                                        lastTapLayerId = hitTextLayer.id
                                                    }
                                                    triggerRedraw++
                                                } else {
                                                    val isDoubleTapCanvas = (lastTapLayerId == "CANVAS_BACKGROUND") && (now - lastTapTimestamp < 400L)
                                                    viewModel.selectLayer(null)
                                                    if (isDoubleTapCanvas) {
                                                        val bmp = viewModel.baseBitmap.value
                                                        val hasBmp = bmp != null && !bmp.isRecycled
                                                        // Kanvas transparan/proyek baru bisa tanpa bitmap;
                                                        // pakai dimensi proyek agar double-tap tetap berfungsi.
                                                        val imgW = if (hasBmp) bmp!!.width.toFloat() else project?.width?.toFloat()
                                                        val imgH = if (hasBmp) bmp!!.height.toFloat() else project?.height?.toFloat()
                                                        if (imgW != null && imgH != null && imgW > 0f && imgH > 0f) {
                                                                viewModel.canvasState.fitToWidth(
                                                                    viewportWidth = size.width.toFloat(),
                                                                    viewportHeight = size.height.toFloat(),
                                                                    imageWidth = imgW,
                                                                    imageHeight = imgH,
                                                                    focusCanvasY = releaseCanvasPt.y
                                                                )
                                                        }
                                                        lastTapTimestamp = 0L
                                                        lastTapLayerId = null
                                                    } else {
                                                        lastTapTimestamp = now
                                                        lastTapLayerId = "CANVAS_BACKGROUND"
                                                    }
                                                    triggerRedraw++
                                                }
                                            }
                                            panAccumulator = 0f
                                        }
                                    }
                                }
                            }
                        }
                    }
            ) {
                @Suppress("UNUSED_VARIABLE")
                val redraw = triggerRedraw
                // Redraw juga saat hasil blur gambar siap (cache di ViewModel).
                @Suppress("UNUSED_VARIABLE")
                val imageFx = imageEffectRevision
                val canvasWidth = size.width
                val canvasHeight = size.height

                // Record synchronously for addTextLayer placement (see CanvasEditorState).
                viewModel.canvasState.lastViewportWidth = canvasWidth
                viewModel.canvasState.lastViewportHeight = canvasHeight

                baseBitmap?.let { bmp ->
                    if (!viewModel.canvasState.isTransformInitialized && bmp.width > 0 && bmp.height > 0) {
                        viewModel.canvasState.resetTransform(canvasWidth, canvasHeight, bmp.width.toFloat(), bmp.height.toFloat())
                    }
                }

                drawContext.canvas.nativeCanvas.save()
                drawContext.canvas.nativeCanvas.translate(
                    viewModel.canvasState.offsetX,
                    viewModel.canvasState.offsetY
                )
                drawContext.canvas.nativeCanvas.scale(
                    viewModel.canvasState.scale,
                    viewModel.canvasState.scale
                )

                try {
                    // 1. Base Image
                    baseBitmap?.let { bmp ->
                        if (!bmp.isRecycled) {
                            drawContext.canvas.nativeCanvas.drawBitmap(bmp, 0f, 0f, null)
                        }
                    }

                    // 1b. Red Outline Overlay for Translucent Canvas (Transparent canvas or new project)
                    val showCanvasOutline = project?.isTransparent == true || project?.thumbnailPath == null
                    if (showCanvasOutline) {
                        val canvasW = baseBitmap?.width?.toFloat() ?: (project?.width?.toFloat() ?: 1080f)
                        val canvasH = baseBitmap?.height?.toFloat() ?: (project?.height?.toFloat() ?: 1920f)
                        val currentScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                        val strokeW = 3f / currentScale
                        val cornerLen = 24f / currentScale

                        val outlinePaint = outlinePaintCache.apply { strokeWidth = strokeW }

                        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, canvasW, canvasH, outlinePaint)

                        // Corner L-shapes
                        drawContext.canvas.nativeCanvas.drawLine(0f, 0f, cornerLen, 0f, outlinePaint)
                        drawContext.canvas.nativeCanvas.drawLine(0f, 0f, 0f, cornerLen, outlinePaint)

                        drawContext.canvas.nativeCanvas.drawLine(canvasW, 0f, canvasW - cornerLen, 0f, outlinePaint)
                        drawContext.canvas.nativeCanvas.drawLine(canvasW, 0f, canvasW, cornerLen, outlinePaint)

                        drawContext.canvas.nativeCanvas.drawLine(0f, canvasH, cornerLen, canvasH, outlinePaint)
                        drawContext.canvas.nativeCanvas.drawLine(0f, canvasH, 0f, canvasH - cornerLen, outlinePaint)

                        drawContext.canvas.nativeCanvas.drawLine(canvasW, canvasH, canvasW - cornerLen, canvasH, outlinePaint)
                        drawContext.canvas.nativeCanvas.drawLine(canvasW, canvasH, canvasW, canvasH - cornerLen, outlinePaint)
                    }

                    // 2. Red Translucent Mask Selection Overlay (alpha = 0.25f)
                    // Baca dalam maskLock: flood latar menulis bitmap yang sama.
                    val maskTools = viewModel.maskSelectionTools
                    if (maskTools != null) {
                        synchronized(maskTools.maskLock) {
                            val maskBmp = maskTools.maskBitmap
                            if (!maskBmp.isRecycled) {
                                val maskPaint = maskPaintCache
                                drawContext.canvas.nativeCanvas.drawBitmap(maskBmp, 0f, 0f, maskPaint)
                            }
                        }
                    }

                    // 2b. Real-time Lasso visual path line overlay
                    viewModel.maskSelectionTools?.currentLassoPoints?.let { pts ->
                        if (pts.size >= 2) {
                            val currentScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                            val lassoPaint = lassoPaintCache.apply {
                                strokeWidth = 4f / currentScale
                                pathEffect = DashPathEffect(floatArrayOf(8f / currentScale, 8f / currentScale), 0f)
                            }
                            lassoPathCache.reset()
                            lassoPathCache.moveTo(pts.first().x, pts.first().y)
                            for (i in 1 until pts.size) {
                                lassoPathCache.lineTo(pts[i].x, pts[i].y)
                            }
                            drawContext.canvas.nativeCanvas.drawPath(lassoPathCache, lassoPaint)
                        }
                    }

                    // (Eyedropper overlay digambar paling akhir — di atas semua
                    // layer — lihat blok sebelum nativeCanvas.restore().)







                    // 3. Render Layers




                    var clipBase: Layer? = null
                    layers.forEach layerLoop@ { layer ->
                        if (!layer.clippingMask) clipBase = layer
                        val maskBase = if (layer.clippingMask) clipBase else null
                        // Base ada tapi tersembunyi -> ikut tersembunyi (seperti
                        // Photoshop). Tidak ada base sama sekali (posisi paling
                        // belakang) -> dirender normal tanpa clipping, BUKAN
                        // dihilangkan (dulu menghilang + tak bisa digerakkan).
                        if (layer.clippingMask && maskBase != null && !maskBase.isVisible) {
                            return@layerLoop
                        }
                        val clipW = baseBitmap?.width ?: (project?.width ?: 1080)
                        val clipH = baseBitmap?.height ?: (project?.height ?: 1920)
                        val clipMask = if (layer.clippingMask && maskBase != null && layer.isVisible) {
                            viewModel.clipMaskCache.maskFor(maskBase, clipW, clipH)
                        } else null
                        if (layer.isVisible) {
                            when (layer) {
                                is Layer.TextLayer -> {
                                    val layerAlpha = (layer.opacity * 255).toInt().coerceIn(0, 255)
                                    // saveLayer hanya bila perlu opacity/blend/clipping;
                                    // layer normal penuh tetap jalur cepat save().
                                    val needsLayer = layerAlpha < 255 ||
                                        layer.blendMode != com.mochits.app.model.LayerBlendMode.NORMAL ||
                                        clipMask != null
                                    val count = if (needsLayer) {
                                        drawContext.canvas.nativeCanvas.saveLayer(
                                            null,
                                            LayerCompositing.layerPaint(layerAlpha, layer.blendMode)
                                        )
                                    } else {
                                        drawContext.canvas.nativeCanvas.save()
                                    }

                                    val bounds: RectF = textRenderer.getTextBounds(layer)
                                    val textCenterX = bounds.centerX()
                                    val textCenterY = bounds.centerY()

                                    drawContext.canvas.nativeCanvas.save()
                                    if (layer.rotation != 0f) {
                                        drawContext.canvas.nativeCanvas.rotate(layer.rotation, textCenterX, textCenterY)
                                    }

                                    // Perspektif aktif: gambar bitmap warp, bukan runs langsung.
                                    var drewWarpedText = false
                                    val textQuad = layer.perspQuad
                                    if (textQuad != null && com.mochits.app.imaging.Perspective.isActive(textQuad)) {
                                        textRenderer.renderToBitmap(layer)?.let { (flat, origin) ->
                                            // Teks full-res (murah): warp tajam, tanpa blur upscale.
                                            viewModel.warpedBitmap(
                                                layer.id, flat, textRenderer.flatVersion, textQuad, 4096
                                            )?.let { entry ->
                                                val sc = entry.scale.coerceAtLeast(1e-6f)
                                                val left = origin.x + entry.offX
                                                val top = origin.y + entry.offY
                                                val warpPaint = perspPaintCache.apply { alpha = 255 }
                                                drawContext.canvas.nativeCanvas.drawBitmap(
                                                    entry.bitmap,
                                                    null,
                                                    android.graphics.RectF(
                                                        left, top,
                                                        left + entry.bitmap.width / sc,
                                                        top + entry.bitmap.height / sc
                                                    ),
                                                    warpPaint
                                                )
                                                drewWarpedText = true
                                            }
                                        }
                                    }
                                    if (!drewWarpedText) {
                                        // Warp mesh (eksklusif dengan perspektif).
                                        val textMesh = layer.meshGrid
                                        if (textMesh != null && com.mochits.app.imaging.Perspective.isMeshActive(textMesh)) {
                                            textRenderer.renderToBitmap(layer)?.let { (flat, origin) ->
                                                if (!flat.isRecycled) {
                                                    val meshPaint = perspPaintCache.apply { alpha = 255 }
                                                    drewWarpedText = com.mochits.app.imaging.Perspective.drawMeshBitmap(
                                                        drawContext.canvas.nativeCanvas,
                                                        flat,
                                                        origin.x, origin.y,
                                                        flat.width.toFloat(), flat.height.toFloat(),
                                                        textMesh,
                                                        meshPaint
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (!drewWarpedText) {
                                        textRenderer.drawStyledText(
                                            canvas = drawContext.canvas.nativeCanvas,
                                            layer = layer
                                        )
                                    }

                                    // Render bounding box & controls (Resize, Rotate, Delete, Stretch V/H) if selected
                                    if (layer.id == selectedLayerId) {
                                        val currentScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                                        val strokeW = 3f / currentScale
                                        val handleRadius = 24f / currentScale

                                        val boxPaint = boxPaintCache.apply {
                                            strokeWidth = strokeW
                                            pathEffect = DashPathEffect(floatArrayOf(10f / currentScale, 10f / currentScale), 0f)
                                        }
                                        // Outline seleksi: ikuti warp bila aktif (agar tidak
                                        // terlihat "nglebihin kotak"), kalau tidak kotaknya
                                        // digelembungkan setebal efek (stroke/glow/shadow).
                                        val warpQuad = layer.perspQuad
                                        val warpMesh = layer.meshGrid
                                        if (warpQuad != null && com.mochits.app.imaging.Perspective.isActive(warpQuad)) {
                                            // Blok seleksi sudah di dalam frame rotasi isi teks:
                                            // gambar sudut tanpa-rotasi, kanvas yang memutarnya.
                                            // Quad dinormalisasi ke box warp (padded), samakan.
                                            val outlineBox = textRenderer.getWarpBounds(layer)
                                            val flatCorners = perspCanvasCorners(warpQuad, outlineBox, 0f)
                                            val flatPath = android.graphics.Path()
                                            flatPath.moveTo(flatCorners[0].x, flatCorners[0].y)
                                            for (i in 1 until 4) flatPath.lineTo(flatCorners[i].x, flatCorners[i].y)
                                            flatPath.close()
                                            drawContext.canvas.nativeCanvas.drawPath(flatPath, boxPaint)
                                        } else if (warpMesh != null && com.mochits.app.imaging.Perspective.isMeshActive(warpMesh)) {
                                            val outlineBox = textRenderer.getWarpBounds(layer)
                                            val pts = meshCanvasPoints(warpMesh, outlineBox, 0f)
                                            val n = com.mochits.app.imaging.Perspective.MESH_N
                                            val meshPath = android.graphics.Path()
                                            // Sisi luar grid saja (atas, kanan, bawah, kiri).
                                            for (i in 0 until n) {
                                                val p = pts[i]
                                                if (i == 0) meshPath.moveTo(p.x, p.y) else meshPath.lineTo(p.x, p.y)
                                            }
                                            for (j in 1 until n) {
                                                val p = pts[j * n + (n - 1)]
                                                meshPath.lineTo(p.x, p.y)
                                            }
                                            for (i in n - 2 downTo 0) {
                                                val p = pts[(n - 1) * n + i]
                                                meshPath.lineTo(p.x, p.y)
                                            }
                                            for (j in n - 2 downTo 0) {
                                                val p = pts[j * n]
                                                meshPath.lineTo(p.x, p.y)
                                            }
                                            meshPath.close()
                                            drawContext.canvas.nativeCanvas.drawPath(meshPath, boxPaint)
                                        } else {
                                            val st = layer.style
                                            val fxPad = maxOf(
                                                st.strokeWidth,
                                                st.glowRadius,
                                                st.shadowRadius + kotlin.math.abs(st.shadowDx) + kotlin.math.abs(st.shadowDy),
                                                st.motionBlurRadius,
                                                0f
                                            ) + 2f
                                            val drawBox = android.graphics.RectF(
                                                bounds.left - fxPad,
                                                bounds.top - fxPad,
                                                bounds.right + fxPad,
                                                bounds.bottom + fxPad
                                            )
                                            if (layer.textContainerShape == com.mochits.app.model.TextContainerShape.OVAL) {
                                                drawContext.canvas.nativeCanvas.drawOval(drawBox, boxPaint)
                                            } else {
                                                drawContext.canvas.nativeCanvas.drawRect(drawBox, boxPaint)
                                            }
                                        }

                                        val handleFillPaint = handleFillPaintCache
                                        val handleStrokePaint = handleStrokePaintCache.apply { strokeWidth = strokeW }
                                        val anchorsMap = handleAnchors(bounds, currentScale).toMap()

                                        // 1. Bottom-Right Resize Handle (Diagonal Double-Arrow Icon ↗↙)
                                        val resizePos = anchorsMap[TextHandleType.RESIZE] ?: Offset(bounds.right, bounds.bottom)
                                        drawContext.canvas.nativeCanvas.drawCircle(resizePos.x, resizePos.y, handleRadius, resizeFillPaintCache)
                                        drawContext.canvas.nativeCanvas.drawCircle(resizePos.x, resizePos.y, handleRadius, handleStrokePaint)

                                        val resizeIconPaint = resizeIconPaintCache.apply { strokeWidth = 2.5f / currentScale }
                                        val diagOff = handleRadius * 0.45f
                                        drawContext.canvas.nativeCanvas.drawLine(
                                            resizePos.x - diagOff, resizePos.y + diagOff,
                                            resizePos.x + diagOff, resizePos.y - diagOff,
                                            resizeIconPaint
                                        )
                                        drawContext.canvas.nativeCanvas.drawLine(
                                            resizePos.x + diagOff, resizePos.y - diagOff,
                                            resizePos.x + diagOff - (diagOff * 0.6f), resizePos.y - diagOff,
                                            resizeIconPaint
                                        )
                                        drawContext.canvas.nativeCanvas.drawLine(
                                            resizePos.x + diagOff, resizePos.y - diagOff,
                                            resizePos.x + diagOff, resizePos.y - diagOff + (diagOff * 0.6f),
                                            resizeIconPaint
                                        )
                                        drawContext.canvas.nativeCanvas.drawLine(
                                            resizePos.x - diagOff, resizePos.y + diagOff,
                                            resizePos.x - diagOff + (diagOff * 0.6f), resizePos.y + diagOff,
                                            resizeIconPaint
                                        )
                                        drawContext.canvas.nativeCanvas.drawLine(
                                            resizePos.x - diagOff, resizePos.y + diagOff,
                                            resizePos.x - diagOff, resizePos.y + diagOff - (diagOff * 0.6f),
                                            resizeIconPaint
                                        )

                                        // 2. Top-Left Delete (X) Button (Red Circle + White "X" Icon)
                                        val deletePos = anchorsMap[TextHandleType.DELETE] ?: Offset(bounds.left, bounds.top)
                                        val xPaint = xPaintCache.apply { strokeWidth = 3f / currentScale }
                                        drawContext.canvas.nativeCanvas.drawCircle(deletePos.x, deletePos.y, handleRadius, deleteFillPaintCache)
                                        val crossOffset = handleRadius * 0.45f
                                        drawContext.canvas.nativeCanvas.drawLine(
                                            deletePos.x - crossOffset, deletePos.y - crossOffset,
                                            deletePos.x + crossOffset, deletePos.y + crossOffset, xPaint
                                        )
                                        drawContext.canvas.nativeCanvas.drawLine(
                                            deletePos.x + crossOffset, deletePos.y - crossOffset,
                                            deletePos.x - crossOffset, deletePos.y + crossOffset, xPaint
                                        )

                                        // 3. Top-Right Rotate Handle (Green Circle + Circular Arrow Icon)
                                        val rotatePos = anchorsMap[TextHandleType.ROTATE] ?: Offset(bounds.right, bounds.top)
                                        drawContext.canvas.nativeCanvas.drawCircle(rotatePos.x, rotatePos.y, handleRadius, rotateFillPaintCache)
                                        drawContext.canvas.nativeCanvas.drawCircle(rotatePos.x, rotatePos.y, handleRadius, handleStrokePaint)

                                        val rotateArcPaint = rotateArcPaintCache.apply { strokeWidth = 2.5f / currentScale }
                                        val arcR = handleRadius * 0.5f
                                        arcRectCache.set(
                                            rotatePos.x - arcR, rotatePos.y - arcR,
                                            rotatePos.x + arcR, rotatePos.y + arcR
                                        )
                                        drawContext.canvas.nativeCanvas.drawArc(arcRectCache, 45f, 270f, false, rotateArcPaint)
                                        val tipX = rotatePos.x + arcR * kotlin.math.cos(Math.toRadians(45.0)).toFloat()
                                        val tipY = rotatePos.y + arcR * kotlin.math.sin(Math.toRadians(45.0)).toFloat()
                                        rotateArrowPathCache.reset()
                                        rotateArrowPathCache.moveTo(tipX, tipY)
                                        rotateArrowPathCache.lineTo(tipX + 4f / currentScale, tipY - 5f / currentScale)
                                        rotateArrowPathCache.lineTo(tipX + 5f / currentScale, tipY + 4f / currentScale)
                                        rotateArrowPathCache.close()
                                        val rotateArrowPaint = rotateArrowPaintCache
                                        drawContext.canvas.nativeCanvas.drawPath(rotateArrowPathCache, rotateArrowPaint)

                                        // 4. Vertical Stretch Handle (Bottom Center - Pill + ↕ Arrow Icon)
                                        val stretchVPos = anchorsMap[TextHandleType.STRETCH_V] ?: Offset(bounds.centerX(), bounds.bottom + 40f / currentScale)
                                        val pillW = handleRadius * 1.6f
                                        val pillH = handleRadius * 0.9f
                                        val vArrowPaint = vArrowPaintCache.apply { strokeWidth = 2f / currentScale }

                                        pillRectCache.set(stretchVPos.x - pillW / 2f, stretchVPos.y - pillH / 2f, stretchVPos.x + pillW / 2f, stretchVPos.y + pillH / 2f)
                                        drawContext.canvas.nativeCanvas.drawRoundRect(pillRectCache, 6f, 6f, handleFillPaint)
                                        drawContext.canvas.nativeCanvas.drawRoundRect(pillRectCache, 6f, 6f, handleStrokePaint)

                                        val arrowLenV = pillH * 0.35f
                                        drawContext.canvas.nativeCanvas.drawLine(stretchVPos.x, stretchVPos.y - arrowLenV, stretchVPos.x, stretchVPos.y + arrowLenV, vArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchVPos.x, stretchVPos.y - arrowLenV, stretchVPos.x - 3f / currentScale, stretchVPos.y - arrowLenV + 3f / currentScale, vArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchVPos.x, stretchVPos.y - arrowLenV, stretchVPos.x + 3f / currentScale, stretchVPos.y - arrowLenV + 3f / currentScale, vArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchVPos.x, stretchVPos.y + arrowLenV, stretchVPos.x - 3f / currentScale, stretchVPos.y + arrowLenV - 3f / currentScale, vArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchVPos.x, stretchVPos.y + arrowLenV, stretchVPos.x + 3f / currentScale, stretchVPos.y + arrowLenV - 3f / currentScale, vArrowPaint)

                                        // 5. Horizontal Stretch Handle (Right Center - Pill + ↔ Arrow Icon)
                                        val stretchHPos = anchorsMap[TextHandleType.STRETCH_H] ?: Offset(bounds.right + 40f / currentScale, bounds.centerY())
                                        val pillHW = handleRadius * 0.9f
                                        val pillHH = handleRadius * 1.6f
                                        val hArrowPaint = hArrowPaintCache.apply { strokeWidth = 2f / currentScale }

                                        pillRectCache.set(stretchHPos.x - pillHW / 2f, stretchHPos.y - pillHH / 2f, stretchHPos.x + pillHW / 2f, stretchHPos.y + pillHH / 2f)
                                        drawContext.canvas.nativeCanvas.drawRoundRect(pillRectCache, 6f, 6f, handleFillPaint)
                                        drawContext.canvas.nativeCanvas.drawRoundRect(pillRectCache, 6f, 6f, handleStrokePaint)

                                        val arrowLenH = pillHW * 0.35f
                                        drawContext.canvas.nativeCanvas.drawLine(stretchHPos.x - arrowLenH, stretchHPos.y, stretchHPos.x + arrowLenH, stretchHPos.y, hArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchHPos.x - arrowLenH, stretchHPos.y, stretchHPos.x - arrowLenH + 3f / currentScale, stretchHPos.y - 3f / currentScale, hArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchHPos.x - arrowLenH, stretchHPos.y, stretchHPos.x - arrowLenH + 3f / currentScale, stretchHPos.y + 3f / currentScale, hArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchHPos.x + arrowLenH, stretchHPos.y, stretchHPos.x + arrowLenH - 3f / currentScale, stretchHPos.y - 3f / currentScale, hArrowPaint)
                                        drawContext.canvas.nativeCanvas.drawLine(stretchHPos.x + arrowLenH, stretchHPos.y, stretchHPos.x + arrowLenH - 3f / currentScale, stretchHPos.y + 3f / currentScale, hArrowPaint)
                                    }

                                    drawContext.canvas.nativeCanvas.restore()
                                    if (clipMask != null) {
                                        LayerCompositing.applyClipMask(
                                            drawContext.canvas.nativeCanvas,
                                            clipMask,
                                            clipW,
                                            clipH
                                        )
                                    }
                                    drawContext.canvas.nativeCanvas.restoreToCount(count)
                                }
                                is Layer.ImageLayer -> {
                                    val imgBmp = viewModel.resolveImageBitmap(layer)
                                    if (imgBmp != null && !imgBmp.isRecycled) {
                                        val layerAlpha = (layer.opacity * 255).toInt().coerceIn(0, 255)
                                        val needsLayer = layerAlpha < 255 ||
                                            layer.blendMode != com.mochits.app.model.LayerBlendMode.NORMAL ||
                                            clipMask != null
                                        val count = if (needsLayer) {
                                            drawContext.canvas.nativeCanvas.saveLayer(
                                                null,
                                                LayerCompositing.layerPaint(layerAlpha, layer.blendMode)
                                            )
                                        } else {
                                            drawContext.canvas.nativeCanvas.save()
                                        }
                                        val contentAlpha = if (needsLayer) 255 else layerAlpha
                                        val imgQuad = layer.perspQuad
                                        val imgQuadActive = imgQuad != null &&
                                            com.mochits.app.imaging.Perspective.isActive(imgQuad)
                                        val imgMesh = layer.meshGrid
                                        val imgMeshActive = imgMesh != null &&
                                            com.mochits.app.imaging.Perspective.isMeshActive(imgMesh)
                                        // Transform layer gambar (scaleX/scaleY + rotasi).
                                        // Diskip saat persp/mesh aktif (dua mode warp punya
                                        // ruangnya sendiri). Pivot: scale kiri-atas (x,y),
                                        // rotasi pusat kotak terskala — sama dengan hit-test
                                        // & handle box.
                                        val hasImgTransform = !imgQuadActive && !imgMeshActive &&
                                            (layer.scaleX != 1f || layer.scaleY != 1f || layer.rotation != 0f)
                                        var transformCount = -1
                                        if (hasImgTransform) {
                                            val nc = drawContext.canvas.nativeCanvas
                                            transformCount = nc.saveCount
                                            nc.save()
                                            if (layer.scaleX != 1f || layer.scaleY != 1f) {
                                                nc.scale(layer.scaleX, layer.scaleY, layer.x, layer.y)
                                            }
                                            if (layer.rotation != 0f) {
                                                val rotCx = layer.x + imgBmp.width * layer.scaleX / 2f
                                                val rotCy = layer.y + imgBmp.height * layer.scaleY / 2f
                                                nc.rotate(layer.rotation, rotCx, rotCy)
                                            }
                                        }
                                        if (imgQuadActive) {
                                            // Glow ikut di-warp selaras dengan isi.
                                            viewModel.resolveImageGlow(layer)?.let { (glowBmp, pad) ->
                                                if (!glowBmp.isRecycled) {
                                                    viewModel.resolveWarpedImageGlow(layer)?.let { ge ->
                                                        val gsc = ge.scale.coerceAtLeast(1e-6f)
                                                        val glowPaint = perspPaintCache.apply {
                                                            alpha = contentAlpha
                                                            colorFilter = null
                                                        }
                                                        drawContext.canvas.nativeCanvas.drawBitmap(
                                                            ge.bitmap,
                                                            null,
                                                            android.graphics.RectF(
                                                                layer.x - pad + ge.offX,
                                                                layer.y - pad + ge.offY,
                                                                layer.x - pad + ge.offX + ge.bitmap.width / gsc,
                                                                layer.y - pad + ge.offY + ge.bitmap.height / gsc
                                                            ),
                                                            glowPaint
                                                        )
                                                    }
                                                }
                                            }
                                        } else if (imgMeshActive) {
                                            // Glow ikut warp mesh selaras dengan isi.
                                            viewModel.resolveImageGlow(layer)?.let { (glowBmp, pad) ->
                                                if (!glowBmp.isRecycled) {
                                                    viewModel.meshGlowData(layer)?.let { mg ->
                                                        if (!mg.bitmap.isRecycled) {
                                                            val glowPaint = perspPaintCache.apply {
                                                                alpha = contentAlpha
                                                                colorFilter = null
                                                            }
                                                            com.mochits.app.imaging.Perspective.drawMeshBitmap(
                                                                drawContext.canvas.nativeCanvas,
                                                                mg.bitmap,
                                                                layer.x - pad, layer.y - pad,
                                                                imgBmp.width + 2f * pad,
                                                                imgBmp.height + 2f * pad,
                                                                mg.grid,
                                                                glowPaint
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            viewModel.resolveImageGlow(layer)?.let { (glowBmp, pad) ->
                                                if (!glowBmp.isRecycled) {
                                                    val glowPaint = alphaPaintCache.apply {
                                                        alpha = contentAlpha
                                                        colorFilter = null
                                                    }
                                                    drawContext.canvas.nativeCanvas.drawBitmap(
                                                        glowBmp, layer.x - pad, layer.y - pad, glowPaint
                                                    )
                                                }
                                            }
                                        }
                                        val imgPaint = alphaPaintCache.apply {
                                            alpha = contentAlpha
                                            colorFilter = com.mochits.app.imaging.ImageEffects.imageColorFilter(
                                                layer.grayscale, layer.brightness, layer.contrast
                                            )
                                        }
                                        // Perspektif aktif: gambar bitmap warp (tone tetap via filter).
                                        val imgWarped = if (imgQuad != null) {
                                            viewModel.resolveWarpedImage(layer)
                                        } else null
                                        if (imgWarped != null) {
                                            val sc = imgWarped.scale.coerceAtLeast(1e-6f)
                                            val warpPaint = perspPaintCache.apply {
                                                alpha = contentAlpha
                                                colorFilter = imgPaint.colorFilter
                                            }
                                            drawContext.canvas.nativeCanvas.drawBitmap(
                                                imgWarped.bitmap,
                                                null,
                                                android.graphics.RectF(
                                                    layer.x + imgWarped.offX,
                                                    layer.y + imgWarped.offY,
                                                    layer.x + imgWarped.offX + imgWarped.bitmap.width / sc,
                                                    layer.y + imgWarped.offY + imgWarped.bitmap.height / sc
                                                ),
                                                warpPaint
                                            )
                                        } else {
                                            val meshPaint = perspPaintCache.apply {
                                                alpha = contentAlpha
                                                colorFilter = imgPaint.colorFilter
                                            }
                                            // Warp mesh langsung full-res; fallback ke normal.
                                            val drewMesh = imgMeshActive && com.mochits.app.imaging.Perspective.drawMeshBitmap(
                                                drawContext.canvas.nativeCanvas,
                                                imgBmp,
                                                layer.x, layer.y,
                                                imgBmp.width.toFloat(), imgBmp.height.toFloat(),
                                                imgMesh,
                                                meshPaint
                                            )
                                            if (!drewMesh) {
                                                drawContext.canvas.nativeCanvas.drawBitmap(imgBmp, layer.x, layer.y, imgPaint)
                                            }
                                        }
                                        // Handle box layer gambar (sama fungsinya dengan kotak
                                        // teks): resize/rotate/stretch/delete. Diskip saat warp
                                        // aktif (persp/mesh punya kotaknya sendiri).
                                        if (layer.id == selectedLayerId && !imgQuadActive && !imgMeshActive) {
                                            val currentScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                                            val strokeW = 3f / currentScale
                                            val handleRadius = 24f / currentScale
                                            val bw = imgBmp.width * layer.scaleX
                                            val bh = imgBmp.height * layer.scaleY
                                            val bounds = android.graphics.RectF(
                                                layer.x, layer.y,
                                                layer.x + bw, layer.y + bh
                                            )
                                            val boxPaint = boxPaintCache.apply {
                                                strokeWidth = strokeW
                                                pathEffect = DashPathEffect(floatArrayOf(10f / currentScale, 10f / currentScale), 0f)
                                            }
                                            val nc = drawContext.canvas.nativeCanvas
                                            nc.save()
                                            if (layer.rotation != 0f) {
                                                nc.rotate(layer.rotation, bounds.centerX(), bounds.centerY())
                                            }
                                            nc.drawRect(bounds, boxPaint)
                                            val anchorsMap = handleAnchors(bounds, currentScale).toMap()
                                            val handleFillPaint = handleFillPaintCache
                                            val handleStrokePaint = handleStrokePaintCache.apply { strokeWidth = strokeW }

                                            val resizePos = anchorsMap[TextHandleType.RESIZE] ?: Offset(bounds.right, bounds.bottom)
                                            nc.drawCircle(resizePos.x, resizePos.y, handleRadius, resizeFillPaintCache)
                                            nc.drawCircle(resizePos.x, resizePos.y, handleRadius, handleStrokePaint)

                                            val deletePos = anchorsMap[TextHandleType.DELETE] ?: Offset(bounds.left, bounds.top)
                                            val xPaint = xPaintCache.apply { strokeWidth = 3f / currentScale }
                                            nc.drawCircle(deletePos.x, deletePos.y, handleRadius, deleteFillPaintCache)
                                            val crossOffset = handleRadius * 0.45f
                                            nc.drawLine(
                                                deletePos.x - crossOffset, deletePos.y - crossOffset,
                                                deletePos.x + crossOffset, deletePos.y + crossOffset, xPaint
                                            )
                                            nc.drawLine(
                                                deletePos.x + crossOffset, deletePos.y - crossOffset,
                                                deletePos.x - crossOffset, deletePos.y + crossOffset, xPaint
                                            )

                                            val rotatePos = anchorsMap[TextHandleType.ROTATE] ?: Offset(bounds.right, bounds.top)
                                            nc.drawCircle(rotatePos.x, rotatePos.y, handleRadius, rotateFillPaintCache)
                                            nc.drawCircle(rotatePos.x, rotatePos.y, handleRadius, handleStrokePaint)
                                            val rotateArcPaint = rotateArcPaintCache.apply { strokeWidth = 2.5f / currentScale }
                                            val arcRr = handleRadius * 0.5f
                                            arcRectCache.set(
                                                rotatePos.x - arcRr, rotatePos.y - arcRr,
                                                rotatePos.x + arcRr, rotatePos.y + arcRr
                                            )
                                            nc.drawArc(arcRectCache, 45f, 270f, false, rotateArcPaint)

                                            val stretchVPos = anchorsMap[TextHandleType.STRETCH_V]
                                                ?: Offset(bounds.centerX(), bounds.bottom + 40f / currentScale)
                                            val pillW = handleRadius * 1.6f
                                            val pillH = handleRadius * 0.9f
                                            pillRectCache.set(
                                                stretchVPos.x - pillW / 2f, stretchVPos.y - pillH / 2f,
                                                stretchVPos.x + pillW / 2f, stretchVPos.y + pillH / 2f
                                            )
                                            nc.drawRoundRect(pillRectCache, 6f, 6f, handleFillPaint)
                                            nc.drawRoundRect(pillRectCache, 6f, 6f, handleStrokePaint)

                                            val stretchHPos = anchorsMap[TextHandleType.STRETCH_H]
                                                ?: Offset(bounds.right + 40f / currentScale, bounds.centerY())
                                            val pillHW = handleRadius * 0.9f
                                            val pillHH = handleRadius * 1.6f
                                            pillRectCache.set(
                                                stretchHPos.x - pillHW / 2f, stretchHPos.y - pillHH / 2f,
                                                stretchHPos.x + pillHW / 2f, stretchHPos.y + pillHH / 2f
                                            )
                                            nc.drawRoundRect(pillRectCache, 6f, 6f, handleFillPaint)
                                            nc.drawRoundRect(pillRectCache, 6f, 6f, handleStrokePaint)
                                            nc.restore()
                                        }
                                        if (clipMask != null) {
                                            // Mask ukuran kanvas: kembalikan transform dulu
                                            // agar mask tidak ikut ter-scaling/miring.
                                            if (hasImgTransform) {
                                                drawContext.canvas.nativeCanvas.restoreToCount(transformCount)
                                            }
                                            LayerCompositing.applyClipMask(
                                                drawContext.canvas.nativeCanvas,
                                                clipMask,
                                                clipW,
                                                clipH
                                            )
                                        } else if (hasImgTransform) {
                                            drawContext.canvas.nativeCanvas.restoreToCount(transformCount)
                                        }
                                        drawContext.canvas.nativeCanvas.restoreToCount(count)
                                    }
                                }
                            }
                        }
                        // Garis panduan snap ke tengah kanvas.
                        if (!snapGuideX.isNaN() || !snapGuideY.isNaN()) {
                            val guidePaint = android.graphics.Paint().apply {
                                color = android.graphics.Color.parseColor("#4CAF50")
                                style = android.graphics.Paint.Style.STROKE
                                strokeWidth = 1.5f / viewModel.canvasState.scale.coerceAtLeast(0.1f)
                            }
                            if (!snapGuideX.isNaN()) {
                                drawContext.canvas.nativeCanvas.drawLine(
                                    snapGuideX, 0f, snapGuideX, baseBitmap?.height?.toFloat() ?: 1920f, guidePaint
                                )
                            }
                            if (!snapGuideY.isNaN()) {
                                drawContext.canvas.nativeCanvas.drawLine(
                                    0f, snapGuideY, baseBitmap?.width?.toFloat() ?: 1080f, snapGuideY, guidePaint
                                )
                            }
                        }

                    }
                } catch (t: Throwable) {
                    Logger.e("Error: ${t.message}", t)
                }

                // Overlay edit titik perspektif: quad + 4 handle sudut.
                val perspLayer = layers.find { it.id == perspEditId }
                if (perspLayer is Layer.TextLayer || perspLayer is Layer.ImageLayer) {
                    val pQuad: List<Float>? = when (perspLayer) {
                        is Layer.TextLayer -> perspLayer.perspQuad
                        is Layer.ImageLayer -> perspLayer.perspQuad
                        else -> null
                    }
                    val pBox: android.graphics.RectF? = when (perspLayer) {
                        // Box warp (termasuk bantalan efek) agar sejajar render.
                        is Layer.TextLayer -> textRenderer.getWarpBounds(perspLayer)
                        is Layer.ImageLayer -> viewModel.resolveImageBitmap(perspLayer)?.let { b ->
                            if (b.isRecycled) null else android.graphics.RectF(
                                perspLayer.x, perspLayer.y,
                                perspLayer.x + b.width, perspLayer.y + b.height
                            )
                        }
                        else -> null
                    }
                    if (pBox != null && pBox.width() > 1f && pBox.height() > 1f) {
                        val pScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                        val pRot = if (perspLayer is Layer.TextLayer) perspLayer.rotation else 0f
                        val corners = perspCanvasCorners(pQuad, pBox, pRot)
                        val quadPaint = boxPaintCache.apply { strokeWidth = 3f / pScale }
                        for (i in 0 until 4) {
                            val a = corners[i]
                            val b2 = corners[(i + 1) % 4]
                            drawContext.canvas.nativeCanvas.drawLine(a.x, a.y, b2.x, b2.y, quadPaint)
                        }
                        val hr = 24f / pScale
                        for (c in corners) {
                            drawContext.canvas.nativeCanvas.drawCircle(c.x, c.y, hr, handleFillPaintCache)
                            drawContext.canvas.nativeCanvas.drawCircle(
                                c.x, c.y, hr, handleStrokePaintCache.apply { strokeWidth = 3f / pScale }
                            )
                        }
                    }
                }

                // Overlay edit warp mesh: grid 4x4 + 16 handle titik.
                val meshLayer = layers.find { it.id == meshEditId }
                if (meshLayer is Layer.TextLayer || meshLayer is Layer.ImageLayer) {
                    val mGrid: List<Float>? = when (meshLayer) {
                        is Layer.TextLayer -> meshLayer.meshGrid
                        is Layer.ImageLayer -> meshLayer.meshGrid
                        else -> null
                    }
                    val mBox: android.graphics.RectF? = when (meshLayer) {
                        is Layer.TextLayer -> textRenderer.getWarpBounds(meshLayer)
                        is Layer.ImageLayer -> viewModel.resolveImageBitmap(meshLayer)?.let { b ->
                            if (b.isRecycled) null else android.graphics.RectF(
                                meshLayer.x, meshLayer.y,
                                meshLayer.x + b.width, meshLayer.y + b.height
                            )
                        }
                        else -> null
                    }
                    if (mBox != null && mBox.width() > 1f && mBox.height() > 1f) {
                        val mScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                        val mRot = if (meshLayer is Layer.TextLayer) meshLayer.rotation else 0f
                        val pts = meshCanvasPoints(mGrid, mBox, mRot)
                        val n = com.mochits.app.imaging.Perspective.MESH_N
                        val gridPaint = boxPaintCache.apply { strokeWidth = 2f / mScale }
                        for (j in 0 until n) {
                            for (i in 0 until n - 1) {
                                val a = pts[j * n + i]
                                val b2 = pts[j * n + i + 1]
                                drawContext.canvas.nativeCanvas.drawLine(a.x, a.y, b2.x, b2.y, gridPaint)
                                val c2 = pts[i * n + j]
                                val d2 = pts[(i + 1) * n + j]
                                drawContext.canvas.nativeCanvas.drawLine(c2.x, c2.y, d2.x, d2.y, gridPaint)
                            }
                        }
                        val mhr = 16f / mScale
                        for (p in pts) {
                            drawContext.canvas.nativeCanvas.drawCircle(p.x, p.y, mhr, handleFillPaintCache)
                            drawContext.canvas.nativeCanvas.drawCircle(
                                p.x, p.y, mhr, handleStrokePaintCache.apply { strokeWidth = 2.5f / mScale }
                            )
                        }
                    }
                }

                // 5. Eyedropper: kaca pembesar tepat di titik sampling.
                // Penanda melayang 96dp di atas jari (lihat handler gesture)
                // supaya bisa diarahkan tanpa tertutup jari; digambar paling
                // akhir AGAR di atas semua layer & overlay.
                if (isEyedropperActive && eyedropperCanvasPt != null) {
                    val pt = eyedropperCanvasPt!!
                    val currentScale = viewModel.canvasState.scale.coerceAtLeast(0.1f)
                    val nc = drawContext.canvas.nativeCanvas
                    val loupeR = 64.dp.toPx() / currentScale

                    // Kaca pembesar (loupe): piksel di sekitar titik sampling,
                    // zoom 4x nearest-neighbor biar tajam.
                    val srcBmp = viewModel.eyedropperSourceBitmap
                    if (srcBmp != null && srcBmp.width > 0 && srcBmp.height > 0) {
                        val zoom = 4f
                        var half = loupeR / zoom
                        val maxHalf = minOf(srcBmp.width, srcBmp.height) / 2f
                        if (half > maxHalf && maxHalf > 0f) half = maxHalf
                        val scx = pt.x.coerceIn(half, (srcBmp.width - half).coerceAtLeast(half))
                        val scy = pt.y.coerceIn(half, (srcBmp.height - half).coerceAtLeast(half))
                        val srcRect = android.graphics.Rect(
                            (scx - half).toInt(), (scy - half).toInt(),
                            (scx + half).toInt(), (scy + half).toInt()
                        )
                        val dstRect = RectF(pt.x - loupeR, pt.y - loupeR, pt.x + loupeR, pt.y + loupeR)

                        nc.save()
                        eyedropperPathCache.reset()
                        eyedropperPathCache.addCircle(pt.x, pt.y, loupeR, android.graphics.Path.Direction.CW)
                        nc.clipPath(eyedropperPathCache)
                        nc.drawBitmap(srcBmp, srcRect, dstRect, loupeBitmapPaint)
                        nc.restore()
                    }

                    // Cincin luar + crosshair tengah (titik piksel tersorot).
                    nc.drawCircle(pt.x, pt.y, loupeR, strokePaintCache.apply { strokeWidth = 3f / currentScale })
                    nc.drawCircle(pt.x, pt.y, loupeR + 1.5f / currentScale, loupeRingDarkPaint.apply { strokeWidth = 1.5f / currentScale })
                    val inArm = 9f / currentScale
                    val inPaint = strokePaintCache.apply { strokeWidth = 2f / currentScale }
                    nc.drawLine(pt.x - inArm, pt.y, pt.x + inArm, pt.y, inPaint)
                    nc.drawLine(pt.x, pt.y - inArm, pt.x, pt.y + inArm, inPaint)
                    nc.drawCircle(pt.x, pt.y, 1.5f / currentScale, fillPaintCache.apply { color = AndroidColor.WHITE })
                }

                drawContext.canvas.nativeCanvas.restore()
            }

            // Floating Confirm/Cancel Action Bar for Eyedropper (Pill Container)
            // Loading Overlay for Magic Wand Processing
            if (showWandOverlay) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .pointerInput(Unit) { },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = "Memproses seleksi Magic Wand...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            if (isEyedropperActive) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp, start = 16.dp, end = 16.dp)
                        .widthIn(max = 500.dp),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Left: Icon + Instruction
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Colorize,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Geser jari — lepas = pakai",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }

                        // Right: kode hex live + swatch + batal. Tanpa tombol
                        // Pilih: warna langsung terpakai saat jari diangkat.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val sampledCol = sampledColorPreview ?: AndroidColor.BLACK
                            Text(
                                text = ColorUtils.colorToHex(sampledCol, includeAlpha = (sampledCol ushr 24) < 255),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .background(
                                        color = Color(sampledCol),
                                        shape = androidx.compose.foundation.shape.CircleShape
                                    )
                                    .border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.outline,
                                        shape = androidx.compose.foundation.shape.CircleShape
                                    )
                            )

                            // Cancel Button
                            IconButton(
                                onClick = { viewModel.cancelEyedropper() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Batal",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Add Text Dialog
        if (showAddTextDialog) {
            AlertDialog(
                onDismissRequest = { showAddTextDialog = false },
                title = { Text("Tambah Layer Teks", style = MaterialTheme.typography.titleLarge) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = newTextValue,
                            onValueChange = { newTextValue = it },
                            label = { Text("Masukkan Teks") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OptionCycler(
                            label = "Shape",
                            options = listOf(
                                com.mochits.app.model.TextContainerShape.BOX,
                                com.mochits.app.model.TextContainerShape.OVAL
                            ),
                            selected = newTextShape,
                            onSelect = { newTextShape = it },
                            labelOf = {
                                if (it == com.mochits.app.model.TextContainerShape.OVAL) "Oval" else "Kotak"
                            }
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (newTextValue.isNotBlank()) {
                                viewModel.addTextLayer(
                                    newTextValue,
                                    shape = newTextShape,
                                    viewportWidth = currentViewportW,
                                    viewportHeight = currentViewportH
                                )
                                newTextValue = ""
                                showAddTextDialog = false
                            }
                        }
                    ) {
                        Text("Tambah")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddTextDialog = false }) {
                        Text("Batal")
                    }
                }
            )
        }

        if (isLoadingImage) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier.padding(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Memproses Gambar...",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }

        // Overlay saat tombol back ditekan: save butuh waktu, tanpa ini
        // aplikasi terlihat mati (tidak merespons) selama flush berjalan.
        if (isNavigatingBack) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier.padding(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Menyimpan proyek...",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }

        // Save As / Export / Rename Dialog
        if (showExportDialog) {
            val defaultFolderUri = viewModel.getDefaultExportFolderUri()
            val defaultFolderName = viewModel.getDefaultExportFolderName()
            val isFolderValid = viewModel.isExportFolderValid(defaultFolderUri)

            AlertDialog(
                onDismissRequest = { showExportDialog = false },
                title = { Text("Save As", style = MaterialTheme.typography.titleLarge) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = outputFileName,
                            onValueChange = {
                                outputFileName = it
                                projectTitleName = it
                            },
                            label = { Text("Nama Output / Nama Proyek") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Format:", style = MaterialTheme.typography.bodyMedium)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            listOf("PNG", "JPEG", "WEBP", "MTS").forEach { fmt ->
                                FilterChip(
                                    selected = selectedFormat == fmt,
                                    onClick = { selectedFormat = fmt },
                                    label = { Text(fmt) }
                                )
                            }
                        }
                        if (selectedFormat == "MTS") {
                            Text(
                                "Bundel proyek (.mts): bisa dibuka & diedit lagi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selectedFormat != "PNG" && selectedFormat != "MTS") {
                            Text("Kualitas: ${exportQuality.toInt()}%")
                            Slider(
                                value = exportQuality,
                                onValueChange = { exportQuality = it },
                                valueRange = 10f..100f
                            )
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Folder Output", style = MaterialTheme.typography.labelSmall)
                                Spacer(modifier = Modifier.height(2.dp))
                                if (defaultFolderUri != null && isFolderValid) {
                                    Text(
                                        text = defaultFolderName ?: defaultFolderUri.toString(),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Text(
                                        text = "Belum ada folder. Pilih saat menyimpan.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (outputFileName.isNotBlank() && outputFileName != project?.title) {
                                viewModel.updateProjectTitle(outputFileName)
                            }
                            showExportDialog = false
                            val saveName = if (outputFileName.isNotBlank()) outputFileName else "export"
                            val defaultFolder = viewModel.getDefaultExportFolderUri()
                            if (selectedFormat == "MTS") {
                                if (defaultFolder != null && viewModel.isExportFolderValid(defaultFolder)) {
                                    viewModel.exportBundleToTreeUri(defaultFolder, saveName) {}
                                } else {
                                    bundleExportLauncher.launch(
                                        com.mochits.app.project.ProjectBundle.fileNameFor(saveName)
                                    )
                                }
                            } else if (defaultFolder != null && viewModel.isExportFolderValid(defaultFolder)) {
                                performExportToTreeUri(
                                    context = context,
                                    viewModel = viewModel,
                                    treeUri = defaultFolder,
                                    saveName = saveName,
                                    selectedFormat = selectedFormat,
                                    exportQuality = exportQuality
                                )
                            } else {
                                pendingExportSaveName = saveName
                                pendingExportFormat = selectedFormat
                                pendingExportQuality = exportQuality
                                folderPickerLauncher.launch(null)
                            }
                        }
                    ) {
                        Text("Simpan & Ekspor")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showExportDialog = false }) {
                        Text("Batal")
                    }
                }
            )
        }
        if (showDownloadErrorDialog && lastDownloadError != null) {
            DownloadErrorDialog(
                errorInfo = lastDownloadError!!,
                onDismiss = { showDownloadErrorDialog = false }
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        tonalElevation = 2.dp,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

/**
 * Bingkai bersama untuk panel bawah Editor ber-height fraksi layar (Effect,
 * Font, Style, Layers, Script): gagang tarik, kepala satu baris ringkas, isi
 * yang bisa digulir, dan (opsional) aksi utama yang menempel di dasar panel
 * sehingga selalu terlihat tanpa scroll. Panel Erase dan Text memakai sheet
 * wrap-content [EditorSheetPanel].
 *
 * Tinggi default dibatasi 35% tinggi layar; pengguna dapat menarik gagang ke
 * atas untuk memperbesar hingga batas aman tanpa menutup seluruh kanvas.
 */
@Composable
private fun EditorBottomPanelFrame(
    title: String,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    headerActions: @Composable RowScope.() -> Unit = {},
    mainAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val defaultHeight = screenHeight * Dimens.editorPanelDefaultHeightFraction
    val maxHeight = minOf(
        screenHeight * Dimens.editorPanelMaxHeightFraction,
        (screenHeight - Dimens.editorPanelChromeReserve).coerceAtLeast(defaultHeight)
    ).coerceAtLeast(defaultHeight)
    val minHeight = minOf(Dimens.editorPanelMinHeight, defaultHeight)
    var heightOverride by remember { mutableStateOf<Dp?>(null) }
    val currentHeight = (heightOverride ?: defaultHeight).coerceIn(minHeight, maxHeight)
    val density = LocalDensity.current
    val dragState = rememberDraggableState { deltaPx ->
        val deltaDp = with(density) { deltaPx.toDp() }
        val base = heightOverride ?: defaultHeight
        heightOverride = (base - deltaDp).coerceIn(minHeight, maxHeight)
    }
    val dragHandleDescription = stringResource(R.string.editor_panel_drag_handle)
    val collapseDescription = stringResource(
        if (isCollapsed) R.string.editor_panel_expand else R.string.editor_panel_collapse
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = Dimens.editorPanelElevation,
        shape = RoundedCornerShape(
            topStart = Dimens.editorPanelCorner,
            topEnd = Dimens.editorPanelCorner
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(if (isCollapsed) Modifier else Modifier.height(currentHeight))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isCollapsed) Modifier else Modifier.fillMaxHeight())
        ) {
            val handleModifier = if (isCollapsed) {
                Modifier
            } else {
                Modifier
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical
                    )
                    .semantics { contentDescription = dragHandleDescription }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Dimens.editorPanelHandleTouchHeight)
                    .then(handleModifier),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape,
                    modifier = Modifier.size(
                        width = Dimens.editorPanelHandleWidth,
                        height = Dimens.editorPanelHandleHeight
                    )
                ) {}
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Dimens.touchTarget)
                    .padding(start = Spacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                headerActions()
                IconButton(onClick = onToggleCollapse) {
                    Icon(
                        if (isCollapsed) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = collapseDescription,
                        modifier = Modifier.size(Dimens.editorPanelHeaderIcon)
                    )
                }
            }
            if (!isCollapsed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    content()
                }
                // Aksi utama menempel di dasar panel: selalu terlihat tanpa
                // scroll, dan ikut tertutup saat panel diciutkan.
                mainAction?.let { action ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    ) {
                        action()
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorBottomBarAutoHide(
    activePanel: EditorPanel,
    onPanelSelect: (EditorPanel) -> Unit
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    // Official inset path (edge-to-edge / platforms that report IME insets).
    val imeByInsets = WindowInsets.ime.getBottom(density) > 0
    // Fallback for decor-fit windows with adjustResize: the content view
    // shrinks by the keyboard height while the configuration stays full size.
    var imeByWindowShrink by remember { mutableStateOf(false) }
    DisposableEffect(view, configuration.screenHeightDp, density) {
        val rootView = view.rootView
        val expectedHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }
        fun updateShrink() {
            val currentHeight = view.height
            imeByWindowShrink = expectedHeightPx > 0f &&
                currentHeight > 0 &&
                expectedHeightPx - currentHeight >
                expectedHeightPx * KEYBOARD_HEIGHT_FRACTION
        }
        updateShrink()
        val listener = ViewTreeObserver.OnGlobalLayoutListener { updateShrink() }
        rootView.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose {
            rootView.viewTreeObserver.removeOnGlobalLayoutListener(listener)
        }
    }
    if (!imeByInsets && !imeByWindowShrink) {
        EditorBottomBar(
            activePanel = activePanel,
            onPanelSelect = onPanelSelect
        )
    }
}

@Composable
fun EditorBottomBar(
    activePanel: EditorPanel,
    onPanelSelect: (EditorPanel) -> Unit
) {
    // Bar geser horizontal (seperti menu Effect): menu baru bisa ditambah
    // tanpa mengecilkan ikon yang sudah ada.
    Surface(
        tonalElevation = 3.dp,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.Start
        ) {
            NavigationBarItem(
            selected = activePanel == EditorPanel.ERASE || activePanel == EditorPanel.MASK || activePanel == EditorPanel.INPAINT,
            onClick = { onPanelSelect(EditorPanel.ERASE) },
            icon = { Icon(Icons.Default.CleaningServices, contentDescription = stringResource(R.string.editor_panel_erase)) },
            label = { Text(stringResource(R.string.editor_panel_erase), maxLines = 1) },
            modifier = Modifier.widthIn(min = 60.dp)
        )
        NavigationBarItem(
            selected = activePanel == EditorPanel.TEXT,
            onClick = { onPanelSelect(EditorPanel.TEXT) },
            icon = { Icon(Icons.Default.TextFields, contentDescription = stringResource(R.string.editor_panel_text)) },
            label = { Text(stringResource(R.string.editor_panel_text), maxLines = 1) },
            modifier = Modifier.widthIn(min = 60.dp)
        )
        NavigationBarItem(
            selected = activePanel == EditorPanel.EFFECT,
            onClick = { onPanelSelect(EditorPanel.EFFECT) },
            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = stringResource(R.string.editor_panel_effect)) },
            label = { Text(stringResource(R.string.editor_panel_effect), maxLines = 1) },
            modifier = Modifier.widthIn(min = 60.dp)
        )
        NavigationBarItem(
            selected = activePanel == EditorPanel.FONT,
            onClick = { onPanelSelect(EditorPanel.FONT) },
            icon = { Icon(Icons.Default.FontDownload, contentDescription = stringResource(R.string.editor_panel_font)) },
            label = { Text(stringResource(R.string.editor_panel_font), maxLines = 1) },
            modifier = Modifier.widthIn(min = 60.dp)
        )
        NavigationBarItem(
            selected = activePanel == EditorPanel.STYLE,
            onClick = { onPanelSelect(EditorPanel.STYLE) },
            icon = { Icon(Icons.Default.Style, contentDescription = stringResource(R.string.editor_panel_style)) },
            label = { Text(stringResource(R.string.editor_panel_style), maxLines = 1) },
            modifier = Modifier.widthIn(min = 60.dp)
        )
        }
    }
}

/**
 * Bingkai bersama sheet bawah Editor yang mengikuti tinggi isinya: permukaan
 * membulat di sudut atas, gagang yang selalu terlihat untuk membentangkan /
 * menciutkan panel, dan kolom isi berpadding 16dp dengan jarak antarbaris 12dp
 * serta ruang bawah 32dp. Dipakai panel Erase dan Text.
 */
@Composable
private fun EditorSheetPanel(
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val toggleDescription = stringResource(
        if (isCollapsed) R.string.editor_panel_expand else R.string.editor_panel_collapse
    )
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(
            topStart = Dimens.editorSheetCorner,
            topEnd = Dimens.editorSheetCorner
        ),
        shadowElevation = Dimens.editorPanelElevation,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Drag handle stays visible when collapsed; tap toggles the panel.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Dimens.editorSheetHandleTouchHeight)
                    .clickable(onClick = onToggleCollapse)
                    .semantics {
                        contentDescription = toggleDescription
                        role = Role.Button
                    },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape,
                    modifier = Modifier.size(
                        width = Dimens.editorPanelHandleWidth,
                        height = Dimens.editorPanelHandleHeight
                    )
                ) {}
            }

            if (!isCollapsed) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg)
                        .padding(bottom = Spacing.xxl),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    content = content
                )
            }
        }
    }
}

@Composable
fun EraseToolPanel(
    mode: MaskToolMode,
    brushSize: Float,
    magicWandTolerance: Float,
    magicWandExpand: Float = 0f,
    seedColor: Int? = null,
    selectedModel: EditorViewModel.InpaintModel,
    isProcessing: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float,
    hasMask: Boolean = false,
    onModeSelected: (MaskToolMode) -> Unit,
    onModelSelected: (EditorViewModel.InpaintModel) -> Unit,
    onSizeChange: (Float) -> Unit,
    onToleranceChange: (Float) -> Unit,
    onExpandChange: ((Float) -> Unit)? = null,
    onClear: () -> Unit,
    onInvert: () -> Unit,
    onRunErase: () -> Unit,
    isCollapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {}
) {
    val canRun = !isProcessing && !isDownloading && hasMask
    // Local drag state: the expensive re-dilate runs only on release,
    // keeping the slider smooth on big masks.
    var localExpand by remember(magicWandExpand) { mutableFloatStateOf(magicWandExpand) }

    EditorSheetPanel(
        isCollapsed = isCollapsed,
        onToggleCollapse = onToggleCollapse
    ) {
        // Four equal-width selection tools.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xxs)
        ) {
            EraseToolButton(
                label = stringResource(R.string.editor_erase_tool_brush),
                icon = Icons.Default.Brush,
                isSelected = mode == MaskToolMode.BRUSH,
                onClick = { onModeSelected(MaskToolMode.BRUSH) },
                modifier = Modifier.weight(1f)
            )
            EraseToolButton(
                label = stringResource(R.string.editor_erase_tool_eraser),
                icon = Icons.Default.AutoFixNormal,
                isSelected = mode == MaskToolMode.ERASER,
                onClick = { onModeSelected(MaskToolMode.ERASER) },
                modifier = Modifier.weight(1f)
            )
            EraseToolButton(
                label = stringResource(R.string.editor_erase_tool_lasso),
                icon = Icons.Default.Gesture,
                isSelected = mode == MaskToolMode.LASSO,
                onClick = { onModeSelected(MaskToolMode.LASSO) },
                modifier = Modifier.weight(1f)
            )
            EraseToolButton(
                label = stringResource(R.string.editor_erase_tool_wand),
                icon = Icons.Default.AutoFixHigh,
                isSelected = mode == MaskToolMode.MAGIC_WAND,
                onClick = { onModeSelected(MaskToolMode.MAGIC_WAND) },
                modifier = Modifier.weight(1f)
            )
        }

        // Size (brush/eraser) or tolerance (magic wand) row. Lasso does not
        // consume brushSize, so it only shows the selection actions.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (mode == MaskToolMode.LASSO) {
                Arrangement.spacedBy(Spacing.sm, Alignment.End)
            } else {
                Arrangement.spacedBy(Spacing.sm)
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (mode != MaskToolMode.LASSO) {
                Text(
                    text = if (mode == MaskToolMode.MAGIC_WAND) {
                        stringResource(R.string.editor_erase_tolerance)
                    } else {
                        stringResource(R.string.editor_erase_size)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                if (mode == MaskToolMode.MAGIC_WAND) {
                    Slider(
                        value = magicWandTolerance,
                        onValueChange = onToleranceChange,
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(
                            R.string.editor_erase_value_percent,
                            magicWandTolerance.toInt()
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                } else {
                    Slider(
                        value = brushSize.coerceIn(5f, 200f),
                        onValueChange = onSizeChange,
                        valueRange = 5f..200f,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(
                            R.string.editor_erase_value_px,
                            brushSize.toInt()
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            EraseIconAction(
                icon = Icons.Default.Flip,
                contentDescription = stringResource(R.string.editor_erase_invert),
                onClick = onInvert
            )
            EraseIconAction(
                icon = Icons.Default.DeleteSweep,
                contentDescription = stringResource(R.string.editor_erase_clear),
                onClick = onClear
            )
        }

        if (mode == MaskToolMode.MAGIC_WAND) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.editor_erase_expand),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                Slider(
                    value = localExpand,
                    onValueChange = { localExpand = it },
                    onValueChangeFinished = {
                        if (localExpand != magicWandExpand) {
                            onExpandChange?.invoke(localExpand)
                        }
                    },
                    valueRange = 0f..30f,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(
                        R.string.editor_erase_value_px,
                        localExpand.toInt()
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                if (seedColor != null) {
                    Box(
                        modifier = Modifier
                            .size(Dimens.editorSheetColorSwatch)
                            .background(
                                color = Color(seedColor),
                                shape = MaterialTheme.shapes.extraSmall
                            )
                    )
                    Text(
                        text = String.format(
                            java.util.Locale.US,
                            "#%06X",
                            seedColor and 0xFFFFFF
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        if (isDownloading) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Text(
                    text = stringResource(
                        R.string.editor_erase_lama_downloading,
                        (downloadProgress.coerceIn(0f, 1f) * 100).toInt()
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(
                    progress = { downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Dimens.editorSheetProgressHeight)
                )
            }
        }

        // Bottom row: model segmented control + primary action.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(Dimens.editorSheetControlCorner)
            ) {
                Row {
                    EraseModelSegment(
                        text = stringResource(R.string.editor_erase_model_telea),
                        isSelected = selectedModel == EditorViewModel.InpaintModel.TELEA,
                        onClick = {
                            onModelSelected(EditorViewModel.InpaintModel.TELEA)
                        }
                    )
                    EraseModelSegment(
                        text = stringResource(R.string.editor_erase_model_lama),
                        isSelected = selectedModel == EditorViewModel.InpaintModel.LAMA,
                        onClick = {
                            onModelSelected(EditorViewModel.InpaintModel.LAMA)
                        }
                    )
                }
            }
            EraseRunButton(
                isProcessing = isProcessing,
                enabled = canRun,
                onClick = onRunErase
            )
        }
    }
}

@Composable
private fun EraseToolButton(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val iconTint = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(Dimens.editorSheetToolHeight)
            .semantics {
                role = Role.Button
                selected = isSelected
            },
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
        color = containerColor,
        contentColor = contentColor
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(Dimens.iconMedium)
            )
            Spacer(modifier = Modifier.height(Spacing.xs))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun EraseIconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(Dimens.editorSheetActionSize)
            .semantics { role = Role.Button },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(Dimens.iconMedium)
            )
        }
    }
}

@Composable
private fun EraseModelSegment(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.semantics {
            role = Role.Button
            selected = isSelected
        },
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
        color = if (isSelected) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.background
        },
        contentColor = if (isSelected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = Dimens.buttonCompact36)
                .padding(horizontal = Spacing.sm),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun EraseRunButton(
    isProcessing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val active = enabled || isProcessing
    val containerColor = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (active) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val label = when {
        isProcessing -> stringResource(R.string.editor_panel_erase_processing)
        enabled -> stringResource(R.string.editor_panel_erase_run)
        else -> stringResource(R.string.editor_panel_erase_idle)
    }
    Surface(
        onClick = onClick,
        enabled = enabled && !isProcessing,
        modifier = Modifier.semantics { role = Role.Button },
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
        color = containerColor,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
                .padding(horizontal = Spacing.md),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(Dimens.iconSmall),
                    strokeWidth = Dimens.progressStroke,
                    color = contentColor
                )
                Spacer(modifier = Modifier.width(Spacing.xs))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun TextToolPanel(
    selectedLayer: Layer.TextLayer?,
    defaultStyle: TextStyleConfig,
    defaultShape: com.mochits.app.model.TextContainerShape,
    onAddText: (String, com.mochits.app.model.TextContainerShape) -> Unit,
    onUpdateTextContent: ((String) -> Unit)? = null,
    onUpdateStyle: (TextStyleConfig, Boolean) -> Unit,
    onUpdateContainerShape: ((com.mochits.app.model.TextContainerShape) -> Unit)? = null,
    onCapitalizationTransform: ((String) -> Unit)? = null,
    autoFocus: Boolean = false,
    onFocused: (() -> Unit)? = null,
    // Called once when a typing session starts (first keystroke after layer
    // switch or external change). Wire to saveUndoSnapshot() so typing creates
    // a single undo step instead of one heavy snapshot per character (which
    // also wiped the redo stack on every keystroke).
    onEditStart: (() -> Unit)? = null,
    // Called on every keystroke; wire to a throttled autoSave() so typed text
    // is durable without creating undo steps.
    onRequestAutosave: (() -> Unit)? = null,
    // Naik tiap undo/redo; dipakai membatalkan sesi ketik agar ketikan
    // berikutnya membuat titik undo baru + mengosongkan redoStack.
    historyRevision: Int = 0,
    // Rich text fase 1: daftar font untuk toolbar kata.
    allFonts: List<FontItem> = emptyList(),
    // Terapkan gaya kata [s, e): null = ikut layer. Wire ke applySpanStyle.
    onApplySpan: ((Int, Int, String?, String?, Float?, Int?, Boolean) -> Unit)? = null,
    // Hapus gaya kata [s, e). Wire ke clearSpanStyle.
    onClearSpan: ((Int, Int) -> Unit)? = null,
    // Mulai mode eyedropper utk warna kata (callback dipanggil dgn warna hasil sampling).
    onStartEyedropper: (((Int) -> Unit) -> Unit)? = null,
    isCollapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {}
) {
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(selectedLayer?.text ?: ""))
    }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    // Tracks which layer already banked its session snapshot. Reset on external
    // changes (undo, layer switch) so the next keystroke snapshots again.
    var editSnapshotLayerId by remember { mutableStateOf<String?>(null) }
    // Kunci sesi snapshot span (satu undo per ganti seleksi kata).
    var spanSnapshotKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedLayer?.id, selectedLayer?.text) {
        val incoming = selectedLayer?.text ?: ""
        if (incoming != fieldValue.text) {
            fieldValue = TextFieldValue(incoming)
            editSnapshotLayerId = null
            spanSnapshotKey = null
        }
    }

    // Navigasi histori (undo/redo) membatalkan sesi ketik, bahkan bila teks
    // layer terpilih tidak berubah — ketikan berikutnya harus membuat titik
    // undo baru dan mengosongkan redoStack.
    LaunchedEffect(historyRevision) {
        editSnapshotLayerId = null
        spanSnapshotKey = null
    }

    LaunchedEffect(autoFocus, selectedLayer?.id) {
        if (autoFocus && selectedLayer != null) {
            kotlinx.coroutines.delay(100)
            try {
                focusRequester.requestFocus()
                onFocused?.invoke()
            } catch (e: Exception) {
                com.mochits.app.util.Logger.e("Failed to request focus: ${e.message}")
            }
        }
    }

    val currentStyle = selectedLayer?.style ?: defaultStyle
    // Bentuk untuk teks baru (diingat mengikuti pilihan terakhir).
    var pendingShape by remember(defaultShape) {
        mutableStateOf(defaultShape)
    }

    val snappedRange = remember(fieldValue, selectedLayer?.id, selectedLayer?.text) {
        if (selectedLayer == null || fieldValue.selection.collapsed) {
            null
        } else {
            snapToWords(fieldValue.text, fieldValue.selection.start, fieldValue.selection.end)
        }
    }
    LaunchedEffect(snappedRange, selectedLayer?.id) {
        spanSnapshotKey = null
    }
    val editingWord = snappedRange != null && selectedLayer != null
    // Hiding on entering word mode keeps focus and the selection intact so
    // the word-style panel stays visible. The effect is keyed only on the
    // boolean, not the range, so dragging selection handles never re-triggers
    // hide/show and the keyboard does not flicker.
    LaunchedEffect(editingWord) {
        if (editingWord) {
            keyboardController?.hide()
        }
    }

    val fontCustomTag = stringResource(R.string.editor_text_font_custom)
    val fontBuiltinTag = stringResource(R.string.editor_text_font_builtin)
    val fontLabelFormat = stringResource(R.string.editor_text_font_label_with_suffix)
    val fontEntries = remember(
        allFonts,
        fontCustomTag,
        fontBuiltinTag,
        fontLabelFormat
    ) {
        buildFontMenuEntries(
            fonts = allFonts,
            customTag = fontCustomTag,
            builtInTag = fontBuiltinTag,
            labelFormat = fontLabelFormat
        )
    }

    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val sheetMaxHeight = screenHeight * Dimens.editorPanelMaxHeightFraction
    val primaryEnabled = fieldValue.text.isNotBlank()
    val primaryText = stringResource(
        if (selectedLayer != null) {
            R.string.editor_panel_text_save
        } else {
            R.string.editor_panel_text_add
        }
    )
    val onPrimaryAction = {
        if (fieldValue.text.isNotBlank()) {
            if (selectedLayer != null) {
                onUpdateTextContent?.invoke(fieldValue.text)
            } else {
                onAddText(fieldValue.text, pendingShape)
                fieldValue = TextFieldValue("")
            }
        }
    }

    EditorSheetPanel(
        isCollapsed = isCollapsed,
        onToggleCollapse = onToggleCollapse,
        modifier = Modifier.heightIn(max = sheetMaxHeight)
    ) {
        // 1. Kolom teks tanpa garis tepi, maksimal 3 baris.
        TextField(
            value = fieldValue,
            onValueChange = { fv ->
                fieldValue = fv
                val newText = fv.text
                if (selectedLayer != null) {
                    if (editSnapshotLayerId != selectedLayer.id) {
                        editSnapshotLayerId = selectedLayer.id
                        onEditStart?.invoke()
                    }
                    onUpdateTextContent?.invoke(newText)
                    onRequestAutosave?.invoke()
                }
            },
            placeholder = {
                Text(text = stringResource(R.string.editor_text_placeholder))
            },
            maxLines = 3,
            shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.background,
                unfocusedContainerColor = MaterialTheme.colorScheme.background,
                disabledContainerColor = MaterialTheme.colorScheme.background,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
        )

        // Middle section wraps its content and only scrolls when height is
        // tight (mis. keyboard terbuka), sehingga kolom teks & tombol utama
        // selalu terlihat.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            if (snappedRange != null && selectedLayer != null) {
                val s = snappedRange.first
                val e = snappedRange.last + 1
                val layerNow = selectedLayer
                val spanHere = layerNow.richSpans.firstOrNull { s in it.start until it.end }
                val effFontName = spanHere?.fontName ?: layerNow.style.fontName
                val effFontStyle = spanHere?.fontStyle ?: layerNow.style.fontStyle
                val effFontSize = spanHere?.fontSize ?: layerNow.style.fontSize
                val effColor = spanHere?.textColor ?: layerNow.style.textColor
                val sessionKey = "${layerNow.id}:$s-$e"
                var colorPanelOpen by remember(snappedRange) { mutableStateOf(false) }
                var fontPickerOpen by remember(snappedRange) { mutableStateOf(false) }
                fun bankSpanSnapshot() {
                    if (spanSnapshotKey != sessionKey) {
                        spanSnapshotKey = sessionKey
                        onEditStart?.invoke()
                    }
                }
                val kataLabel = try {
                    layerNow.text.substring(s, e.coerceAtMost(layerNow.text.length)).take(24)
                } catch (_: Exception) {
                    ""
                }
                val effHex = String.format(java.util.Locale.US, "#%06X", effColor and 0xFFFFFF)

                // Gaya kata “…” + Reset.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.editor_text_word_style, kataLabel),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    SheetTextAction(
                        text = stringResource(R.string.editor_text_reset),
                        onClick = {
                            bankSpanSnapshot()
                            onClearSpan?.invoke(s, e)
                        }
                    )
                }

                // Warna kata: pipet, titik preset 28dp (sentuh 44dp), tombol
                // "+" warna kustom, dan kode hex.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SheetCircleIconButton(
                        icon = Icons.Default.Colorize,
                        description = stringResource(R.string.editor_text_eyedropper),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = {
                            onStartEyedropper?.invoke { sampledCol ->
                                bankSpanSnapshot()
                                onApplySpan?.invoke(s, e, null, null, null, sampledCol, false)
                            }
                        }
                    )
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(ColorUtils.defaultPresetColors, key = { it }) { c ->
                            val isSelected = !colorPanelOpen &&
                                (effColor and 0x00FFFFFF) == (c and 0x00FFFFFF)
                            SheetColorDot(
                                color = c,
                                isSelected = isSelected,
                                description = stringResource(
                                    R.string.editor_text_color_preset,
                                    String.format(java.util.Locale.US, "#%06X", c and 0xFFFFFF)
                                ),
                                onClick = {
                                    bankSpanSnapshot()
                                    onApplySpan?.invoke(s, e, null, null, null, c, false)
                                }
                            )
                        }
                    }
                    Surface(
                        onClick = { colorPanelOpen = !colorPanelOpen },
                        modifier = Modifier
                            .size(Dimens.editorSheetActionSize)
                            .semantics {
                                role = Role.Button
                                selected = colorPanelOpen
                            },
                        shape = CircleShape,
                        color = Color.Transparent
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(Dimens.editorSheetColorDot)
                                    .background(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = CircleShape
                                    )
                                    .border(
                                        width = if (colorPanelOpen) {
                                            Dimens.swatchSelectedBorder
                                        } else {
                                            Dimens.swatchBorder
                                        },
                                        color = if (colorPanelOpen) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        },
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.editor_text_custom_color),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(Dimens.iconSmall)
                                )
                            }
                        }
                    }
                    Text(
                        text = effHex,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (colorPanelOpen) {
                    CustomColorPanel(
                        initialColor = effColor,
                        onColorChange = { c ->
                            bankSpanSnapshot()
                            onApplySpan?.invoke(s, e, null, null, null, c, false)
                        },
                        onClose = { colorPanelOpen = false }
                    )
                }

                val activeFontEntry = fontEntries.firstOrNull {
                    it.font.name == effFontName
                } ?: fontEntries.firstOrNull {
                    it.font.name.equals(effFontName, ignoreCase = true)
                } ?: fontEntries.firstOrNull()
                val onPickFont: (FontItem) -> Unit = { font ->
                    bankSpanSnapshot()
                    onApplySpan?.invoke(s, e, font.name, null, null, null, false)
                }
                val onDecreaseSize: () -> Unit = {
                    bankSpanSnapshot()
                    onApplySpan?.invoke(
                        s, e, null, null,
                        (effFontSize - 2f).coerceAtLeast(10f), null, false
                    )
                }
                val onIncreaseSize: () -> Unit = {
                    bankSpanSnapshot()
                    onApplySpan?.invoke(
                        s, e, null, null,
                        (effFontSize + 2f).coerceAtMost(300f), null, false
                    )
                }
                val onToggleBold: () -> Unit = {
                    bankSpanSnapshot()
                    val next = when (effFontStyle) {
                        "Bold" -> "Regular"
                        "BoldItalic" -> "Italic"
                        "Italic" -> "BoldItalic"
                        else -> "Bold"
                    }
                    onApplySpan?.invoke(s, e, null, next, null, null, false)
                }
                val onToggleItalic: () -> Unit = {
                    bankSpanSnapshot()
                    val next = when (effFontStyle) {
                        "Italic" -> "Regular"
                        "BoldItalic" -> "Bold"
                        "Bold" -> "BoldItalic"
                        else -> "Italic"
                    }
                    onApplySpan?.invoke(s, e, null, next, null, null, false)
                }

                // Compact rows keep font + size + B/I inline when there is room.
                // On narrow widths (360dp phones) the font picker moves to its
                // own full-width row so its name is not truncated.
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackFontRow = maxWidth < Dimens.editorTextFontInlineMinWidth
                    if (stackFontRow) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                        ) {
                            if (activeFontEntry != null) {
                                SheetFontPicker(
                                    entries = fontEntries,
                                    activeEntry = activeFontEntry,
                                    expanded = fontPickerOpen,
                                    onExpandedChange = { fontPickerOpen = it },
                                    onPick = onPickFont,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            SheetWordSizeStyleControls(
                                fontSize = effFontSize,
                                fontStyle = effFontStyle,
                                onDecreaseSize = onDecreaseSize,
                                onIncreaseSize = onIncreaseSize,
                                onToggleBold = onToggleBold,
                                onToggleItalic = onToggleItalic,
                                modifier = Modifier.align(Alignment.End)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeFontEntry != null) {
                                SheetFontPicker(
                                    entries = fontEntries,
                                    activeEntry = activeFontEntry,
                                    expanded = fontPickerOpen,
                                    onExpandedChange = { fontPickerOpen = it },
                                    onPick = onPickFont,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            SheetWordSizeStyleControls(
                                fontSize = effFontSize,
                                fontStyle = effFontStyle,
                                onDecreaseSize = onDecreaseSize,
                                onIncreaseSize = onIncreaseSize,
                                onToggleBold = onToggleBold,
                                onToggleItalic = onToggleItalic
                            )
                        }
                    }
                }
            } else {
                // Baris 2: rata kiri/tengah/kanan + bentuk Kotak/Oval.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SheetSegmentedGroup {
                        SheetSegment(
                            isSelected = currentStyle.alignment ==
                                com.mochits.app.model.TextAlignment.LEFT,
                            onClick = {
                                onUpdateStyle(
                                    currentStyle.copy(
                                        alignment = com.mochits.app.model.TextAlignment.LEFT
                                    ),
                                    true
                                )
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatAlignLeft,
                                contentDescription = stringResource(R.string.editor_text_align_left),
                                modifier = Modifier.size(Dimens.iconMedium)
                            )
                        }
                        SheetSegment(
                            isSelected = currentStyle.alignment ==
                                com.mochits.app.model.TextAlignment.CENTER,
                            onClick = {
                                onUpdateStyle(
                                    currentStyle.copy(
                                        alignment = com.mochits.app.model.TextAlignment.CENTER
                                    ),
                                    true
                                )
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.FormatAlignCenter,
                                contentDescription = stringResource(R.string.editor_text_align_center),
                                modifier = Modifier.size(Dimens.iconMedium)
                            )
                        }
                        SheetSegment(
                            isSelected = currentStyle.alignment ==
                                com.mochits.app.model.TextAlignment.RIGHT,
                            onClick = {
                                onUpdateStyle(
                                    currentStyle.copy(
                                        alignment = com.mochits.app.model.TextAlignment.RIGHT
                                    ),
                                    true
                                )
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatAlignRight,
                                contentDescription = stringResource(R.string.editor_text_align_right),
                                modifier = Modifier.size(Dimens.iconMedium)
                            )
                        }
                    }
                    val activeShape = selectedLayer?.textContainerShape ?: pendingShape
                    SheetSegmentedGroup {
                        SheetSegment(
                            isSelected = activeShape ==
                                com.mochits.app.model.TextContainerShape.BOX,
                            onClick = {
                                if (selectedLayer != null) {
                                    onUpdateContainerShape?.invoke(
                                        com.mochits.app.model.TextContainerShape.BOX
                                    )
                                } else {
                                    pendingShape = com.mochits.app.model.TextContainerShape.BOX
                                }
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.editor_text_shape_box),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        SheetSegment(
                            isSelected = activeShape ==
                                com.mochits.app.model.TextContainerShape.OVAL,
                            onClick = {
                                if (selectedLayer != null) {
                                    onUpdateContainerShape?.invoke(
                                        com.mochits.app.model.TextContainerShape.OVAL
                                    )
                                } else {
                                    pendingShape = com.mochits.app.model.TextContainerShape.OVAL
                                }
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.editor_text_shape_oval),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // Footer tetap: kasus AA | aa | Aa (kiri) + tombol utama (kanan).
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!editingWord && selectedLayer != null && onCapitalizationTransform != null) {
                SheetSegmentedGroup {
                    SheetSegment(
                        description = stringResource(R.string.editor_text_case_upper_desc),
                        onClick = { onCapitalizationTransform("uppercase") }
                    ) {
                        Text(
                            text = stringResource(R.string.editor_text_case_upper),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    SheetSegment(
                        description = stringResource(R.string.editor_text_case_lower_desc),
                        onClick = { onCapitalizationTransform("lowercase") }
                    ) {
                        Text(
                            text = stringResource(R.string.editor_text_case_lower),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    SheetSegment(
                        description = stringResource(R.string.editor_text_case_title_desc),
                        onClick = { onCapitalizationTransform("titlecase") }
                    ) {
                        Text(
                            text = stringResource(R.string.editor_text_case_title),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier)
            }
            SheetPrimaryButton(
                text = primaryText,
                enabled = primaryEnabled,
                onClick = onPrimaryAction
            )
        }
    }
}

private data class FontMenuEntry(
    val font: FontItem,
    val label: String
)

private fun fontFileExtension(font: FontItem): String {
    val path = font.filePath ?: font.assetPath ?: return ""
    val fileName = path.substringAfterLast('/').substringAfterLast('\\')
    if (!fileName.contains('.')) return ""
    return fileName.substringAfterLast('.').uppercase(java.util.Locale.ROOT)
}

private fun hasDuplicateStrings(values: List<String>): Boolean {
    val seen = mutableSetOf<String>()
    return values.any { !seen.add(it) }
}

/**
 * Builds dropdown entries with unique labels. Duplicate display names from
 * different files are disambiguated by source (custom/built-in), file
 * extension, then a numeric suffix when files still collide.
 */
private fun buildFontMenuEntries(
    fonts: List<FontItem>,
    customTag: String,
    builtInTag: String,
    labelFormat: String
): List<FontMenuEntry> {
    val uniqueFonts = fonts.distinct()
    val entries = mutableListOf<FontMenuEntry>()
    val groups = uniqueFonts.groupBy { it.name.trim().lowercase(java.util.Locale.ROOT) }
    for (group in groups.values) {
        if (group.size == 1) {
            entries += FontMenuEntry(group[0], group[0].name)
            continue
        }
        val hasCustom = group.any { it.isCustom }
        val hasBuiltIn = group.any { !it.isCustom }
        val tags = group.map { font ->
            when {
                hasCustom && hasBuiltIn -> if (font.isCustom) customTag else builtInTag
                hasCustom -> customTag
                else -> ""
            }
        }.toMutableList()
        if (hasDuplicateStrings(tags)) {
            for (i in group.indices) {
                val ext = fontFileExtension(group[i])
                if (ext.isNotEmpty() && !tags[i].contains(ext)) {
                    tags[i] = listOf(tags[i], ext)
                        .filter { it.isNotEmpty() }
                        .joinToString(" ")
                }
            }
        }
        if (hasDuplicateStrings(tags)) {
            val seen = mutableMapOf<String, Int>()
            for (i in group.indices) {
                val base = if (tags[i].isEmpty()) group[i].name else tags[i]
                val count = (seen[base] ?: 0) + 1
                seen[base] = count
                tags[i] = if (count == 1) base else "$base $count"
            }
        }
        group.forEachIndexed { index, font ->
            val tag = tags[index]
            val label = if (tag.isEmpty()) {
                font.name
            } else {
                String.format(
                    java.util.Locale.getDefault(),
                    labelFormat,
                    font.name,
                    tag
                )
            }
            entries += FontMenuEntry(font, label)
        }
    }
    return entries
}

@Composable
private fun SheetFontPicker(
    entries: List<FontMenuEntry>,
    activeEntry: FontMenuEntry,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onPick: (FontItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Surface(
            onClick = { onExpandedChange(true) },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { role = Role.Button },
            shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
                    .padding(horizontal = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = activeEntry.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) {
                        Icons.Default.KeyboardArrowUp
                    } else {
                        Icons.Default.KeyboardArrowDown
                    },
                    contentDescription = stringResource(R.string.editor_text_font_picker),
                    modifier = Modifier.size(Dimens.iconSmall)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.heightIn(max = Dimens.editorFontMenuMaxHeight)
        ) {
            entries.forEach { entry ->
                val isSelected = entry === activeEntry
                DropdownMenuItem(
                    text = {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = stringResource(
                                    R.string.editor_text_font_selected
                                ),
                                modifier = Modifier.size(Dimens.iconSmall)
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.semantics { selected = isSelected },
                    onClick = {
                        onPick(entry.font)
                        onExpandedChange(false)
                    }
                )
            }
        }
    }
}

@Composable
private fun SheetWordSizeStyleControls(
    fontSize: Float,
    fontStyle: String,
    onDecreaseSize: () -> Unit,
    onIncreaseSize: () -> Unit,
    onToggleBold: () -> Unit,
    onToggleItalic: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SheetSegmentedGroup {
            SheetSegment(onClick = onDecreaseSize) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = stringResource(R.string.editor_text_size_smaller),
                    modifier = Modifier.size(Dimens.iconSmall)
                )
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
                    .widthIn(min = Dimens.editorSheetSizeValueWidth),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = fontSize.toInt().toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
            SheetSegment(onClick = onIncreaseSize) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.editor_text_size_larger),
                    modifier = Modifier.size(Dimens.iconSmall)
                )
            }
        }
        SheetSegmentedGroup {
            SheetSegment(
                isSelected = fontStyle == "Bold" || fontStyle == "BoldItalic",
                description = stringResource(R.string.editor_text_bold_desc),
                onClick = onToggleBold
            ) {
                Text(
                    text = stringResource(R.string.editor_text_bold),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
            SheetSegment(
                isSelected = fontStyle == "Italic" || fontStyle == "BoldItalic",
                description = stringResource(R.string.editor_text_italic_desc),
                onClick = onToggleItalic
            ) {
                Text(
                    text = stringResource(R.string.editor_text_italic),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontStyle = FontStyle.Italic
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Grup segmented: latar `colorScheme.background`, sudut 10dp; segmen aktif
 * memakai `surfaceVariant` dan tinggi visual 44dp.
 */
@Composable
private fun SheetSegmentedGroup(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun SheetSegment(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean? = null,
    description: String? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
            .semantics {
                role = Role.Button
                if (isSelected != null) selected = isSelected == true
                if (description != null) contentDescription = description
            },
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
        color = if (isSelected == true) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.background
        },
        contentColor = if (isSelected == true) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
                .padding(horizontal = Spacing.md),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

@Composable
private fun SheetTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
            .semantics { role = Role.Button },
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
        color = MaterialTheme.colorScheme.background,
        contentColor = if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
                .padding(horizontal = Spacing.md),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SheetColorDot(
    color: Int,
    isSelected: Boolean,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(Dimens.editorSheetActionSize)
            .semantics {
                role = Role.Button
                contentDescription = description
                selected = isSelected
            },
        shape = CircleShape,
        color = Color.Transparent
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(Dimens.editorSheetColorDot)
                    .background(color = Color(color), shape = CircleShape)
                    .border(
                        width = if (isSelected) {
                            Dimens.swatchSelectedBorder
                        } else {
                            Dimens.swatchBorder
                        },
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = stringResource(R.string.editor_text_color_selected),
                        tint = if (ColorUtils.isLightColor(color)) Color.Black else Color.White,
                        modifier = Modifier.size(Dimens.iconSmall)
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetCircleIconButton(
    icon: ImageVector,
    description: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(Dimens.editorSheetActionSize)
            .semantics { role = Role.Button },
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                modifier = Modifier.size(Dimens.iconMedium)
            )
        }
    }
}

@Composable
private fun SheetPrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
            .semantics { role = Role.Button },
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
        color = if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        contentColor = if (enabled) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
                .padding(horizontal = Spacing.lg),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun SimpleColorPickerRow(
    selectedColor: Int,
    onColorSelected: (Int) -> Unit
) {
    var showCustomHexDialog by remember { mutableStateOf(false) }
    var hexInput by remember { mutableStateOf("") }
    var isHexError by remember { mutableStateOf(false) }

    val colors = com.mochits.app.ui.color.ColorUtils.defaultPresetColors
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        items(colors) { c ->
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(Color(c), shape = androidx.compose.foundation.shape.CircleShape)
                    .border(
                        width = if (selectedColor == c) 2.5.dp else 1.dp,
                        color = if (selectedColor == c) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = androidx.compose.foundation.shape.CircleShape
                    )
                    .clickable { onColorSelected(c) },
                contentAlignment = Alignment.Center
            ) {
                if (selectedColor == c) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = if (com.mochits.app.ui.color.ColorUtils.isLightColor(c)) Color.Black else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        item {
            IconButton(
                onClick = {
                    hexInput = String.format("#%06X", 0xFFFFFF and selectedColor)
                    isHexError = false
                    showCustomHexDialog = true
                },
                modifier = Modifier
                    .size(38.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, shape = androidx.compose.foundation.shape.CircleShape)
            ) {
                Icon(
                    Icons.Default.Palette,
                    contentDescription = "Hex kustom",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }

    if (showCustomHexDialog) {
        AlertDialog(
            onDismissRequest = { showCustomHexDialog = false },
            title = { Text("Pilih Warna Kustom (Hex)", style = MaterialTheme.typography.titleMedium) },
            text = {
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = {
                        hexInput = it
                        isHexError = try {
                            AndroidColor.parseColor(it)
                            false
                        } catch (_: Throwable) {
                            true
                        }
                    },
                    label = { Text("Hex (contoh: #FF5722)") },
                    supportingText = {
                        if (isHexError) {
                            Text("Format salah, contoh valid: #FF5722", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    isError = isHexError,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            val parsed = AndroidColor.parseColor(hexInput)
                            onColorSelected(parsed)
                            showCustomHexDialog = false
                        } catch (_: Throwable) {
                            isHexError = true
                        }
                    }
                ) {
                    Text("Terapkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomHexDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

private enum class EffectType {
    OPACITY,
    TEXT_COLOR,
    STROKE,
    DROP_SHADOW,
    MOTION_BLUR,
    GLOW,
    PERSPECTIVE,
    WARP,
    IMAGE_TONE,
    IMAGE_MOTION_BLUR,
    IMAGE_GLOW,
    IMAGE_PERSPECTIVE,
    IMAGE_WARP,
    RADIAL_BLUR,
    TEXTURE
}

/**
 * Tombol cycler pilihan (ala AstralTyper): satu tombol penuh menampilkan
 * opsi aktif; sentuh = lanjut ke opsi berikut (muter), tahan = lompat
 * langsung lewat menu. Lebar penuh dan stabil saat label berganti.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> OptionCycler(
    label: String,
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    labelOf: (T) -> String,
    iconOf: @Composable ((T) -> Unit)? = null
) {
    var showJump by remember { mutableStateOf(false) }
    val index = options.indexOf(selected).takeIf { it >= 0 } ?: 0
    Box(modifier = Modifier.fillMaxWidth()) {
        // Surface (bukan Button): clickable bawaan Button menelan tap
        // sehingga combinedClickable tidak pernah jalan.
        Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { onSelect(options[(index + 1) % options.size]) },
                    onLongClick = { showJump = true }
                )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                iconOf?.invoke(selected)
                Text(
                    text = "$label: ${labelOf(selected)}",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
            }
        }
        DropdownMenu(
            expanded = showJump,
            onDismissRequest = { showJump = false }
        ) {
            options.forEach { opt ->
                val isSel = opt == selected
                DropdownMenuItem(
                    text = { Text(labelOf(opt)) },
                    leadingIcon = {
                        if (isSel) {
                            Icon(Icons.Default.Check, contentDescription = null)
                        }
                    },
                    onClick = {
                        showJump = false
                        onSelect(opt)
                    }
                )
            }
        }
    }
}

@Composable
private fun effectTitle(effect: EffectType): String = stringResource(
    when (effect) {
        EffectType.OPACITY -> R.string.editor_effect_opacity
        EffectType.TEXT_COLOR -> R.string.editor_effect_color
        EffectType.STROKE -> R.string.editor_effect_stroke
        EffectType.DROP_SHADOW -> R.string.editor_effect_drop_shadow
        EffectType.MOTION_BLUR, EffectType.IMAGE_MOTION_BLUR -> R.string.editor_effect_motion_blur
        EffectType.GLOW, EffectType.IMAGE_GLOW -> R.string.editor_effect_glow
        EffectType.PERSPECTIVE, EffectType.IMAGE_PERSPECTIVE -> R.string.editor_effect_perspective
        EffectType.WARP, EffectType.IMAGE_WARP -> R.string.editor_effect_warp
        EffectType.IMAGE_TONE -> R.string.editor_effect_tone
        EffectType.RADIAL_BLUR -> R.string.editor_effect_radial_blur
        EffectType.TEXTURE -> R.string.editor_effect_texture
    }
)

private fun effectIcon(effect: EffectType): ImageVector = when (effect) {
    EffectType.OPACITY -> Icons.Default.Opacity
    EffectType.TEXT_COLOR -> Icons.Default.Palette
    EffectType.STROKE -> Icons.Default.FormatPaint
    EffectType.DROP_SHADOW -> Icons.Default.WbSunny
    EffectType.MOTION_BLUR, EffectType.IMAGE_MOTION_BLUR -> Icons.Default.BlurLinear
    EffectType.GLOW, EffectType.IMAGE_GLOW -> Icons.Default.BlurCircular
    EffectType.PERSPECTIVE, EffectType.IMAGE_PERSPECTIVE -> Icons.Default.Transform
    EffectType.WARP, EffectType.IMAGE_WARP -> Icons.Default.GridOn
    EffectType.IMAGE_TONE -> Icons.Default.Tune
    EffectType.RADIAL_BLUR -> Icons.Default.RotateRight
    EffectType.TEXTURE -> Icons.Default.Texture
}

private fun isEffectActive(effect: EffectType, selectedLayer: Layer): Boolean = when (effect) {
    EffectType.OPACITY -> selectedLayer.opacity < 1.0f ||
        selectedLayer.blendMode != LayerBlendMode.NORMAL ||
        selectedLayer.clippingMask
    EffectType.TEXT_COLOR -> if (selectedLayer is Layer.TextLayer) {
        selectedLayer.style.isGradientEnabled ||
            selectedLayer.style.textColor != AndroidColor.BLACK ||
            selectedLayer.style.textOpacity < 1.0f
    } else false
    EffectType.STROKE -> if (selectedLayer is Layer.TextLayer) {
        selectedLayer.style.strokeWidth > 0f &&
            selectedLayer.style.strokeColor != AndroidColor.TRANSPARENT
    } else false
    EffectType.DROP_SHADOW -> if (selectedLayer is Layer.TextLayer) {
        selectedLayer.style.shadowColor != AndroidColor.TRANSPARENT &&
            (selectedLayer.style.shadowRadius > 0f ||
                selectedLayer.style.shadowDx != 0f ||
                selectedLayer.style.shadowDy != 0f)
    } else false
    EffectType.MOTION_BLUR -> if (selectedLayer is Layer.TextLayer) {
        selectedLayer.style.motionBlurRadius > 0f
    } else false
    EffectType.GLOW -> if (selectedLayer is Layer.TextLayer) {
        selectedLayer.style.glowColor != AndroidColor.TRANSPARENT &&
            selectedLayer.style.glowRadius > 0f
    } else false
    EffectType.PERSPECTIVE -> if (selectedLayer is Layer.TextLayer) {
        Perspective.isActive(selectedLayer.perspQuad)
    } else false
    EffectType.WARP -> if (selectedLayer is Layer.TextLayer) {
        Perspective.isMeshActive(selectedLayer.meshGrid)
    } else false
    EffectType.IMAGE_TONE -> if (selectedLayer is Layer.ImageLayer) {
        selectedLayer.grayscale > 0f ||
            selectedLayer.brightness != 0f ||
            selectedLayer.contrast != 1f
    } else false
    EffectType.IMAGE_MOTION_BLUR -> if (selectedLayer is Layer.ImageLayer) {
        selectedLayer.motionBlurRadius > 0f
    } else false
    EffectType.IMAGE_GLOW -> if (selectedLayer is Layer.ImageLayer) {
        selectedLayer.glowColor != AndroidColor.TRANSPARENT &&
            selectedLayer.glowRadius > 0f
    } else false
    EffectType.IMAGE_PERSPECTIVE -> if (selectedLayer is Layer.ImageLayer) {
        Perspective.isActive(selectedLayer.perspQuad)
    } else false
    EffectType.IMAGE_WARP -> if (selectedLayer is Layer.ImageLayer) {
        Perspective.isMeshActive(selectedLayer.meshGrid)
    } else false
    EffectType.RADIAL_BLUR -> when (selectedLayer) {
        is Layer.TextLayer -> selectedLayer.style.radialBlurStrength > 0f
        is Layer.ImageLayer -> selectedLayer.radialBlurStrength > 0f
    }
    EffectType.TEXTURE -> when (selectedLayer) {
        is Layer.TextLayer -> selectedLayer.style.texturePreset != TexturePreset.NONE &&
            selectedLayer.style.textureStrength > 0f
        is Layer.ImageLayer -> selectedLayer.texturePreset != TexturePreset.NONE &&
            selectedLayer.textureStrength > 0f
    }
}

@Composable
private fun EffectSelectorItem(
    title: String,
    icon: ImageVector,
    isSelected: Boolean,
    isActive: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(
                width = Dimens.editorEffectItemWidth,
                height = Dimens.editorEffectItemHeight
            )
            .semantics {
                role = Role.Button
                selected = isSelected
            },
        shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
        color = if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        }
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            BadgedBox(
                badge = {
                    if (isActive) {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(Dimens.editorEffectActiveDot)
                        )
                    }
                }
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(Dimens.iconMedium)
                )
            }
            Spacer(modifier = Modifier.height(Spacing.xxs))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EffectHeaderRow(
    title: String,
    active: Boolean? = null,
    onToggleActive: ((Boolean) -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (active != null && onToggleActive != null) {
            val toggleDescription = stringResource(R.string.editor_effect_toggle, title)
            Switch(
                checked = active,
                onCheckedChange = onToggleActive,
                modifier = Modifier.semantics {
                    contentDescription = toggleDescription
                }
            )
        }
    }
}

@Composable
private fun EffectSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(Dimens.editorEffectSliderLabelWidth)
        )
        Slider(
            value = value,
            onValueChange = { newValue ->
                onDragStart()
                onValueChange(newValue)
            },
            onValueChangeFinished = onDragEnd,
            valueRange = valueRange,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier.width(Dimens.editorEffectSliderValueWidth),
            contentAlignment = Alignment.CenterEnd
        ) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun EffectColorRow(
    selectedColor: Int,
    onColorSelected: (Int) -> Unit,
    onCustomColorChange: (Int) -> Unit,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onEyedropperClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var colorPanelOpen by remember { mutableStateOf(false) }
    var wasPanelOpen by remember { mutableStateOf(false) }
    val isOpen = rememberUpdatedState(colorPanelOpen)
    val endPick = rememberUpdatedState(onPickEnd)
    LaunchedEffect(colorPanelOpen) {
        if (colorPanelOpen) {
            wasPanelOpen = true
            onPickStart()
        } else if (wasPanelOpen) {
            wasPanelOpen = false
            onPickEnd()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (isOpen.value) {
                endPick.value()
            }
        }
    }
    val hex = String.format(java.util.Locale.US, "#%06X", selectedColor and 0xFFFFFF)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SheetCircleIconButton(
                icon = Icons.Default.Colorize,
                description = stringResource(R.string.editor_text_eyedropper),
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = onEyedropperClick
            )
            LazyRow(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(ColorUtils.defaultPresetColors, key = { it }) { presetColor ->
                    val isSelected = !colorPanelOpen &&
                        (selectedColor and 0x00FFFFFF) == (presetColor and 0x00FFFFFF)
                    SheetColorDot(
                        color = presetColor,
                        isSelected = isSelected,
                        description = stringResource(
                            R.string.editor_text_color_preset,
                            String.format(
                                java.util.Locale.US,
                                "#%06X",
                                presetColor and 0xFFFFFF
                            )
                        ),
                        onClick = { onColorSelected(presetColor) }
                    )
                }
            }
            Surface(
                onClick = { colorPanelOpen = !colorPanelOpen },
                modifier = Modifier
                    .size(Dimens.editorSheetActionSize)
                    .semantics {
                        role = Role.Button
                        selected = colorPanelOpen
                    },
                shape = CircleShape,
                color = Color.Transparent
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(Dimens.editorSheetColorDot)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = CircleShape
                            )
                            .border(
                                width = if (colorPanelOpen) {
                                    Dimens.swatchSelectedBorder
                                } else {
                                    Dimens.swatchBorder
                                },
                                color = if (colorPanelOpen) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.editor_text_custom_color),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(Dimens.iconSmall)
                        )
                    }
                }
            }
            Text(
                text = hex,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
        if (colorPanelOpen) {
            CustomColorPanel(
                initialColor = selectedColor,
                onColorChange = onCustomColorChange,
                onClose = { colorPanelOpen = false }
            )
        }
    }
}

@Composable
private fun <T> EffectSegmentedChoice(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    SheetSegmentedGroup(modifier = modifier.fillMaxWidth()) {
        options.forEach { option ->
            SheetSegment(
                onClick = { onSelect(option) },
                modifier = Modifier.weight(1f),
                isSelected = option == selected
            ) {
                Text(
                    text = labelOf(option),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun EffectBlendDropdown(
    selected: LayerBlendMode,
    onSelect: (LayerBlendMode) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val expandDescription = stringResource(R.string.editor_effect_dropdown_expand)
    val selectedDescription = stringResource(R.string.editor_effect_selected)
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { role = Role.Button },
            shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = Dimens.editorSheetActionSize)
                    .padding(horizontal = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selected.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) {
                        Icons.Default.KeyboardArrowUp
                    } else {
                        Icons.Default.KeyboardArrowDown
                    },
                    contentDescription = expandDescription,
                    modifier = Modifier.size(Dimens.iconSmall)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = Dimens.editorFontMenuMaxHeight)
        ) {
            LayerBlendMode.values().toList().forEach { option ->
                val isSelected = option == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = selectedDescription,
                                modifier = Modifier.size(Dimens.iconSmall)
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.semantics { this.selected = isSelected },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun EffectTexturePresetRow(
    selected: TexturePreset,
    tint: Int,
    onSelect: (TexturePreset) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        items(TexturePreset.values().toList(), key = { it.name }) { preset ->
            EffectTexturePresetItem(
                preset = preset,
                tint = tint,
                isSelected = preset == selected,
                onClick = { onSelect(preset) }
            )
        }
    }
}

@Composable
private fun EffectTexturePresetItem(
    preset: TexturePreset,
    tint: Int,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val preview = remember(preset, tint) {
        if (preset == TexturePreset.NONE || preset == TexturePreset.CUSTOM) {
            null
        } else {
            com.mochits.app.imaging.ImageEffects.texturePreviewBitmap(preset, tint)
        }
    }
    Column(
        modifier = Modifier.width(Dimens.editorEffectTextureItemWidth),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xxs)
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .size(Dimens.editorEffectTextureThumbSize)
                .semantics {
                    role = Role.Button
                    selected = isSelected
                },
            shape = RoundedCornerShape(Dimens.editorSheetControlCorner),
            color = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = if (isSelected) {
                            Dimens.swatchSelectedBorder
                        } else {
                            Dimens.swatchBorder
                        },
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                        shape = RoundedCornerShape(Dimens.editorSheetControlCorner)
                    ),
                contentAlignment = Alignment.Center
            ) {
                when (preset) {
                    TexturePreset.NONE -> Text(
                        text = stringResource(R.string.editor_effect_texture_off),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                    TexturePreset.CUSTOM -> Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.editor_effect_texture_import_icon),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(Dimens.iconMedium)
                    )
                    else -> {
                        val bitmap = preview
                        if (bitmap != null) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(Spacing.xs)
                            ) {
                                drawContext.canvas.nativeCanvas.drawBitmap(
                                    bitmap,
                                    null,
                                    android.graphics.RectF(0f, 0f, size.width, size.height),
                                    null
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            text = preset.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EffectPerspectiveControls(
    hasQuad: Boolean,
    editing: Boolean,
    onToggleEdit: () -> Unit,
    onReset: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Text(
            text = stringResource(
                if (editing) {
                    R.string.editor_effect_perspective_hint_editing
                } else {
                    R.string.editor_effect_perspective_hint_idle
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val editLabel = stringResource(R.string.editor_effect_edit_points)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = editLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = editing,
                onCheckedChange = { onToggleEdit() },
                modifier = Modifier.semantics {
                    contentDescription = editLabel
                }
            )
        }
        if (hasQuad) {
            SheetTextAction(
                text = stringResource(R.string.editor_effect_reset_transform),
                onClick = onReset,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

@Composable
fun EffectToolPanel(
    selectedLayer: Layer?,
    onUpdateOpacity: (Float, Boolean) -> Unit,
    onUpdateStyle: (TextStyleConfig, Boolean) -> Unit,
    onUpdateBlendMode: (LayerBlendMode) -> Unit = {},
    onSliderDragStart: () -> Unit = {},
    onSliderDragEnd: () -> Unit = {},
    onStartEyedropper: ((Int) -> Unit) -> Unit = {},
    onUpdateImageLayer: ((Layer.ImageLayer, Boolean) -> Unit)? = null,
    perspEditId: String? = null,
    onTogglePerspEdit: ((String) -> Unit)? = null,
    onResetPerspective: ((String) -> Unit)? = null,
    onClearPerspEdit: (() -> Unit)? = null,
    meshEditId: String? = null,
    onToggleMeshEdit: ((String) -> Unit)? = null,
    onResetMesh: ((String) -> Unit)? = null,
    onClearMeshEdit: (() -> Unit)? = null,
    isCollapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {},
    onImportTexture: (android.net.Uri) -> Unit = {}
) {
    var expandedEffect by remember(selectedLayer?.id) { mutableStateOf<EffectType?>(null) }

    // Launcher impor texture (photo picker) — dipakai blok TEXTURE teks/gambar.
    val textureImportLauncher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportTexture(uri)
    }

    DisposableEffect(Unit) {
        onDispose {
            onSliderDragEnd()
            onClearPerspEdit?.invoke()
            onClearMeshEdit?.invoke()
        }
    }

    val launchTextureImport = {
        textureImportLauncher.launch(
            androidx.activity.result.PickVisualMediaRequest(
                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
            )
        )
    }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val panelMaxHeight = screenHeight * Dimens.editorEffectMaxHeightFraction

    EditorSheetPanel(
        isCollapsed = isCollapsed,
        onToggleCollapse = onToggleCollapse,
        modifier = Modifier.heightIn(max = panelMaxHeight)
    ) {
        if (selectedLayer == null) {
            Text(
                text = stringResource(R.string.editor_effect_no_layer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val availableEffects = remember(selectedLayer) {
                if (selectedLayer is Layer.TextLayer) {
                    listOf(
                        EffectType.OPACITY,
                        EffectType.TEXT_COLOR,
                        EffectType.STROKE,
                        EffectType.DROP_SHADOW,
                        EffectType.MOTION_BLUR,
                        EffectType.RADIAL_BLUR,
                        EffectType.TEXTURE,
                        EffectType.GLOW,
                        EffectType.PERSPECTIVE,
                        EffectType.WARP
                    )
                } else if (selectedLayer is Layer.ImageLayer) {
                    listOf(
                        EffectType.OPACITY,
                        EffectType.IMAGE_TONE,
                        EffectType.IMAGE_MOTION_BLUR,
                        EffectType.RADIAL_BLUR,
                        EffectType.TEXTURE,
                        EffectType.IMAGE_GLOW,
                        EffectType.IMAGE_PERSPECTIVE,
                        EffectType.IMAGE_WARP
                    )
                } else {
                    listOf(EffectType.OPACITY)
                }
            }

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                items(availableEffects, key = { it.name }) { effect ->
                    val isSelected = expandedEffect == effect
                    EffectSelectorItem(
                        title = effectTitle(effect),
                        icon = effectIcon(effect),
                        isSelected = isSelected,
                        isActive = isEffectActive(effect, selectedLayer),
                        onClick = {
                            expandedEffect = if (isSelected) null else effect
                        }
                    )
                }
            }

            val currentEffect = expandedEffect
            if (currentEffect != null) {
                key(selectedLayer.id, currentEffect) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        when (currentEffect) {
                            EffectType.OPACITY -> {
                                EffectHeaderRow(title = effectTitle(EffectType.OPACITY))
                                EffectSliderRow(
                                    label = stringResource(R.string.editor_effect_label_opacity),
                                    valueText = stringResource(
                                        R.string.editor_effect_value_percent,
                                        (selectedLayer.opacity * 100).toInt()
                                    ),
                                    value = selectedLayer.opacity,
                                    valueRange = 0f..1f,
                                    onValueChange = { onUpdateOpacity(it, false) },
                                    onDragStart = onSliderDragStart,
                                    onDragEnd = onSliderDragEnd
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.editor_effect_blend),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.width(Dimens.editorEffectSliderLabelWidth)
                                    )
                                    EffectBlendDropdown(
                                        selected = selectedLayer.blendMode,
                                        onSelect = onUpdateBlendMode,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            EffectType.TEXT_COLOR -> {
                                if (selectedLayer is Layer.TextLayer) {
                                    val currentStyle = selectedLayer.style
                                    val solidLabel = stringResource(R.string.editor_effect_color_solid)
                                    val gradientLabel = stringResource(R.string.editor_effect_color_gradient)
                                    EffectHeaderRow(title = effectTitle(EffectType.TEXT_COLOR))
                                    EffectSegmentedChoice(
                                        options = listOf(false, true),
                                        selected = currentStyle.isGradientEnabled,
                                        labelOf = { isGradient ->
                                            if (isGradient) gradientLabel else solidLabel
                                        },
                                        onSelect = { isGradient ->
                                            onUpdateStyle(
                                                currentStyle.copy(isGradientEnabled = isGradient),
                                                true
                                            )
                                        }
                                    )

                                    if (!currentStyle.isGradientEnabled) {
                                        EffectColorRow(
                                            selectedColor = currentStyle.textColor,
                                            onColorSelected = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(textColor = col),
                                                    true
                                                )
                                            },
                                            onCustomColorChange = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(textColor = col),
                                                    false
                                                )
                                            },
                                            onPickStart = onSliderDragStart,
                                            onPickEnd = onSliderDragEnd,
                                            onEyedropperClick = {
                                                onStartEyedropper { sampledCol ->
                                                    onUpdateStyle(
                                                        currentStyle.copy(textColor = sampledCol),
                                                        true
                                                    )
                                                }
                                            }
                                        )
                                    } else {
                                        val stops = currentStyle.getEffectiveGradientStops()
                                        val lastPos = stops.lastOrNull()?.position ?: 1.0f
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_gradient_stops,
                                                    stops.size
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            SheetTextAction(
                                                text = stringResource(R.string.editor_effect_add_stop),
                                                enabled = lastPos < 1f,
                                                onClick = {
                                                    if (lastPos < 1f) {
                                                        val newPos = (lastPos + 0.1f)
                                                            .coerceAtMost(1.0f)
                                                        val newColor = stops.lastOrNull()?.color
                                                            ?: AndroidColor.WHITE
                                                        val updatedStops = stops + ColorStop(
                                                            color = newColor,
                                                            position = newPos
                                                        )
                                                        onUpdateStyle(
                                                            currentStyle.copy(
                                                                gradientStops = updatedStops
                                                            ),
                                                            true
                                                        )
                                                    }
                                                }
                                            )
                                        }
                                        stops.forEachIndexed { index, stop ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.editor_effect_stop_title,
                                                        index + 1
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                SheetTextAction(
                                                    text = stringResource(R.string.editor_effect_remove),
                                                    enabled = stops.size > 2,
                                                    onClick = {
                                                        if (stops.size > 2) {
                                                            val updatedStops = stops
                                                                .toMutableList()
                                                                .apply { removeAt(index) }
                                                            onUpdateStyle(
                                                                currentStyle.copy(
                                                                    gradientStops = updatedStops
                                                                ),
                                                                true
                                                            )
                                                        }
                                                    }
                                                )
                                            }
                                            EffectColorRow(
                                                selectedColor = stop.color,
                                                onColorSelected = { newColor ->
                                                    val updatedStops = stops.toMutableList()
                                                        .apply {
                                                            this[index] = stop.copy(color = newColor)
                                                        }
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            gradientStops = updatedStops
                                                        ),
                                                        true
                                                    )
                                                },
                                                onCustomColorChange = { newColor ->
                                                    val updatedStops = stops.toMutableList()
                                                        .apply {
                                                            this[index] = stop.copy(color = newColor)
                                                        }
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            gradientStops = updatedStops
                                                        ),
                                                        false
                                                    )
                                                },
                                                onPickStart = onSliderDragStart,
                                                onPickEnd = onSliderDragEnd,
                                                onEyedropperClick = {
                                                    onStartEyedropper { sampledCol ->
                                                        val updatedStops = stops.toMutableList()
                                                            .apply {
                                                                this[index] = stop.copy(
                                                                    color = sampledCol
                                                                )
                                                            }
                                                        onUpdateStyle(
                                                            currentStyle.copy(
                                                                gradientStops = updatedStops
                                                            ),
                                                            true
                                                        )
                                                    }
                                                }
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_position
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (stop.position * 100).toInt()
                                                ),
                                                value = stop.position,
                                                valueRange = 0f..1f,
                                                onValueChange = { newPos ->
                                                    val updatedStops = stops.toMutableList()
                                                        .apply {
                                                            this[index] = stop.copy(
                                                                position = newPos
                                                            )
                                                        }
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            gradientStops = updatedStops
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            val currentAlphaFloat =
                                                AndroidColor.alpha(stop.color) / 255f
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_transparency
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (currentAlphaFloat * 100).toInt()
                                                ),
                                                value = currentAlphaFloat,
                                                valueRange = 0f..1f,
                                                onValueChange = { newAlpha ->
                                                    val alphaInt = (newAlpha * 255)
                                                        .toInt()
                                                        .coerceIn(0, 255)
                                                    val r = AndroidColor.red(stop.color)
                                                    val g = AndroidColor.green(stop.color)
                                                    val b = AndroidColor.blue(stop.color)
                                                    val combinedColor = AndroidColor.argb(
                                                        alphaInt,
                                                        r,
                                                        g,
                                                        b
                                                    )
                                                    val updatedStops = stops.toMutableList()
                                                        .apply {
                                                            this[index] = stop.copy(
                                                                color = combinedColor
                                                            )
                                                        }
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            gradientStops = updatedStops
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                        }
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_gradient_angle
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_degree,
                                                currentStyle.gradientAngle.toInt()
                                            ),
                                            value = currentStyle.gradientAngle,
                                            valueRange = 0f..360f,
                                            onValueChange = { newAngle ->
                                                onUpdateStyle(
                                                    currentStyle.copy(gradientAngle = newAngle),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                    }
                                    EffectSliderRow(
                                        label = stringResource(R.string.editor_effect_label_opacity),
                                        valueText = stringResource(
                                            R.string.editor_effect_value_percent,
                                            (currentStyle.textOpacity * 100).toInt()
                                        ),
                                        value = currentStyle.textOpacity,
                                        valueRange = 0f..1f,
                                        onValueChange = { newOpacity ->
                                            onUpdateStyle(
                                                currentStyle.copy(textOpacity = newOpacity),
                                                false
                                            )
                                        },
                                        onDragStart = onSliderDragStart,
                                        onDragEnd = onSliderDragEnd
                                    )
                                }
                            }
                            EffectType.STROKE -> {
                                if (selectedLayer is Layer.TextLayer) {
                                    val currentStyle = selectedLayer.style
                                    val strokeActive = currentStyle.strokeWidth > 0f &&
                                        currentStyle.strokeColor != AndroidColor.TRANSPARENT
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.STROKE),
                                        active = strokeActive,
                                        onToggleActive = { on ->
                                            if (on) {
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        strokeColor = AndroidColor.WHITE,
                                                        strokeWidth = 6f
                                                    ),
                                                    true
                                                )
                                            } else {
                                                onUpdateStyle(
                                                    currentStyle.copy(strokeWidth = 0f),
                                                    true
                                                )
                                            }
                                        }
                                    )
                                    if (strokeActive) {
                                        EffectColorRow(
                                            selectedColor = currentStyle.strokeColor,
                                            onColorSelected = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(strokeColor = col),
                                                    true
                                                )
                                            },
                                            onCustomColorChange = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(strokeColor = col),
                                                    false
                                                )
                                            },
                                            onPickStart = onSliderDragStart,
                                            onPickEnd = onSliderDragEnd,
                                            onEyedropperClick = {
                                                onStartEyedropper { sampledCol ->
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            strokeColor = sampledCol
                                                        ),
                                                        true
                                                    )
                                                }
                                            }
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_stroke_width
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                currentStyle.strokeWidth.toInt()
                                            ),
                                            value = currentStyle.strokeWidth,
                                            valueRange = 0f..20f,
                                            onValueChange = { newWidth ->
                                                val strokeCol = if (
                                                    newWidth > 0f &&
                                                    currentStyle.strokeColor ==
                                                    AndroidColor.TRANSPARENT
                                                ) {
                                                    AndroidColor.BLACK
                                                } else {
                                                    currentStyle.strokeColor
                                                }
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        strokeWidth = newWidth,
                                                        strokeColor = strokeCol
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_opacity
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_percent,
                                                (currentStyle.strokeOpacity * 100).toInt()
                                            ),
                                            value = currentStyle.strokeOpacity,
                                            valueRange = 0f..1f,
                                            onValueChange = { newOpacity ->
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        strokeOpacity = newOpacity
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        val gradientLabel = stringResource(
                                            R.string.editor_effect_stroke_gradient
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = gradientLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Switch(
                                                checked = currentStyle.strokeUseGradient,
                                                onCheckedChange = { onUpdateStyle(
                                                    currentStyle.copy(
                                                        strokeUseGradient = it
                                                    ),
                                                    true
                                                ) },
                                                modifier = Modifier.semantics {
                                                    contentDescription = gradientLabel
                                                }
                                            )
                                        }
                                        if (currentStyle.strokeUseGradient) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_stroke_gradient_hint
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        val extras = currentStyle.extraStrokes.orEmpty()
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_extra_strokes,
                                                    extras.size
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            SheetTextAction(
                                                text = stringResource(
                                                    R.string.editor_effect_add_extra_stroke
                                                ),
                                                enabled = extras.size < 4,
                                                onClick = {
                                                    val next = StrokeSpec(
                                                        color = AndroidColor.WHITE,
                                                        width = 8f
                                                    )
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            extraStrokes = currentStyle
                                                                .extraStrokes
                                                                .orEmpty() + next
                                                        ),
                                                        true
                                                    )
                                                }
                                            )
                                        }
                                        extras.forEachIndexed { index, spec ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.editor_effect_extra_stroke_layer,
                                                        index + 1
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                SheetTextAction(
                                                    text = stringResource(
                                                        R.string.editor_effect_remove
                                                    ),
                                                    onClick = {
                                                        val list = currentStyle
                                                            .extraStrokes
                                                            .orEmpty()
                                                            .toMutableList()
                                                        if (index in list.indices) {
                                                            list.removeAt(index)
                                                        }
                                                        onUpdateStyle(
                                                            currentStyle.copy(
                                                                extraStrokes = list
                                                            ),
                                                            true
                                                        )
                                                    }
                                                )
                                            }
                                            EffectColorRow(
                                                selectedColor = spec.color,
                                                onColorSelected = { newColor ->
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            extraStrokes = currentStyle
                                                                .extraStrokes
                                                                .orEmpty()
                                                                .mapIndexed { i, s ->
                                                                    if (i == index) {
                                                                        s.copy(color = newColor)
                                                                    } else {
                                                                        s
                                                                    }
                                                                }
                                                        ),
                                                        true
                                                    )
                                                },
                                                onCustomColorChange = { newColor ->
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            extraStrokes = currentStyle
                                                                .extraStrokes
                                                                .orEmpty()
                                                                .mapIndexed { i, s ->
                                                                    if (i == index) {
                                                                        s.copy(color = newColor)
                                                                    } else {
                                                                        s
                                                                    }
                                                                }
                                                        ),
                                                        false
                                                    )
                                                },
                                                onPickStart = onSliderDragStart,
                                                onPickEnd = onSliderDragEnd,
                                                onEyedropperClick = {
                                                    onStartEyedropper { sampledCol ->
                                                        onUpdateStyle(
                                                            currentStyle.copy(
                                                                extraStrokes = currentStyle
                                                                    .extraStrokes
                                                                    .orEmpty()
                                                                    .mapIndexed { i, s ->
                                                                        if (i == index) {
                                                                            s.copy(
                                                                                color = sampledCol
                                                                            )
                                                                        } else {
                                                                            s
                                                                        }
                                                                    }
                                                            ),
                                                            true
                                                        )
                                                    }
                                                }
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_stroke_width
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_px,
                                                    spec.width.toInt()
                                                ),
                                                value = spec.width,
                                                valueRange = 0f..30f,
                                                onValueChange = { newWidth ->
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            extraStrokes = currentStyle
                                                                .extraStrokes
                                                                .orEmpty()
                                                                .mapIndexed { i, s ->
                                                                    if (i == index) {
                                                                        s.copy(width = newWidth)
                                                                    } else {
                                                                        s
                                                                    }
                                                                }
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                        }
                                    }
                                }
                            }
                            EffectType.DROP_SHADOW -> {
                                if (selectedLayer is Layer.TextLayer) {
                                    val currentStyle = selectedLayer.style
                                    val shadowActive =
                                        currentStyle.shadowColor != AndroidColor.TRANSPARENT &&
                                            (currentStyle.shadowRadius > 0f ||
                                                currentStyle.shadowDx != 0f ||
                                                currentStyle.shadowDy != 0f)
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.DROP_SHADOW),
                                        active = shadowActive,
                                        onToggleActive = { on ->
                                            if (on) {
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        shadowColor = AndroidColor.BLACK,
                                                        shadowRadius = 8f,
                                                        shadowDx = 2f,
                                                        shadowDy = 2f
                                                    ),
                                                    true
                                                )
                                            } else {
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        shadowRadius = 0f,
                                                        shadowDx = 0f,
                                                        shadowDy = 0f
                                                    ),
                                                    true
                                                )
                                            }
                                        }
                                    )
                                    if (shadowActive) {
                                        EffectColorRow(
                                            selectedColor = currentStyle.shadowColor,
                                            onColorSelected = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(shadowColor = col),
                                                    true
                                                )
                                            },
                                            onCustomColorChange = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(shadowColor = col),
                                                    false
                                                )
                                            },
                                            onPickStart = onSliderDragStart,
                                            onPickEnd = onSliderDragEnd,
                                            onEyedropperClick = {
                                                onStartEyedropper { sampledCol ->
                                                    onUpdateStyle(
                                                        currentStyle.copy(
                                                            shadowColor = sampledCol
                                                        ),
                                                        true
                                                    )
                                                }
                                            }
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_radius
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                currentStyle.shadowRadius.toInt()
                                            ),
                                            value = currentStyle.shadowRadius,
                                            valueRange = 0f..30f,
                                            onValueChange = { newRadius ->
                                                val shadowCol = if (
                                                    newRadius > 0f &&
                                                    currentStyle.shadowColor ==
                                                    AndroidColor.TRANSPARENT
                                                ) {
                                                    AndroidColor.BLACK
                                                } else {
                                                    currentStyle.shadowColor
                                                }
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        shadowRadius = newRadius,
                                                        shadowColor = shadowCol
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_x
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                currentStyle.shadowDx.toInt()
                                            ),
                                            value = currentStyle.shadowDx,
                                            valueRange = -30f..30f,
                                            onValueChange = { newDx ->
                                                onUpdateStyle(
                                                    currentStyle.copy(shadowDx = newDx),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_y
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                currentStyle.shadowDy.toInt()
                                            ),
                                            value = currentStyle.shadowDy,
                                            valueRange = -30f..30f,
                                            onValueChange = { newDy ->
                                                onUpdateStyle(
                                                    currentStyle.copy(shadowDy = newDy),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                    }
                                }
                            }
                            EffectType.MOTION_BLUR -> {
                                if (selectedLayer is Layer.TextLayer) {
                                    val currentStyle = selectedLayer.style
                                    val motionActive = currentStyle.motionBlurRadius > 0f
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.MOTION_BLUR),
                                        active = motionActive,
                                        onToggleActive = { on ->
                                            onUpdateStyle(
                                                currentStyle.copy(
                                                    motionBlurRadius = if (on) 20f else 0f
                                                ),
                                                true
                                            )
                                        }
                                    )
                                    if (motionActive) {
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_strength
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                currentStyle.motionBlurRadius.toInt()
                                            ),
                                            value = currentStyle.motionBlurRadius,
                                            valueRange = 0f..100f,
                                            onValueChange = { newStrength ->
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        motionBlurRadius = newStrength
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_angle
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_degree,
                                                currentStyle.motionBlurAngle.toInt()
                                            ),
                                            value = currentStyle.motionBlurAngle,
                                            valueRange = 0f..360f,
                                            onValueChange = { newAngle ->
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        motionBlurAngle = newAngle
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                    }
                                }
                            }
                            EffectType.GLOW -> {
                                if (selectedLayer is Layer.TextLayer) {
                                    val currentStyle = selectedLayer.style
                                    val glowActive =
                                        currentStyle.glowColor != AndroidColor.TRANSPARENT &&
                                            currentStyle.glowRadius > 0f
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.GLOW),
                                        active = glowActive,
                                        onToggleActive = { on ->
                                            if (on) {
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        glowColor = AndroidColor.WHITE,
                                                        glowRadius = 12f
                                                    ),
                                                    true
                                                )
                                            } else {
                                                onUpdateStyle(
                                                    currentStyle.copy(glowRadius = 0f),
                                                    true
                                                )
                                            }
                                        }
                                    )
                                    if (glowActive) {
                                        EffectColorRow(
                                            selectedColor = currentStyle.glowColor,
                                            onColorSelected = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(glowColor = col),
                                                    true
                                                )
                                            },
                                            onCustomColorChange = { col ->
                                                onUpdateStyle(
                                                    currentStyle.copy(glowColor = col),
                                                    false
                                                )
                                            },
                                            onPickStart = onSliderDragStart,
                                            onPickEnd = onSliderDragEnd,
                                            onEyedropperClick = {
                                                onStartEyedropper { sampledCol ->
                                                    onUpdateStyle(
                                                        currentStyle.copy(glowColor = sampledCol),
                                                        true
                                                    )
                                                }
                                            }
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_radius
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                currentStyle.glowRadius.toInt()
                                            ),
                                            value = currentStyle.glowRadius,
                                            valueRange = 0f..30f,
                                            onValueChange = { newRadius ->
                                                val glowCol = if (
                                                    newRadius > 0f &&
                                                    currentStyle.glowColor ==
                                                    AndroidColor.TRANSPARENT
                                                ) {
                                                    AndroidColor.WHITE
                                                } else {
                                                    currentStyle.glowColor
                                                }
                                                onUpdateStyle(
                                                    currentStyle.copy(
                                                        glowRadius = newRadius,
                                                        glowColor = glowCol
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                    }
                                }
                            }
                            EffectType.IMAGE_TONE -> {
                                if (selectedLayer is Layer.ImageLayer &&
                                    onUpdateImageLayer != null
                                ) {
                                    EffectHeaderRow(title = effectTitle(EffectType.IMAGE_TONE))
                                    EffectSliderRow(
                                        label = stringResource(
                                            R.string.editor_effect_label_grayscale
                                        ),
                                        valueText = stringResource(
                                            R.string.editor_effect_value_percent,
                                            (selectedLayer.grayscale * 100).toInt()
                                        ),
                                        value = selectedLayer.grayscale,
                                        valueRange = 0f..1f,
                                        onValueChange = { newGray ->
                                            onUpdateImageLayer(
                                                selectedLayer.copy(grayscale = newGray),
                                                false
                                            )
                                        },
                                        onDragStart = onSliderDragStart,
                                        onDragEnd = onSliderDragEnd
                                    )
                                    EffectSliderRow(
                                        label = stringResource(
                                            R.string.editor_effect_label_brightness
                                        ),
                                        valueText = (selectedLayer.brightness * 100)
                                            .toInt()
                                            .toString(),
                                        value = selectedLayer.brightness,
                                        valueRange = -1f..1f,
                                        onValueChange = { newBrightness ->
                                            onUpdateImageLayer(
                                                selectedLayer.copy(brightness = newBrightness),
                                                false
                                            )
                                        },
                                        onDragStart = onSliderDragStart,
                                        onDragEnd = onSliderDragEnd
                                    )
                                    EffectSliderRow(
                                        label = stringResource(
                                            R.string.editor_effect_label_contrast
                                        ),
                                        valueText = stringResource(
                                            R.string.editor_effect_value_percent,
                                            (selectedLayer.contrast * 100).toInt()
                                        ),
                                        value = selectedLayer.contrast,
                                        valueRange = 0f..2f,
                                        onValueChange = { newContrast ->
                                            onUpdateImageLayer(
                                                selectedLayer.copy(contrast = newContrast),
                                                false
                                            )
                                        },
                                        onDragStart = onSliderDragStart,
                                        onDragEnd = onSliderDragEnd
                                    )
                                    SheetTextAction(
                                        text = stringResource(
                                            R.string.editor_effect_reset_tone
                                        ),
                                        onClick = {
                                            onSliderDragStart()
                                            onUpdateImageLayer(
                                                selectedLayer.copy(
                                                    grayscale = 0f,
                                                    brightness = 0f,
                                                    contrast = 1f
                                                ),
                                                false
                                            )
                                            onSliderDragEnd()
                                        },
                                        modifier = Modifier.align(Alignment.End)
                                    )
                                }
                            }
                            EffectType.IMAGE_MOTION_BLUR -> {
                                if (selectedLayer is Layer.ImageLayer &&
                                    onUpdateImageLayer != null
                                ) {
                                    val motionActive = selectedLayer.motionBlurRadius > 0f
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.IMAGE_MOTION_BLUR),
                                        active = motionActive,
                                        onToggleActive = { on ->
                                            onUpdateImageLayer(
                                                selectedLayer.copy(
                                                    motionBlurRadius = if (on) 20f else 0f
                                                ),
                                                true
                                            )
                                            onSliderDragEnd()
                                        }
                                    )
                                    if (motionActive) {
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_strength
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                selectedLayer.motionBlurRadius.toInt()
                                            ),
                                            value = selectedLayer.motionBlurRadius,
                                            valueRange = 0f..80f,
                                            onValueChange = { newStrength ->
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(
                                                        motionBlurRadius = newStrength
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_angle
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_degree,
                                                selectedLayer.motionBlurAngle.toInt()
                                            ),
                                            value = selectedLayer.motionBlurAngle,
                                            valueRange = 0f..360f,
                                            onValueChange = { newAngle ->
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(
                                                        motionBlurAngle = newAngle
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.editor_effect_preview_after_release
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            EffectType.RADIAL_BLUR -> {
                                when (selectedLayer) {
                                    is Layer.TextLayer -> {
                                        val st = selectedLayer.style
                                        val radialActive = st.radialBlurStrength > 0f
                                        EffectHeaderRow(
                                            title = effectTitle(EffectType.RADIAL_BLUR),
                                            active = radialActive,
                                            onToggleActive = { on ->
                                                onUpdateStyle(
                                                    st.copy(
                                                        radialBlurStrength = if (on) 0.5f else 0f
                                                    ),
                                                    true
                                                )
                                            }
                                        )
                                        if (radialActive) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_radial_text_hint
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement =
                                                    Arrangement.spacedBy(Spacing.sm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.editor_effect_label_mode
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.width(
                                                        Dimens.editorEffectSliderLabelWidth
                                                    )
                                                )
                                                EffectSegmentedChoice(
                                                    options = RadialBlurMode.values().toList(),
                                                    selected = st.radialBlurMode,
                                                    labelOf = { it.label },
                                                    onSelect = { mode ->
                                                        onUpdateStyle(
                                                            st.copy(radialBlurMode = mode),
                                                            true
                                                        )
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_strength
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (st.radialBlurStrength * 100).toInt()
                                                ),
                                                value = st.radialBlurStrength,
                                                valueRange = 0f..1f,
                                                onValueChange = { newStrength ->
                                                    onUpdateStyle(
                                                        st.copy(
                                                            radialBlurStrength = newStrength
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                        }
                                    }
                                    is Layer.ImageLayer -> if (onUpdateImageLayer != null) {
                                        val radialActive =
                                            selectedLayer.radialBlurStrength > 0f
                                        EffectHeaderRow(
                                            title = effectTitle(EffectType.RADIAL_BLUR),
                                            active = radialActive,
                                            onToggleActive = { on ->
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(
                                                        radialBlurStrength = if (on) {
                                                            0.5f
                                                        } else {
                                                            0f
                                                        }
                                                    ),
                                                    true
                                                )
                                                onSliderDragEnd()
                                            }
                                        )
                                        if (radialActive) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_radial_image_hint
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement =
                                                    Arrangement.spacedBy(Spacing.sm),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.editor_effect_label_mode
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.width(
                                                        Dimens.editorEffectSliderLabelWidth
                                                    )
                                                )
                                                EffectSegmentedChoice(
                                                    options = RadialBlurMode.values().toList(),
                                                    selected = selectedLayer.radialBlurMode,
                                                    labelOf = { it.label },
                                                    onSelect = { mode ->
                                                        onSliderDragStart()
                                                        onUpdateImageLayer(
                                                            selectedLayer.copy(
                                                                radialBlurMode = mode
                                                            ),
                                                            true
                                                        )
                                                        onSliderDragEnd()
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_strength
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (selectedLayer.radialBlurStrength * 100)
                                                        .toInt()
                                                ),
                                                value = selectedLayer.radialBlurStrength,
                                                valueRange = 0f..1f,
                                                onValueChange = { newStrength ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            radialBlurStrength = newStrength
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_center_x
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (selectedLayer.radialBlurCenterX * 100)
                                                        .toInt()
                                                ),
                                                value = selectedLayer.radialBlurCenterX,
                                                valueRange = 0f..1f,
                                                onValueChange = { newCenterX ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            radialBlurCenterX = newCenterX
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_center_y
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (selectedLayer.radialBlurCenterY * 100)
                                                        .toInt()
                                                ),
                                                value = selectedLayer.radialBlurCenterY,
                                                valueRange = 0f..1f,
                                                onValueChange = { newCenterY ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            radialBlurCenterY = newCenterY
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                        }
                                    }
                                }
                            }
                            EffectType.TEXTURE -> {
                                when (selectedLayer) {
                                    is Layer.TextLayer -> {
                                        val st = selectedLayer.style
                                        val textureActive =
                                            st.texturePreset != TexturePreset.NONE &&
                                                st.textureStrength > 0f
                                        EffectHeaderRow(
                                            title = effectTitle(EffectType.TEXTURE),
                                            active = textureActive,
                                            onToggleActive = { on ->
                                                if (on) {
                                                    val preset = if (
                                                        st.texturePreset == TexturePreset.NONE
                                                    ) {
                                                        TexturePreset.PAPER
                                                    } else {
                                                        st.texturePreset
                                                    }
                                                    onUpdateStyle(
                                                        st.copy(
                                                            texturePreset = preset,
                                                            textureStrength = 0.6f
                                                        ),
                                                        true
                                                    )
                                                } else {
                                                    onUpdateStyle(
                                                        st.copy(textureStrength = 0f),
                                                        true
                                                    )
                                                }
                                            }
                                        )
                                        if (textureActive) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_texture_template
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            EffectTexturePresetRow(
                                                selected = st.texturePreset,
                                                tint = st.textureColor,
                                                onSelect = { preset ->
                                                    onUpdateStyle(
                                                        st.copy(
                                                            texturePreset = preset,
                                                            textureStrength = if (
                                                                st.textureStrength > 0f
                                                            ) {
                                                                st.textureStrength
                                                            } else {
                                                                0.6f
                                                            }
                                                        ),
                                                        true
                                                    )
                                                }
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_strength
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (st.textureStrength * 100).toInt()
                                                ),
                                                value = st.textureStrength,
                                                valueRange = 0f..1f,
                                                onValueChange = { newStrength ->
                                                    onUpdateStyle(
                                                        st.copy(textureStrength = newStrength),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_scale
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_scale,
                                                    String.format(
                                                        java.util.Locale.US,
                                                        "%.1f",
                                                        st.textureScale
                                                    )
                                                ),
                                                value = st.textureScale,
                                                valueRange = 0.5f..4f,
                                                onValueChange = { newScale ->
                                                    onUpdateStyle(
                                                        st.copy(textureScale = newScale),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_rotation
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_degree,
                                                    st.textureAngle.toInt()
                                                ),
                                                value = st.textureAngle.coerceIn(-180f, 180f),
                                                valueRange = -180f..180f,
                                                onValueChange = { newAngle ->
                                                    onUpdateStyle(
                                                        st.copy(textureAngle = newAngle),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_texture_color
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            EffectColorRow(
                                                selectedColor = st.textureColor,
                                                onColorSelected = { col ->
                                                    onUpdateStyle(
                                                        st.copy(textureColor = col),
                                                        true
                                                    )
                                                },
                                                onCustomColorChange = { col ->
                                                    onUpdateStyle(
                                                        st.copy(textureColor = col),
                                                        false
                                                    )
                                                },
                                                onPickStart = onSliderDragStart,
                                                onPickEnd = onSliderDragEnd,
                                                onEyedropperClick = {
                                                    onStartEyedropper { sampledCol ->
                                                        onUpdateStyle(
                                                            st.copy(textureColor = sampledCol),
                                                            true
                                                        )
                                                    }
                                                }
                                            )
                                            SheetTextAction(
                                                text = stringResource(
                                                    if (st.texturePreset == TexturePreset.CUSTOM) {
                                                        R.string.editor_effect_texture_replace
                                                    } else {
                                                        R.string.editor_effect_texture_import
                                                    }
                                                ),
                                                onClick = launchTextureImport,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            if (st.texturePreset == TexturePreset.CUSTOM &&
                                                st.textureAsset == null
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.editor_effect_texture_custom_hint
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color =
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    is Layer.ImageLayer -> if (onUpdateImageLayer != null) {
                                        val textureActive =
                                            selectedLayer.texturePreset != TexturePreset.NONE &&
                                                selectedLayer.textureStrength > 0f
                                        EffectHeaderRow(
                                            title = effectTitle(EffectType.TEXTURE),
                                            active = textureActive,
                                            onToggleActive = { on ->
                                                if (on) {
                                                    val preset = if (
                                                        selectedLayer.texturePreset ==
                                                        TexturePreset.NONE
                                                    ) {
                                                        TexturePreset.PAPER
                                                    } else {
                                                        selectedLayer.texturePreset
                                                    }
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            texturePreset = preset,
                                                            textureStrength = 0.6f
                                                        ),
                                                        true
                                                    )
                                                } else {
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            textureStrength = 0f
                                                        ),
                                                        true
                                                    )
                                                }
                                                onSliderDragEnd()
                                            }
                                        )
                                        if (textureActive) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_texture_template
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            EffectTexturePresetRow(
                                                selected = selectedLayer.texturePreset,
                                                tint = selectedLayer.textureColor,
                                                onSelect = { preset ->
                                                    onSliderDragStart()
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            texturePreset = preset,
                                                            textureStrength = if (
                                                                selectedLayer.textureStrength > 0f
                                                            ) {
                                                                selectedLayer.textureStrength
                                                            } else {
                                                                0.6f
                                                            }
                                                        ),
                                                        false
                                                    )
                                                    onSliderDragEnd()
                                                }
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_strength
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_percent,
                                                    (selectedLayer.textureStrength * 100)
                                                        .toInt()
                                                ),
                                                value = selectedLayer.textureStrength,
                                                valueRange = 0f..1f,
                                                onValueChange = { newStrength ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            textureStrength = newStrength
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_scale
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_scale,
                                                    String.format(
                                                        java.util.Locale.US,
                                                        "%.1f",
                                                        selectedLayer.textureScale
                                                    )
                                                ),
                                                value = selectedLayer.textureScale,
                                                valueRange = 0.5f..4f,
                                                onValueChange = { newScale ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            textureScale = newScale
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            EffectSliderRow(
                                                label = stringResource(
                                                    R.string.editor_effect_label_rotation
                                                ),
                                                valueText = stringResource(
                                                    R.string.editor_effect_value_degree,
                                                    selectedLayer.textureAngle.toInt()
                                                ),
                                                value = selectedLayer.textureAngle
                                                    .coerceIn(-180f, 180f),
                                                valueRange = -180f..180f,
                                                onValueChange = { newAngle ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            textureAngle = newAngle
                                                        ),
                                                        false
                                                    )
                                                },
                                                onDragStart = onSliderDragStart,
                                                onDragEnd = onSliderDragEnd
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_texture_color
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            EffectColorRow(
                                                selectedColor = selectedLayer.textureColor,
                                                onColorSelected = { col ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(textureColor = col),
                                                        false
                                                    )
                                                },
                                                onCustomColorChange = { col ->
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(textureColor = col),
                                                        false
                                                    )
                                                },
                                                onPickStart = onSliderDragStart,
                                                onPickEnd = onSliderDragEnd,
                                                onEyedropperClick = {
                                                    onStartEyedropper { sampledCol ->
                                                        onUpdateImageLayer(
                                                            selectedLayer.copy(
                                                                textureColor = sampledCol
                                                            ),
                                                            false
                                                        )
                                                    }
                                                }
                                            )
                                            SheetTextAction(
                                                text = stringResource(
                                                    if (
                                                        selectedLayer.texturePreset ==
                                                        TexturePreset.CUSTOM
                                                    ) {
                                                        R.string.editor_effect_texture_replace
                                                    } else {
                                                        R.string.editor_effect_texture_import
                                                    }
                                                ),
                                                onClick = launchTextureImport,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_effect_texture_preview_after_release
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            EffectType.PERSPECTIVE -> {
                                if (selectedLayer is Layer.TextLayer) {
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.PERSPECTIVE)
                                    )
                                    EffectPerspectiveControls(
                                        hasQuad = Perspective.isActive(
                                            selectedLayer.perspQuad
                                        ),
                                        editing = perspEditId == selectedLayer.id,
                                        onToggleEdit = {
                                            onTogglePerspEdit?.invoke(selectedLayer.id)
                                        },
                                        onReset = {
                                            onResetPerspective?.invoke(selectedLayer.id)
                                        }
                                    )
                                }
                            }
                            EffectType.IMAGE_PERSPECTIVE -> {
                                if (selectedLayer is Layer.ImageLayer) {
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.IMAGE_PERSPECTIVE)
                                    )
                                    EffectPerspectiveControls(
                                        hasQuad = Perspective.isActive(
                                            selectedLayer.perspQuad
                                        ),
                                        editing = perspEditId == selectedLayer.id,
                                        onToggleEdit = {
                                            onTogglePerspEdit?.invoke(selectedLayer.id)
                                        },
                                        onReset = {
                                            onResetPerspective?.invoke(selectedLayer.id)
                                        }
                                    )
                                }
                            }
                            EffectType.WARP -> {
                                if (selectedLayer is Layer.TextLayer) {
                                    EffectHeaderRow(title = effectTitle(EffectType.WARP))
                                    EffectPerspectiveControls(
                                        hasQuad = Perspective.isMeshActive(
                                            selectedLayer.meshGrid
                                        ),
                                        editing = meshEditId == selectedLayer.id,
                                        onToggleEdit = {
                                            onToggleMeshEdit?.invoke(selectedLayer.id)
                                        },
                                        onReset = {
                                            onResetMesh?.invoke(selectedLayer.id)
                                        }
                                    )
                                }
                            }
                            EffectType.IMAGE_WARP -> {
                                if (selectedLayer is Layer.ImageLayer) {
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.IMAGE_WARP)
                                    )
                                    EffectPerspectiveControls(
                                        hasQuad = Perspective.isMeshActive(
                                            selectedLayer.meshGrid
                                        ),
                                        editing = meshEditId == selectedLayer.id,
                                        onToggleEdit = {
                                            onToggleMeshEdit?.invoke(selectedLayer.id)
                                        },
                                        onReset = {
                                            onResetMesh?.invoke(selectedLayer.id)
                                        }
                                    )
                                }
                            }
                            EffectType.IMAGE_GLOW -> {
                                if (selectedLayer is Layer.ImageLayer &&
                                    onUpdateImageLayer != null
                                ) {
                                    val glowActive =
                                        selectedLayer.glowColor != AndroidColor.TRANSPARENT &&
                                            selectedLayer.glowRadius > 0f
                                    EffectHeaderRow(
                                        title = effectTitle(EffectType.IMAGE_GLOW),
                                        active = glowActive,
                                        onToggleActive = { on ->
                                            if (on) {
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(
                                                        glowColor = AndroidColor.WHITE,
                                                        glowRadius = 12f
                                                    ),
                                                    true
                                                )
                                            } else {
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(glowRadius = 0f),
                                                    true
                                                )
                                            }
                                            onSliderDragEnd()
                                        }
                                    )
                                    if (glowActive) {
                                        EffectColorRow(
                                            selectedColor = selectedLayer.glowColor,
                                            onColorSelected = { col ->
                                                onSliderDragStart()
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(glowColor = col),
                                                    false
                                                )
                                                onSliderDragEnd()
                                            },
                                            onCustomColorChange = { col ->
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(glowColor = col),
                                                    false
                                                )
                                            },
                                            onPickStart = onSliderDragStart,
                                            onPickEnd = onSliderDragEnd,
                                            onEyedropperClick = {
                                                onStartEyedropper { sampledCol ->
                                                    onSliderDragStart()
                                                    onUpdateImageLayer(
                                                        selectedLayer.copy(
                                                            glowColor = sampledCol
                                                        ),
                                                        false
                                                    )
                                                    onSliderDragEnd()
                                                }
                                            }
                                        )
                                        EffectSliderRow(
                                            label = stringResource(
                                                R.string.editor_effect_label_radius
                                            ),
                                            valueText = stringResource(
                                                R.string.editor_effect_value_px,
                                                selectedLayer.glowRadius.toInt()
                                            ),
                                            value = selectedLayer.glowRadius,
                                            valueRange = 0f..30f,
                                            onValueChange = { newRadius ->
                                                val glowCol = if (
                                                    newRadius > 0f &&
                                                    selectedLayer.glowColor ==
                                                    AndroidColor.TRANSPARENT
                                                ) {
                                                    AndroidColor.WHITE
                                                } else {
                                                    selectedLayer.glowColor
                                                }
                                                onUpdateImageLayer(
                                                    selectedLayer.copy(
                                                        glowRadius = newRadius,
                                                        glowColor = glowCol
                                                    ),
                                                    false
                                                )
                                            },
                                            onDragStart = onSliderDragStart,
                                            onDragEnd = onSliderDragEnd
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.editor_effect_preview_after_release
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Panel riwayat undo/redo bernama (F3): ketuk entri untuk lompat ke state itu.
 */
/**
 * Panel antrean script TL (muat .txt/.docx, masukkan baris per baris).
 */
@Composable
private fun ScriptPanel(
    scriptQueue: EditorViewModel.ScriptQueue?,
    hasSelection: Boolean,
    onLoadScriptFile: () -> Unit,
    onApplyScriptLine: () -> Unit,
    onSkipScriptLine: () -> Unit,
    onScriptPage: (Int) -> Unit,
    onScriptLine: (Int) -> Unit = {},
    isCollapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {}
) {
    EditorBottomPanelFrame(
        title = stringResource(R.string.editor_panel_script),
        isCollapsed = isCollapsed,
        onToggleCollapse = onToggleCollapse,
        headerActions = {
            if (scriptQueue != null) {
                IconButton(onClick = onLoadScriptFile) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = stringResource(R.string.editor_panel_script_change_file),
                        modifier = Modifier.size(Dimens.editorPanelHeaderIcon)
                    )
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            val q = scriptQueue
            if (q == null) {
                SectionCard(title = "Queue") {
                    Text(
                        "Muat file .txt atau .docx untuk mengisi teks per baris.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onLoadScriptFile,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Muat file .txt / .docx")
                    }
                }
            } else {
                val entries = q.pages.getOrNull(q.pageIdx)?.entries ?: emptyList()
                val entry = q.currentEntry
                SectionCard(title = "Queue") {
                    // Info baris.
                    Text(
                        text = if (entry != null) {
                            "Baris ${q.lineIdx + 1} dari ${q.lineCount}"
                        } else {
                            "Selesai • ${q.lineCount} baris"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    // Progress bar tipis.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        val done = if (entry == null) {
                            1f
                        } else {
                            q.lineIdx.toFloat() / q.lineCount.coerceAtLeast(1)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction = done.coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    // Preview antrean halaman ini: ketuk untuk lompat baris.
                    val listState = rememberLazyListState()
                    LaunchedEffect(q.pageIdx, q.lineIdx, q.fileName) {
                        if (q.lineIdx in entries.indices) {
                            listState.animateScrollToItem(q.lineIdx)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(76.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(entries) { idx, e ->
                            val isCurrent = idx == q.lineIdx
                            Surface(
                                onClick = { onScriptLine(idx) },
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = if (isCurrent) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = if (e.linkedParent != null) "↳ ${e.symbol}" else e.symbol,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    Text(
                                        text = e.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = if (isCurrent) 2 else 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isCurrent) {
                                        Icon(
                                            Icons.Default.PlayArrow,
                                            contentDescription = "Baris kini",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // Aksi utama.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onApplyScriptLine,
                            enabled = entry != null,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                        ) {
                            Text(if (hasSelection) "Masukkan" else "Buat baru")
                        }
                        OutlinedButton(
                            onClick = onSkipScriptLine,
                            enabled = entry != null,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(36.dp)
                        ) {
                            Text("Lewati")
                        }
                    }
                    // Navigasi halaman.
                    if (q.pageCount > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onScriptPage(q.pageIdx - 1) },
                                enabled = q.pageIdx > 0,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text("‹")
                            }
                            Text(
                                text = "Hal. ${q.pageIdx + 1} / ${q.pageCount}" +
                                    (q.pageLabel.ifBlank { "" }.let { if (it.isEmpty()) "" else " • $it" }),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { onScriptPage(q.pageIdx + 1) },
                                enabled = q.pageIdx < q.pageCount - 1,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text("›")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LayersToolPanel(
    layers: List<Layer>,
    selectedId: String?,
    onSelectLayer: (String?) -> Unit,
    onMoveLayer: (String, Int) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onToggleClipping: (String) -> Unit = {},
    onLoadBaseImage: () -> Unit = {},
    onDuplicateBackground: () -> Unit = {},
    backgroundLabel: String = "",
    isCollapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {}
) {
    EditorBottomPanelFrame(
        title = stringResource(R.string.editor_panel_layers),
        isCollapsed = isCollapsed,
        onToggleCollapse = onToggleCollapse
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            // Daftar layer mengisi sisa ruang panel. Slider opasitas yang
            // dulu menumpang di sini dibuang: duplikat Effect -> Opacity dan
            // penyebab utama daftar layer tergencet (hanya Latar terlihat).
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(top = 2.dp, bottom = 10.dp)
            ) {
                // Display front-first (canvas draw order is index 0 = back, last =
                // front), so "Naik" (toward front) moves the row upward.
                items(layers.reversed(), key = { it.id }) { layer ->
                    val isSelected = layer.id == selectedId
                    val canClip = layers.indexOfFirst { it.id == layer.id } > 0
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        onClick = { onSelectLayer(layer.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                IconButton(onClick = { onToggleVisibility(layer.id) }) {
                                    Icon(
                                        if (layer.isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = "Tampil atau sembunyikan"
                                    )
                                }
                                Icon(
                                    when (layer) {
                                        is Layer.TextLayer -> Icons.Default.TextFields
                                        is Layer.ImageLayer -> Icons.Default.Image
                                        else -> Icons.Default.Layers
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (canClip) {
                                    IconButton(
                                        onClick = { onToggleClipping(layer.id) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Link,
                                            contentDescription = "Clipping mask",
                                            modifier = Modifier.size(17.dp),
                                            tint = if (layer.clippingMask) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                            }
                                        )
                                    }
                                }
                                Text(
                                    text = layer.name + " • ${(layer.opacity * 100).toInt()}%" + when {
                                        layer.clippingMask -> " • Clip"
                                        layer.blendMode != com.mochits.app.model.LayerBlendMode.NORMAL -> " • ${layer.blendMode.label}"
                                        else -> ""
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            // Aksi layer ringkas dalam menu ⋮ agar baris tetap
                            // lega (slot siap untuk Clipping Mask nanti).
                            Box {
                                var layerMenuOpen by remember { mutableStateOf(false) }
                                IconButton(onClick = { layerMenuOpen = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Aksi layer")
                                }
                                DropdownMenu(
                                    expanded = layerMenuOpen,
                                    onDismissRequest = { layerMenuOpen = false }
                                ) {
                                    // List is front-first: Naik = toward front = +1 in draw order.
                                    DropdownMenuItem(
                                        text = { Text("Naik") },
                                        leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
                                        onClick = { layerMenuOpen = false; onMoveLayer(layer.id, 1) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Turun") },
                                        leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
                                        onClick = { layerMenuOpen = false; onMoveLayer(layer.id, -1) }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (layer.clippingMask) "Matikan Clipping Mask"
                                                else "Clipping Mask"
                                            )
                                        },
                                        enabled = canClip,
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.Link,
                                                contentDescription = null,
                                                tint = if (layer.clippingMask) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                            )
                                        },
                                        onClick = {
                                            layerMenuOpen = false
                                            onToggleClipping(layer.id)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Duplikat") },
                                        leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                        onClick = { layerMenuOpen = false; onDuplicateLayer(layer.id) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Hapus") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = { layerMenuOpen = false; onDeleteLayer(layer.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Baris Background terkunci: selalu paling bawah, posisi tetap.
            // Aksi: ganti gambar + duplikat jadi layer (bisa disalin).
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(8.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "Terkunci",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(text = "Latar", style = MaterialTheme.typography.bodyMedium)
                            if (backgroundLabel.isNotBlank()) {
                                Text(
                                    text = backgroundLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDuplicateBackground) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Salin jadi layer")
                        }
                        IconButton(onClick = onLoadBaseImage) {
                            Icon(Icons.Default.Image, contentDescription = "Ganti gambar latar")
                        }
                    }
                }
            }
        }
    }
}


private fun getFileNameFromUri(context: android.content.Context, uri: android.net.Uri): String? {
    var fileName: String? = null
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0) {
                fileName = cursor.getString(nameIndex)
            }
        }
    }
    return fileName ?: uri.lastPathSegment
}

@Composable
fun FontToolPanel(
    allFonts: List<FontItem>,
    selectedLayer: Layer.TextLayer?,
    defaultStyle: TextStyleConfig,
    onUpdateStyle: (TextStyleConfig, Boolean) -> Unit,
    onImportCustomFont: () -> Unit,
    onSliderDragStart: () -> Unit = {},
    onSliderDragEnd: () -> Unit = {},
    favoriteKeys: Set<String> = emptySet(),
    onToggleFavorite: ((String) -> Boolean)? = null,
    isCollapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    var showFavoritesOnly by remember { mutableStateOf(false) }
    val currentStyle = selectedLayer?.style ?: defaultStyle

    val filteredFonts = remember(allFonts, searchQuery, showFavoritesOnly, favoriteKeys) {
        var list = if (searchQuery.isBlank()) {
            allFonts
        } else {
            allFonts.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
        if (showFavoritesOnly) {
            list = list.filter { favoriteKeys.contains(it.fontNameKey) }
        }
        list
    }

    EditorBottomPanelFrame(
        title = stringResource(R.string.editor_panel_font),
        isCollapsed = isCollapsed,
        onToggleCollapse = onToggleCollapse
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            SectionCard(title = "Search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Cari font...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = onImportCustomFont, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Impor font",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (onToggleFavorite != null && favoriteKeys.isNotEmpty()) {
                FilterChip(
                    selected = showFavoritesOnly,
                    onClick = { showFavoritesOnly = !showFavoritesOnly },
                    label = { Text("Favorit (${favoriteKeys.size})") },
                    leadingIcon = {
                        Icon(
                            if (showFavoritesOnly) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }
            }
            SectionCard(title = "Fonts") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(filteredFonts) { fontItem ->
                    val isSelected = currentStyle.fontName.equals(fontItem.name, ignoreCase = true)
                    val isFavorite = favoriteKeys.contains(fontItem.fontNameKey)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            onUpdateStyle(currentStyle.copy(fontName = fontItem.name), true)
                        },
                        label = { Text(text = fontItem.name, maxLines = 1) },
                        leadingIcon = if (onToggleFavorite != null) {
                            {
                                IconButton(
                                    onClick = { onToggleFavorite.invoke(fontItem.fontNameKey) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = if (isFavorite) {
                                            "Hapus ${fontItem.name} dari favorit"
                                        } else {
                                            "Favoritkan ${fontItem.name}"
                                        },
                                        tint = if (isFavorite) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else null,
                        trailingIcon = if (fontItem.isCustom) {
                            {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = CircleShape
                                ) {
                                    Text(
                                        "Kustom",
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        } else null
                    )
                }
            }
            }

            SectionCard(title = "Style & Size") {
            OptionCycler(
                label = "Style",
                options = listOf("Regular", "Bold", "Italic", "BoldItalic"),
                selected = currentStyle.fontStyle,
                onSelect = { onUpdateStyle(currentStyle.copy(fontStyle = it), true) },
                labelOf = { if (it == "BoldItalic") "Bold+Italic" else it }
            )

            Text("Ukuran: ${currentStyle.fontSize.toInt()} px", style = MaterialTheme.typography.labelLarge)
            Slider(
                // Range must cover the canvas resize-handle clamp (10..300); a
                // narrower range crashes (M3 Slider requires value in range).
                value = currentStyle.fontSize.coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE),
                onValueChange = {
                    onSliderDragStart()
                    onUpdateStyle(currentStyle.copy(fontSize = it), false)
                },
                onValueChangeFinished = {
                    onSliderDragEnd()
                },
                valueRange = MIN_FONT_SIZE..MAX_FONT_SIZE,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                "Jarak huruf: ${(currentStyle.letterSpacing * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge
            )
            Slider(
                value = currentStyle.letterSpacing.coerceIn(-0.05f, 0.20f),
                onValueChange = {
                    onSliderDragStart()
                    onUpdateStyle(currentStyle.copy(letterSpacing = it), false)
                },
                onValueChangeFinished = {
                    onSliderDragEnd()
                },
                valueRange = -0.05f..0.20f,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                "Jarak baris: ${(currentStyle.lineSpacing * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge
            )
            Slider(
                value = currentStyle.lineSpacing.coerceIn(0.8f, 2f),
                onValueChange = {
                    onSliderDragStart()
                    onUpdateStyle(currentStyle.copy(lineSpacing = it), false)
                },
                onValueChangeFinished = {
                    onSliderDragEnd()
                },
                valueRange = 0.8f..2f,
                modifier = Modifier.fillMaxWidth()
            )
            TextButton(onClick = {
                onUpdateStyle(currentStyle.copy(letterSpacing = 0f, lineSpacing = 1f), true)
            }) {
                Text("Reset jarak")
            }
            }

        }
    }
}

@Composable
fun StylePresetPanel(
    presets: List<com.mochits.app.model.TextStylePreset>,
    selectedLayer: Layer.TextLayer?,
    onApplyPreset: (com.mochits.app.model.TextStylePreset) -> Unit,
    onSavePreset: ((String) -> com.mochits.app.model.TextStylePreset?)? = null,
    onDeletePreset: ((String) -> Boolean)? = null,
    onDeleteAllBuiltIns: (() -> Int)? = null,
    pinnedIds: Set<String> = emptySet(),
    onTogglePin: ((String) -> Boolean)? = null,
    isCollapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {}
) {
    var presetName by remember { mutableStateOf("") }

    EditorBottomPanelFrame(
        title = stringResource(R.string.editor_panel_style),
        isCollapsed = isCollapsed,
        onToggleCollapse = onToggleCollapse
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            SectionCard(title = "Save") {
            if (onDeleteAllBuiltIns != null && presets.any { it.isBuiltIn }) {
                TextButton(
                    onClick = { onDeleteAllBuiltIns() },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "Hapus semua bawaan",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    placeholder = { Text("Nama preset baru") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (presetName.isNotBlank()) {
                            onSavePreset?.invoke(presetName)
                            presetName = ""
                        }
                    },
                    enabled = presetName.isNotBlank()
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Simpan preset")
                }
            }
            }

            presets.forEach { preset ->
                Surface(
                    tonalElevation = 2.dp,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onApplyPreset(preset) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(preset.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                text = "${preset.fontName} • ${preset.fontStyle} • " +
                                    "${preset.alignment.name.lowercase().replaceFirstChar { it.titlecase() }} • " +
                                    (if (preset.shape == com.mochits.app.model.TextContainerShape.OVAL) "Oval" else "Kotak") +
                                    (if (preset.isBuiltIn) " • Bawaan" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (onTogglePin != null) {
                            val pinned = pinnedIds.contains(preset.id)
                            IconButton(
                                onClick = { onTogglePin.invoke(preset.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.PushPin,
                                    contentDescription = if (pinned) "Lepas preset" else "Sematkan ke atas",
                                    tint = if (pinned) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (onDeletePreset != null) {
                            IconButton(
                                onClick = { onDeletePreset.invoke(preset.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Hapus preset",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else if (preset.isBuiltIn) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }
}
