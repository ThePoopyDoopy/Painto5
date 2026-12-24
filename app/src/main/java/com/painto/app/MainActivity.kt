package com.painto.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint as NativePaint
import android.graphics.Path as NativePath
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.min

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { PaintoEditor(this) } }
    }
}

private enum class Tool(val title: String) {
    PENCIL("Pencil"), ERASER("Eraser"), LINE("Line"), RECTANGLE("Rectangle"), OVAL("Oval"), TEXT("Text")
}

private data class StrokeAction(val tool: Tool, val points: List<Offset>, val color: Color, val width: Float)
private data class TextAction(
    val text: String, val position: Offset, val color: Color, val size: Float,
    val bold: Boolean, val italic: Boolean, val underline: Boolean
)

@Composable
private fun PaintoEditor(activity: ComponentActivity) {
    val actions = remember { mutableStateListOf<StrokeAction>() }
    val textActions = remember { mutableStateListOf<TextAction>() }
    val redoActions = remember { mutableStateListOf<StrokeAction>() }
    val redoTexts = remember { mutableStateListOf<TextAction>() }
    var tool by remember { mutableStateOf(Tool.PENCIL) }
    var color by remember { mutableStateOf(Color(0xFF202124)) }
    var brushWidth by remember { mutableFloatStateOf(5f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var imageBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var hideToolbar by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var navigationMode by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf(false) }
    var pendingText by remember { mutableStateOf("") }
    var textSize by remember { mutableFloatStateOf(36f) }
    var textBold by remember { mutableStateOf(false) }
    var textItalic by remember { mutableStateOf(false) }
    var textUnderline by remember { mutableStateOf(false) }
    var textToPlace by remember { mutableStateOf<String?>(null) }

    SideEffect {
        activity.window.decorView.systemUiVisibility = if (fullScreen) {
            (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        } else 0
    }

    val importImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runCatching {
            activity.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.let { loaded ->
            bitmap = loaded
            imageBitmap = loaded.asImageBitmap()
            actions.clear(); textActions.clear(); redoActions.clear(); redoTexts.clear()
            zoom = 1f; pan = Offset.Zero
        }
    }
    val exportImage = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) runCatching {
            val width = (bitmap?.width ?: 1600).coerceIn(1, 8192)
            val height = (bitmap?.height ?: 1200).coerceIn(1, 8192)
            val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val nc = android.graphics.Canvas(output)
            nc.drawColor(android.graphics.Color.WHITE)
            bitmap?.let { source -> nc.drawBitmap(source, null, Rect(0, 0, width, height), NativePaint(NativePaint.ANTI_ALIAS_FLAG or NativePaint.FILTER_BITMAP_FLAG)) }
            val sx = width / 1200f
            val sy = height / 900f
            actions.forEach { a ->
                if (a.points.isEmpty()) return@forEach
                val p = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                    this.color = a.color.toArgb(); strokeWidth = a.width * sx
                    style = NativePaint.Style.STROKE; strokeCap = NativePaint.Cap.ROUND; strokeJoin = NativePaint.Join.ROUND
                }
                val first = a.points.first(); val last = a.points.last()
                when (a.tool) {
                    Tool.PENCIL, Tool.ERASER -> if (a.points.size == 1) {
                        p.style = NativePaint.Style.FILL; nc.drawCircle(first.x * sx, first.y * sy, a.width * sx / 2f, p)
                    } else {
                        val path = NativePath().apply { moveTo(first.x * sx, first.y * sy); a.points.drop(1).forEach { lineTo(it.x * sx, it.y * sy) } }
                        nc.drawPath(path, p)
                    }
                    Tool.LINE -> if (a.points.size >= 2) nc.drawLine(first.x * sx, first.y * sy, last.x * sx, last.y * sy, p)
                    Tool.RECTANGLE -> if (a.points.size >= 2) nc.drawRect(min(first.x,last.x)*sx, min(first.y,last.y)*sy, maxOf(first.x,last.x)*sx, maxOf(first.y,last.y)*sy, p)
                    Tool.OVAL -> if (a.points.size >= 2) nc.drawOval(min(first.x,last.x)*sx, min(first.y,last.y)*sy, maxOf(first.x,last.x)*sx, maxOf(first.y,last.y)*sy, p)
                    Tool.TEXT -> Unit
                }
            }
            textActions.forEach { t ->
                val p = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                    color = t.color.toArgb(); textSize = t.size * sx
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,
                        (if (t.bold) android.graphics.Typeface.BOLD else 0) or (if (t.italic) android.graphics.Typeface.ITALIC else 0))
                    isUnderlineText = t.underline
                }
                nc.drawText(t.text, t.position.x * sx, t.position.y * sy, p)
            }
            activity.contentResolver.openOutputStream(uri)?.use { output.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: error("Cannot write PNG")
            output.recycle()
        }
    }

    val palette = listOf(Color.Black, Color.White, Color(0xFFE53935), Color(0xFFFF9800), Color(0xFFFFEB3B), Color(0xFF43A047), Color(0xFF00BCD4), Color(0xFF1E88E5), Color(0xFF3949AB), Color(0xFF8E24AA), Color(0xFFEC407A), Color(0xFF795548), Color(0xFF9E9E9E))

    Column(Modifier.fillMaxSize().background(Color(0xFFE9EDF2))) {
        if (!hideToolbar) {
            Row(Modifier.fillMaxWidth().background(Color(0xFF202A35)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Painto", color = Color.White, fontSize = 21.sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { importImage.launch("image/*") }) { Text("Import", color = Color.White) }
                TextButton(onClick = { exportImage.launch("Painto.png") }) { Text("Export PNG", color = Color.White) }
                TextButton(onClick = { fullScreen = !fullScreen }) { Text(if (fullScreen) "Exit Full" else "Full screen", color = Color.White) }
                TextButton(onClick = { hideToolbar = true }) { Text("Hide", color = Color.White) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Color(0xFFDDE3EA)).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tool.entries.forEach { item -> FilterChip(selected = tool == item, onClick = { tool = item }, label = { Text(item.title) }) }
                TextButton(onClick = { textDialog = true; tool = Tool.TEXT }) { Text("Add text") }
                TextButton(onClick = {
                    if (textActions.isNotEmpty()) redoTexts.add(textActions.removeAt(textActions.lastIndex))
                    else if (actions.isNotEmpty()) redoActions.add(actions.removeAt(actions.lastIndex))
                }, enabled = actions.isNotEmpty() || textActions.isNotEmpty()) { Text("Undo") }
                TextButton(onClick = {
                    if (redoTexts.isNotEmpty()) textActions.add(redoTexts.removeAt(redoTexts.lastIndex))
                    else if (redoActions.isNotEmpty()) actions.add(redoActions.removeAt(redoActions.lastIndex))
                }, enabled = redoActions.isNotEmpty() || redoTexts.isNotEmpty()) { Text("Redo") }
                TextButton(onClick = { actions.clear(); textActions.clear(); redoActions.clear(); redoTexts.clear(); bitmap = null; imageBitmap = null; zoom = 1f; pan = Offset.Zero }) { Text("New") }
            }
            Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 8.dp, vertical = 0.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Brush ${brushWidth.toInt()} px", fontSize = 12.sp)
                Slider(value = brushWidth, onValueChange = { brushWidth = it }, valueRange = 1f..80f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Color.White).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Color", fontSize = 12.sp)
                palette.forEach { c -> Surface(Modifier.size(27.dp), shape = CircleShape, color = c, border = androidx.compose.foundation.BorderStroke(if (color == c) 3.dp else 1.dp, if (color == c) Color(0xFF1976D2) else Color.LightGray), onClick = { color = c }) {} }
            }
        } else {
            Row(Modifier.fillMaxWidth().background(Color(0xFF202A35)), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { hideToolbar = false }) { Text("Show toolbar", color = Color.White) }
                TextButton(onClick = { fullScreen = !fullScreen }) { Text(if (fullScreen) "Exit full screen" else "Full screen", color = Color.White) }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF9CA8B5)).padding(6.dp).clipToBounds()) {
            Canvas(
                Modifier.fillMaxSize().clipToBounds()
                    .transformable(rememberTransformableState { zoomChange, panChange, _ ->
                        zoom = (zoom * zoomChange).coerceIn(0.1f, 100f)
                        pan += panChange
                    })
                    .pointerInput(tool, color, brushWidth, zoom, pan, navigationMode, textToPlace) {
                        detectDragGestures(
                            onDragStart = { point ->
                                if (!navigationMode && textToPlace == null && tool != Tool.TEXT) activePoints = listOf(Offset((point.x - pan.x) / zoom, (point.y - pan.y) / zoom))
                            },
                            onDrag = { change, _ ->
                                if (navigationMode) pan += change.position - change.previousPosition
                                else if (textToPlace == null && tool != Tool.TEXT) {
                                    val p = Offset((change.position.x - pan.x) / zoom, (change.position.y - pan.y) / zoom)
                                    activePoints = activePoints + p
                                }
                                change.consume()
                            },
                            onDragEnd = {
                                if (activePoints.isNotEmpty()) {
                                    actions.add(StrokeAction(tool, activePoints, if (tool == Tool.ERASER) Color.White else color, if (tool == Tool.ERASER) brushWidth * 3f else brushWidth))
                                    redoActions.clear(); redoTexts.clear()
                                }
                                activePoints = emptyList()
                            },
                            onDragCancel = { activePoints = emptyList() }
                        )
                    }
                    .pointerInput(textToPlace, zoom, pan) {
                        detectTapGestures(onTap = { point ->
                            textToPlace?.let { value ->
                                textActions.add(TextAction(value, Offset((point.x - pan.x) / zoom, (point.y - pan.y) / zoom), color, textSize, textBold, textItalic, textUnderline))
                                redoTexts.clear(); textToPlace = null
                            }
                        }, onDoubleTap = { point ->
                            navigationMode = !navigationMode
                            val targetZoom = if (zoom < 2f) 4f else 1f
                            val factor = targetZoom / zoom
                            pan = point - (point - pan) * factor
                            zoom = targetZoom
                        })
                    }
                    .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
            ) {
                drawRect(Color.White, size = size)
                imageBitmap?.let { img ->
                    val fit = min(size.width / img.width, size.height / img.height)
                    val w = img.width * fit; val h = img.height * fit
                    drawImage(img, dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()))
                }
                actions.forEach { drawAction(it) }
                if (activePoints.isNotEmpty()) drawAction(StrokeAction(tool, activePoints, if (tool == Tool.ERASER) Color.White else color, if (tool == Tool.ERASER) brushWidth * 3f else brushWidth))
                textActions.forEach { item ->
                    val p = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                        this.color = item.color.toArgb(); textSize = item.size
                        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,
                            (if (item.bold) android.graphics.Typeface.BOLD else 0) or (if (item.italic) android.graphics.Typeface.ITALIC else 0))
                        isUnderlineText = item.underline
                    }
                    drawContext.canvas.nativeCanvas.drawText(item.text, item.position.x, item.position.y, p)
                }
            }
            if (textToPlace != null) Surface(Modifier.align(Alignment.TopCenter).padding(8.dp), color = Color(0xFF202A35), shape = MaterialTheme.shapes.small) {
                Text("Tap the canvas to place text", color = Color.White, modifier = Modifier.padding(8.dp))
            }
            if (navigationMode) Surface(Modifier.align(Alignment.TopStart).padding(8.dp), color = Color(0xFF202A35), shape = MaterialTheme.shapes.small) {
                Text("Navigation: drag to move · double-tap to zoom", color = Color.White, modifier = Modifier.padding(8.dp), fontSize = 11.sp)
            }
        }

        if (!hideToolbar) Row(Modifier.fillMaxWidth().background(Color(0xFF202A35)).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Zoom ${(zoom * 100).toInt()}%", color = Color.White, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { zoom = (zoom / 1.5f).coerceAtLeast(0.1f) }) { Text("−", color = Color.White) }
            TextButton(onClick = { zoom = (zoom * 1.5f).coerceAtMost(100f) }) { Text("+", color = Color.White) }
            TextButton(onClick = { zoom = 1f; pan = Offset.Zero; navigationMode = false }) { Text("Fit / Reset", color = Color.White) }
            TextButton(onClick = { navigationMode = !navigationMode }) { Text(if (navigationMode) "Draw" else "Move") }
        }
    }

    if (textDialog) {
        AlertDialog(
            onDismissRequest = { textDialog = false },
            title = { Text("Add text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = pendingText, onValueChange = { pendingText = it }, label = { Text("Text") })
                    Text("Size: ${textSize.toInt()} px")
                    Slider(value = textSize, onValueChange = { textSize = it }, valueRange = 8f..160f)
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(textBold, { textBold = it }); Text("Bold") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(textItalic, { textItalic = it }); Text("Italic") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(textUnderline, { textUnderline = it }); Text("Underline") }
                }
            },
            confirmButton = { TextButton(onClick = { if (pendingText.isNotBlank()) textToPlace = pendingText; textDialog = false }) { Text("Place on canvas") } },
            dismissButton = { TextButton(onClick = { textDialog = false }) { Text("Cancel") } }
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAction(action: StrokeAction) {
    if (action.points.isEmpty()) return
    val a = action.points.first(); val b = action.points.last(); val style = Stroke(width = action.width)
    when (action.tool) {
        Tool.PENCIL, Tool.ERASER -> if (action.points.size == 1) drawCircle(action.color, action.width / 2f, a) else {
            val path = androidx.compose.ui.graphics.Path().apply { moveTo(a.x, a.y); action.points.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(path, action.color, style = style)
        }
        Tool.LINE -> if (action.points.size >= 2) drawLine(action.color, a, b, action.width)
        Tool.RECTANGLE -> if (action.points.size >= 2) drawRect(action.color, Offset(min(a.x,b.x),min(a.y,b.y)), Size(abs(b.x-a.x),abs(b.y-a.y)), style=style)
        Tool.OVAL -> if (action.points.size >= 2) drawOval(action.color, Offset(min(a.x,b.x),min(a.y,b.y)), Size(abs(b.x-a.x),abs(b.y-a.y)), style=style)
        Tool.TEXT -> Unit
    }
}

private fun Color.toArgb(): Int = android.graphics.Color.argb((alpha*255).toInt(), (red*255).toInt(), (green*255).toInt(), (blue*255).toInt())
