package com.painto.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint as NativePaint
import android.graphics.Path as NativePath
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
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
    PENCIL("Pencil"), ERASER("Eraser"), LINE("Line"),
    RECTANGLE("Rectangle"), OVAL("Oval")
}

private data class StrokeAction(
    val tool: Tool,
    val points: List<Offset>,
    val color: Color,
    val width: Float
)

@Composable
private fun PaintoEditor(activity: ComponentActivity) {
    val actions = remember { mutableStateListOf<StrokeAction>() }
    val redo = remember { mutableStateListOf<StrokeAction>() }
    var tool by remember { mutableStateOf(Tool.PENCIL) }
    var color by remember { mutableStateOf(Color(0xFF202124)) }
    var brushWidth by remember { mutableFloatStateOf(5f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var imageBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var canvasSize by remember { mutableStateOf(Size(1200f, 900f)) }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }

    val importImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                activity.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.let { loaded ->
                bitmap = loaded
                imageBitmap = loaded.asImageBitmap()
                canvasSize = Size(loaded.width.toFloat(), loaded.height.toFloat())
                actions.clear()
                redo.clear()
                zoom = 1f
                pan = Offset.Zero
            }
        }
    }

    val exportImage = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val width = canvasSize.width.toInt().coerceIn(1, 8192)
                val height = canvasSize.height.toInt().coerceIn(1, 8192)
                val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val nativeCanvas = android.graphics.Canvas(output)
                nativeCanvas.drawColor(android.graphics.Color.WHITE)
                bitmap?.let { source ->
                    val p = NativePaint(NativePaint.ANTI_ALIAS_FLAG or NativePaint.FILTER_BITMAP_FLAG)
                    nativeCanvas.drawBitmap(source, null, Rect(0, 0, width, height), p)
                }
                actions.forEach { a ->
                    val p = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                        color = a.color.toArgb()
                        strokeWidth = a.width
                        style = NativePaint.Style.STROKE
                        strokeCap = NativePaint.Cap.ROUND
                        strokeJoin = NativePaint.Join.ROUND
                    }
                    if (a.points.isNotEmpty()) {
                        val first = a.points.first()
                        when (a.tool) {
                            Tool.PENCIL, Tool.ERASER -> {
                                if (a.points.size == 1) {
                                    p.style = NativePaint.Style.FILL
                                    nativeCanvas.drawCircle(first.x, first.y, a.width / 2f, p)
                                } else {
                                    val path = NativePath().apply {
                                        moveTo(first.x, first.y)
                                        a.points.drop(1).forEach { lineTo(it.x, it.y) }
                                    }
                                    nativeCanvas.drawPath(path, p)
                                }
                            }
                            Tool.LINE -> if (a.points.size >= 2) {
                                val end = a.points.last()
                                nativeCanvas.drawLine(first.x, first.y, end.x, end.y, p)
                            }
                            Tool.RECTANGLE, Tool.OVAL -> if (a.points.size >= 2) {
                                val end = a.points.last()
                                val left = min(first.x, end.x)
                                val top = min(first.y, end.y)
                                val right = maxOf(first.x, end.x)
                                val bottom = maxOf(first.y, end.y)
                                if (a.tool == Tool.RECTANGLE)
                                    nativeCanvas.drawRect(left, top, right, bottom, p)
                                else
                                    nativeCanvas.drawOval(left, top, right, bottom, p)
                            }
                        }
                    }
                }
                activity.contentResolver.openOutputStream(uri)?.use {
                    output.compress(Bitmap.CompressFormat.PNG, 100, it)
                } ?: error("Could not open destination")
                output.recycle()
            }
        }
    }

    val palette = listOf(
        Color.Black, Color.White, Color(0xFFE53935), Color(0xFFFF9800),
        Color(0xFFFFEB3B), Color(0xFF43A047), Color(0xFF00BCD4),
        Color(0xFF1E88E5), Color(0xFF3949AB), Color(0xFF8E24AA),
        Color(0xFFEC407A), Color(0xFF795548), Color(0xFF9E9E9E)
    )

    Column(Modifier.fillMaxSize().background(Color(0xFFE9EDF2))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF202A35)).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Painto", color = Color.White, fontSize = 21.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { importImage.launch("image/*") }) { Text("Import", color = Color.White) }
            TextButton(onClick = { exportImage.launch("Painto.png") }) { Text("Export PNG", color = Color.White) }
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Color(0xFFDDE3EA)).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Tool.entries.forEach { item ->
                FilterChip(selected = tool == item, onClick = { tool = item }, label = { Text(item.title) })
            }
            TextButton(onClick = {
                if (actions.isNotEmpty()) redo.add(actions.removeAt(actions.lastIndex))
            }, enabled = actions.isNotEmpty()) { Text("Undo") }
            TextButton(onClick = {
                if (redo.isNotEmpty()) actions.add(redo.removeAt(redo.lastIndex))
            }, enabled = redo.isNotEmpty()) { Text("Redo") }
            TextButton(onClick = {
                actions.clear(); redo.clear(); bitmap = null; imageBitmap = null
                canvasSize = Size(1200f, 900f); zoom = 1f; pan = Offset.Zero
            }) { Text("New") }
        }

        Row(
            Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Brush ${brushWidth.toInt()} px", fontSize = 12.sp)
            Slider(
                value = brushWidth, onValueChange = { brushWidth = it },
                valueRange = 1f..80f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Color.White).padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Color", fontSize = 12.sp)
            palette.forEach { c ->
                Surface(
                    modifier = Modifier.size(27.dp),
                    shape = CircleShape,
                    color = c,
                    border = androidx.compose.foundation.BorderStroke(
                        if (color == c) 3.dp else 1.dp,
                        if (color == c) Color(0xFF1976D2) else Color.LightGray
                    ),
                    onClick = { color = c }
                ) {}
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF9CA8B5)).padding(8.dp)) {
            Canvas(
                Modifier.fillMaxSize()
                    .transformable(
                        rememberTransformableState { zoomChange, panChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(0.1f, 16f)
                            pan += panChange
                        }
                    )
                    .pointerInput(tool, color, brushWidth, zoom) {
                        detectDragGestures(
                            onDragStart = { activePoints = listOf(it) },
                            onDrag = { change, _ ->
                                activePoints = activePoints + change.position
                                change.consume()
                            },
                            onDragEnd = {
                                if (activePoints.isNotEmpty()) {
                                    val drawColor = if (tool == Tool.ERASER) Color.White else color
                                    val width = if (tool == Tool.ERASER) brushWidth * 3f else brushWidth
                                    actions.add(StrokeAction(tool, activePoints, drawColor, width))
                                    redo.clear()
                                }
                                activePoints = emptyList()
                            },
                            onDragCancel = { activePoints = emptyList() }
                        )
                    }
            ) {
                drawContext.transform.translate(pan.x, pan.y)
                drawContext.transform.scale(zoom, zoom, Offset.Zero)
                drawRect(Color.White, size = size)
                imageBitmap?.let { img ->
                    val scale = min(size.width / img.width, size.height / img.height)
                    val w = img.width * scale
                    val h = img.height * scale
                    drawImage(img, dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()))
                }
                (actions + if (activePoints.isNotEmpty()) listOf(StrokeAction(tool, activePoints,
                    if (tool == Tool.ERASER) Color.White else color,
                    if (tool == Tool.ERASER) brushWidth * 3f else brushWidth)) else emptyList())
                    .forEach { action -> drawAction(action) }
            }
        }

        Row(
            Modifier.fillMaxWidth().background(Color(0xFF202A35)).padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${(zoom * 100).toInt()}%", color = Color.White, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { zoom = (zoom / 1.25f).coerceAtLeast(0.1f) }) { Text("−", color = Color.White) }
            TextButton(onClick = { zoom = (zoom * 1.25f).coerceAtMost(16f) }) { Text("+", color = Color.White) }
            TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Text("Fit / Reset", color = Color.White) }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAction(action: StrokeAction) {
    if (action.points.isEmpty()) return
    val a = action.points.first()
    val b = action.points.last()
    val style = Stroke(width = action.width)
    when (action.tool) {
        Tool.PENCIL, Tool.ERASER -> {
            if (action.points.size == 1) drawCircle(action.color, action.width / 2f, a)
            else {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(a.x, a.y)
                    action.points.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(path, action.color, style = style)
            }
        }
        Tool.LINE -> if (action.points.size >= 2) drawLine(action.color, a, b, action.width)
        Tool.RECTANGLE -> if (action.points.size >= 2) {
            drawRect(action.color, Offset(min(a.x, b.x), min(a.y, b.y)),
                Size(abs(b.x - a.x), abs(b.y - a.y)), style = style)
        }
        Tool.OVAL -> if (action.points.size >= 2) {
            drawOval(action.color, Offset(min(a.x, b.x), min(a.y, b.y)),
                Size(abs(b.x - a.x), abs(b.y - a.y)), style = style)
        }
    }
}

private fun Color.toArgb(): Int =
    android.graphics.Color.argb(
        (alpha * 255).toInt(), (red * 255).toInt(),
        (green * 255).toInt(), (blue * 255).toInt()
    )
