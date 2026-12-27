package com.dmballesteros.dmbhandy.workshoptest

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.dmballesteros.dmbhandy.data.gcode.buildPrintMesh
import com.dmballesteros.dmbhandy.data.gcode.readPrintFile
import com.dmballesteros.dmbhandy.data.printer.AmsSlot
import com.dmballesteros.dmbhandy.data.printer.AmsStatus
import com.dmballesteros.dmbhandy.data.printer.AmsUnit
import com.dmballesteros.dmbhandy.data.printer.PrintCommand
import com.dmballesteros.dmbhandy.data.printer.PrinterModel
import com.dmballesteros.dmbhandy.data.printer.PrinterStatus
import com.dmballesteros.dmbhandy.data.profile.AccessCodeResult
import com.dmballesteros.dmbhandy.data.profile.PrinterProfile
import com.dmballesteros.dmbhandy.data.profile.PrinterProfileRepository
import com.dmballesteros.dmbhandy.data.profile.SaveResult
import com.dmballesteros.dmbhandy.ui.edit.EditPrinterViewModel
import com.dmballesteros.dmbhandy.ui.printer.ConnectionStatus
import com.dmballesteros.dmbhandy.ui.printer.PrintViewState
import com.dmballesteros.dmbhandy.ui.printer.PrinterUiState
import com.dmballesteros.dmbhandy.ui.printer.ProblemKind
import com.dmballesteros.dmbhandy.ui.theme.DMBHandyTheme
import com.dmballesteros.dmbhandy.ui.workshop.AddActions
import com.dmballesteros.dmbhandy.ui.workshop.EditActions
import com.dmballesteros.dmbhandy.ui.workshop.PrinterActions
import com.dmballesteros.dmbhandy.ui.workshop.PrinterPage
import com.dmballesteros.dmbhandy.ui.workshop.Workshop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The Workshop with the pretend printers of the design, to compare them and to measure speed. It never contacts a
 * printer, and uses a Benchy that is part of the debug build.
 *
 * To start close to a printer: adb shell am start -S -n <package>/.workshoptest.SceneTestActivity --el near 1
 */
class SceneTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val near = intent.getLongExtra("near", 0).takeIf { it > 0 }
        setContent { DMBHandyTheme(darkTheme = true) { RoomTest(near) } }
    }

    @Composable
    private fun RoomTest(near: Long?) {
        var print by remember { mutableStateOf<PrintViewState>(PrintViewState.Loading("Reading the G-code")) }
        var places by remember { mutableStateOf(mapOf(1L to 0, 2L to 1, 3L to 3)) }
        val frames = remember { FrameTimes() }
        LaunchedEffect(Unit) {
            print = withContext(Dispatchers.Default) {
                val file = File(cacheDir, "benchy.gcode.3mf")
                assets.open(file.name).use { from -> file.outputStream().use(from::copyTo) }
                val start = System.nanoTime()
                val shape = checkNotNull(readPrintFile(file))
                val read = System.nanoTime()
                val mesh = checkNotNull(buildPrintMesh(shape))
                val built = System.nanoTime()
                Log.i("SceneTest", "Read in ${(read - start) / 1_000_000} ms, mesh in ${(built - read) / 1_000_000} ms, ${mesh.indices.size / 3} triangles")
                PrintViewState.Ready(shape, mesh)
            }
        }
        val store = remember { PretendStore() }
        val form = remember { EditPrinterViewModel(store) }
        val state by form.state.collectAsState()
        val editor = remember { EditPrinterViewModel(store) }
        val editState by editor.state.collectAsState()
        val scope = rememberCoroutineScope()
        var states by remember { mutableStateOf(mapOf(1L to "RUNNING", 2L to "RUNNING")) }
        var lights by remember { mutableStateOf(mapOf(1L to true, 2L to false)) }
        val samples = samplePrinters(print, lights, states).associateBy { it.id }
        val pages = store.profiles.collectAsState().value.map {
            val page = samples[it.id] ?: PrinterPage(it.id, it.name, PrinterModel.fromSerial(it.serial), PrinterUiState(status = ConnectionStatus.Connecting))
            page.copy(name = it.name, host = it.host, serial = it.serial)
        }
        Workshop(
            pages, places, onSavePlaces = { places = it }, form = state,
            addActions = remember { AddActions(form::reset, form::onFieldChange, form::next, form::back) }, editForm = editState,
            editActions = remember { EditActions(editor::edit, editor::onFieldChange, editor::save, editor::reset) { scope.launch { store.delete(it) } } },
            // The pretend P1S does what it is told, and the A1 never answers.
            actionsFor = { id ->
                PrinterActions(control = { command ->
                    delay(if (id == 1L) 1500 else 15_000)
                    if (id == 1L) states += id to when (command) {
                        PrintCommand.Pause -> "PAUSE"
                        PrintCommand.Resume -> "RUNNING"
                        PrintCommand.Stop -> "FAILED"
                    }
                    id == 1L
                }, switchLight = { isOn ->
                    delay(if (id == 1L) 800 else 5000)
                    if (id == 1L) lights += id to isOn
                    id == 1L
                })
            },
            startAt = near, onFrame = frames::add,
        )
    }
}

/** Keeps changes only while this screen is open, and forgets their access code right away. */
private class PretendStore : PrinterProfileRepository {
    override val profiles = MutableStateFlow(
        listOf(
            PrinterProfile(1, "P1S Home", "192.168.1.50", "01P00A000000001"),
            PrinterProfile(2, "Office A1", "192.168.1.51", "03900A000000002"),
            PrinterProfile(3, "Garage P1S", "192.168.1.52", "01P00A000000003"),
        ),
    )

    override suspend fun get(id: Long) = profiles.value.find { it.id == id }
    override suspend fun add(name: String, host: String, serial: String, accessCode: String): SaveResult {
        profiles.value += PrinterProfile(100L + profiles.value.size, name, host, serial)
        return SaveResult.Saved
    }
    override suspend fun update(profile: PrinterProfile, newAccessCode: String?): SaveResult {
        profiles.value = profiles.value.map { if (it.id == profile.id) profile else it }
        return SaveResult.Saved
    }
    override suspend fun delete(id: Long) {
        profiles.value = profiles.value.filter { it.id != id }
    }
    override suspend fun accessCode(id: Long) = AccessCodeResult.MustReenter
}

private fun samplePrinters(print: PrintViewState, lights: Map<Long, Boolean>, states: Map<Long, String>): List<PrinterPage> {
    fun printing(vararg spools: Pair<String, String>, trayNow: Int, unit: AmsUnit, id: Long) = PrinterUiState(
        status = ConnectionStatus.Connected,
        printer = PrinterStatus(
            nozzleTemp = 220.0, bedTemp = 60.0, progress = 58, remainingMinutes = 95, layer = 120, totalLayers = 240, printState = states[id],
            gcodeFile = "Benchy.gcode.3mf", printName = "Benchy", nozzleTarget = 220.0, bedTarget = 60.0, isLightOn = lights[id],
            ams = AmsStatus(listOf(unit.copy(slots = spools.mapIndexed { i, (type, color) -> AmsSlot(i, type, color) })), trayNow),
        ),
    )
    return listOf(
        PrinterPage(
            1, "P1S Home", PrinterModel.P1S,
            printing("ABS-S" to "FFFFFFFF", "ABS" to "000000FF", "PLA" to "6F5034FF", "PLA" to "F5547CFF", trayNow = 3, unit = AmsUnit(0, 5, 45.8), id = 1), print,
        ),
        PrinterPage(
            2, "Office A1", PrinterModel.A1,
            printing("PLA" to "F1F3F4FF", "PLA" to "3FB8A0FF", "PLA" to "5A78D6FF", "PLA" to "FFB23EFF", trayNow = 1, unit = AmsUnit(0), id = 2), print,
        ),
        PrinterPage(3, "Garage P1S", PrinterModel.P1S, PrinterUiState(status = ConnectionStatus.Connecting, problem = "Can't reach the printer.", problemKind = ProblemKind.Unreachable)),
    )
}

/** Time between pictures, summed up every second. Longer gaps mean the scene had nothing new to draw. */
private class FrameTimes {
    private var last = 0L
    private val gaps = mutableListOf<Float>()

    fun add(time: Long) {
        val gap = (time - last) / 1e6f
        last = time
        if (gap <= 0 || gap > 500) return
        gaps += gap
        if (gaps.sum() < 1000) return
        val sorted = gaps.sorted()
        val summary = "%.0f pictures a second, typical %.1f ms, slowest %.0f ms"
            .format(1000 / gaps.average(), sorted[sorted.size / 2], sorted.last())
        Log.i("SceneTest", summary)
        gaps.clear()
    }
}
