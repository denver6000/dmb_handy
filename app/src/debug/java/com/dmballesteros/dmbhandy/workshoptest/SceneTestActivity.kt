package com.dmballesteros.dmbhandy.workshoptest

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.dmballesteros.dmbhandy.data.gcode.readPrintFile
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme
import com.dmballesteros.dmbhandy.ui.workshop.PrintMesh
import com.dmballesteros.dmbhandy.ui.workshop.PrinterScene
import com.dmballesteros.dmbhandy.ui.workshop.buildPrintMesh
import io.github.sceneview.RenderQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val LAYERS = 240

/**
 * Shows whether the 3D scene is smooth enough on a real phone. Uses a Benchy that is part of the debug build.
 *
 * To compare settings: adb shell am start -S -n <package>/.workshoptest.SceneTestActivity --es quality Default --ez moving false
 */
class SceneTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent { DMBHandyTheme(darkTheme = true) { SceneTest() } }
    }

    @Composable
    private fun SceneTest() {
        var print by remember { mutableStateOf<PrintMesh?>(null) }
        var loading by remember { mutableStateOf("Reading the G-code") }
        var layers by remember { mutableIntStateOf(LAYERS / 2) }
        var isMoving by remember { mutableStateOf(intent.getBooleanExtra("moving", true)) }
        val nozzle = remember { mutableFloatStateOf(0f) }
        val quality = remember { RenderQuality.valueOf(intent.getStringExtra("quality") ?: "Performance") }
        val frames = remember { FrameTimes() }

        LaunchedEffect(Unit) {
            withContext(Dispatchers.Default) {
                val file = File(cacheDir, "benchy.gcode.3mf")
                assets.open(file.name).use { from -> file.outputStream().use(from::copyTo) }
                val start = System.nanoTime()
                val shape = readPrintFile(file)
                val read = System.nanoTime()
                val mesh = shape?.let(::buildPrintMesh)
                val built = System.nanoTime()
                print = mesh
                loading = "Read in ${(read - start) / 1_000_000} ms, mesh in ${(built - read) / 1_000_000} ms, " +
                    "${(mesh?.indices?.size ?: 0) / 3} triangles"
                Log.i("SceneTest", loading)
            }
        }
        LaunchedEffect(isMoving) {
            // Once round a layer every 6 seconds
            while (isMoving) withFrameNanos { nozzle.floatValue = it % 6_000_000_000L / 6e9f }
        }

        Box(Modifier.fillMaxSize()) {
            PrinterScene(
                print = print,
                layers = layers,
                printColor = Color(0xFFF7557E),
                nozzlePart = { nozzle.floatValue },
                modifier = Modifier.fillMaxSize(),
                quality = quality,
                onFrame = frames::add,
            )
            Column(Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(16.dp)) {
                Text(frames.summary, color = Color.White)
                Text(loading, color = Color.LightGray)
            }
            Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Layer $layers of $LAYERS", Modifier.weight(1f), color = Color.White)
                    Text("Move the nozzle ", color = Color.White)
                    Switch(checked = isMoving, onCheckedChange = { isMoving = it })
                }
                Slider(layers.toFloat(), { layers = it.roundToInt() }, valueRange = 0f..LAYERS.toFloat())
            }
        }
    }
}

/** Time between pictures, summed up every second. Longer gaps mean the scene had nothing new to draw. */
private class FrameTimes {
    var summary by mutableStateOf("")
        private set
    private var last = 0L
    private val gaps = mutableListOf<Float>()

    fun add(time: Long) {
        val gap = (time - last) / 1e6f
        last = time
        if (gap <= 0 || gap > 500) return
        gaps += gap
        if (gaps.sum() < 1000) return
        val sorted = gaps.sorted()
        summary = "%.0f pictures a second, typical %.1f ms, slowest %.0f ms"
            .format(1000 / gaps.average(), sorted[sorted.size / 2], sorted.last())
        Log.i("SceneTest", summary)
        gaps.clear()
    }
}
