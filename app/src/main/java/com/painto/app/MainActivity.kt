
package com.painto.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class PaintStroke(
    val points: List<Offset>,
    val color: Color,
    val width: Float
)

private enum class PaintTool {
    PENCIL, ERASER
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PaintoApp()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaintoApp() {

    var tool by remember { mutableStateOf(PaintTool.PENCIL) }
    var selectedColor by remember { mutableStateOf(Color(0xFF202124)) }
    var brushWidth by remember { mutableFloatStateOf(6f) }

    var strokes by remember { mutableStateOf(listOf<PaintStroke>()) }
    var redo by remember { mutableStateOf(listOf<PaintStroke>()) }
    var currentPoints by remember { mutableStateOf(listOf<Offset>()) }

    val palette = listOf(
        Color.Black,
        Color.White,
        Color(0xFFE53935),
        Color(0xFFFF9800),
        Color(0xFFFFEB3B),
        Color(0xFF43A047),
        Color(0xFF00BCD4),
        Color(0xFF1E88E5),
        Color(0xFF3949AB),
        Color(0xFF8E24AA),
        Color(0xFF795548),
        Color(0xFF9E9E9E)
    )

    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Painto", fontSize = 21.sp)
                            Text(
                                "Touchscreen drawing studio",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {

                        IconButton(onClick = {
                            if (strokes.isNotEmpty()) {
                                redo = redo + strokes.last()
                                strokes = strokes.dropLast(1)
                            }
                        }) {
                            Icon(Icons.Default.Undo, "Undo")
                        }

                        IconButton(onClick = {
                            if (redo.isNotEmpty()) {
                                strokes = strokes + redo.last()
                                redo = redo.dropLast(1)
                            }
                        }) {
                            Icon(Icons.Default.Redo, "Redo")
                        }

                        IconButton(onClick = {
                            strokes = emptyList()
                            redo = emptyList()
                            currentPoints = emptyList()
                        }) {
                            Icon(Icons.Default.Delete, "Clear canvas")
                        }
                    }
                )
            }
        ) { padding ->

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(Color(0xFFE9EAED))
            ) {

                // Drawing tools

                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF8F8F8))
                        .horizontalScroll(rememberScrollState())
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {

                    FilterChip(
                        selected = tool == PaintTool.PENCIL,
                        onClick = { tool = PaintTool.PENCIL },
                        label = { Text("Pencil") },
                        leadingIcon = {
                            Icon(Icons.Default.Brush, null)
                        }
                    )

                    FilterChip(
                        selected = tool == PaintTool.ERASER,
                        onClick = { tool = PaintTool.ERASER },
                        label = { Text("Eraser") },
                        leadingIcon = {
                            Icon(Icons.Default.Delete, null)
                        }
                    )
                }

                // Brush thickness

                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {

                    Text("Size", fontSize = 13.sp)

                    Slider(
                        value = brushWidth,
                        onValueChange = { brushWidth = it },
                        valueRange = 1f..40f,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )

                    Text("${brushWidth.toInt()} px", fontSize = 12.sp)
                }

                // Color palette

                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {

                    Text("Color", fontSize = 13.sp)

                    palette.forEach { color ->

                        Box(
                            Modifier
                                .size(30.dp)
                                .background(color, CircleShape)
                                .border(
                                    width = if (selectedColor == color) 3.dp else 1.dp,
                                    color = if (selectedColor == color)
                                        Color(0xFF1976D2)
                                    else Color.LightGray,
                                    shape = CircleShape
                                )
                                .pointerInput(color) {
                                    detectTapGestures(
                                        onTap = {
                                            selectedColor = color
                                            tool = PaintTool.PENCIL
                                        }
                                    )
                                }
                        )
                    }
                }

                // Drawing canvas

                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                ) {

                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .background(Color.White)
                            .border(1.dp, Color(0xFFB9BCC2))
                            .pointerInput(
                                tool,
                                selectedColor,
                                brushWidth
                            ) {

                                detectDragGestures(

                                    onDragStart = { start ->
                                        currentPoints = listOf(start)
                                    },

                                    onDrag = { change, _ ->
                                        currentPoints =
                                            currentPoints + change.position
                                        change.consume()
                                    },

                                    onDragEnd = {

                                        if (currentPoints.isNotEmpty()) {

                                            val color =
                                                if (tool == PaintTool.ERASER)
                                                    Color.White
                                                else selectedColor

                                            val width =
                                                if (tool == PaintTool.ERASER)
                                                    brushWidth * 3f
                                                else brushWidth

                                            strokes = strokes + PaintStroke(
                                                currentPoints,
                                                color,
                                                width
                                            )

                                            redo = emptyList()
                                            currentPoints = emptyList()
                                        }
                                    }
                                )
                            }
                    ) {

                        fun drawStroke(stroke: PaintStroke) {

                            if (stroke.points.size == 1) {

                                drawCircle(
                                    color = stroke.color,
                                    radius = stroke.width / 2f,
                                    center = stroke.points.first()
                                )

                            } else {

                                val path = Path().apply {

                                    moveTo(
                                        stroke.points.first().x,
                                        stroke.points.first().y
                                    )

                                    stroke.points.drop(1).forEach {
                                        lineTo(it.x, it.y)
                                    }
                                }

                                drawPath(
                                    path = path,
                                    color = stroke.color,
                                    style = Stroke(
                                        width = stroke.width,
                                        cap = StrokeCap.Round
                                    )
                                )
                            }
                        }

                        strokes.forEach {
                            drawStroke(it)
                        }

                        if (currentPoints.isNotEmpty()) {

                            drawStroke(
                                PaintStroke(
                                    points = currentPoints,
                                    color = if (tool == PaintTool.ERASER)
                                        Color.White
                                    else selectedColor,
                                    width = if (tool == PaintTool.ERASER)
                                        brushWidth * 3f
                                    else brushWidth
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
