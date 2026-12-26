package com.dmballesteros.dmbhandy.ui.workshop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.dmballesteros.dmbhandy.data.gcode.PrintMesh
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager.PrimitiveType
import com.google.android.filament.VertexBuffer
import com.google.android.filament.VertexBuffer.AttributeType
import com.google.android.filament.VertexBuffer.VertexAttribute
import io.github.sceneview.RenderQuality
import io.github.sceneview.SceneScope
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.createDefaultCameraManipulator
import io.github.sceneview.createEnvironment
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Scale
import io.github.sceneview.math.Size
import io.github.sceneview.node.MeshNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.safeDestroyIndexBuffer
import io.github.sceneview.safeDestroyVertexBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.min
import kotlin.math.sqrt

// The scene is in mm, made 100 times smaller. Lights and shadows are tuned for scenes a few units big.
private const val SCALE = 0.01f

// The outside of a P1S, rounded to 10 mm
private const val WIDTH = 390f
private const val HEIGHT = 460f
private const val DEPTH = 390f
private const val WALL = 14f

private const val BED_SIZE = 256f
private const val NOZZLE_HEIGHT = 355f

// Most prints are small compared to the printer, so we show them larger, up to three times.
private const val LARGEST_ZOOM = 3f
private const val ROOM_ON_BED = 200f
private const val ROOM_BELOW_NOZZLE = 230f

/**
 * A P1S in 3D with the print inside, which you can turn with a finger and pinch to zoom.
 *
 * [nozzlePart] is how far the nozzle is round the current layer, from 0 to 1. It's read inside the scene, so
 * moving the nozzle doesn't rebuild the rest.
 */
@Composable
fun PrinterScene(
    print: PrintMesh?,
    layers: Int,
    printColor: Color,
    nozzlePart: () -> Float,
    modifier: Modifier = Modifier,
    // On a Galaxy A23 this gives 60 pictures a second. The Default quality gives 15.
    quality: RenderQuality = RenderQuality.Performance,
    surfaceType: SurfaceType = SurfaceType.Surface,
    onFrame: ((Long) -> Unit)? = null,
) {
    val engine = rememberEngine()
    val materialLoader = rememberMaterialLoader(engine)
    val environmentLoader = rememberEnvironmentLoader(engine)
    val target = Position(0f, 2.2f, 0f)
    val eye = Position(-4.2f, 6f, 15f)
    SceneView(
        modifier = modifier,
        surfaceType = surfaceType,
        engine = engine,
        materialLoader = materialLoader,
        environmentLoader = environmentLoader,
        environment = rememberEnvironment(environmentLoader) {
            createEnvironment(environmentLoader).apply { skybox?.setColor(0.012f, 0.014f, 0.017f, 1f) }
        },
        // From the front, a bit from the left, so it shines in through the door
        mainLightNode = rememberMainLightNode(engine) { lightDirection = Position(0.35f, -0.75f, -0.8f) },
        cameraNode = rememberCameraNode(engine) {
            position = eye
            lookAt(target)
        },
        cameraManipulator = rememberCameraManipulator(orbitRadius = 1f, targetPosition = target) {
            createDefaultCameraManipulator(eyePosition = eye, targetPosition = target)
        },
        autoCenterContent = false,
        renderQuality = quality,
        onFrame = onFrame,
    ) {
        val materials = remember(materialLoader) { PrinterMaterials(materialLoader) }
        Cabinet(materials)

        val zoom = if (print == null) 1f else zoomFor(print)
        val printed = (print?.printedHeight(layers) ?: 0f) * zoom
        // On a P1S the nozzle stays at the same height and the bed goes down.
        val bed = NOZZLE_HEIGHT - 4f - printed
        Block(BED_SIZE, 8f, BED_SIZE, 0f, bed - 4f, 0f, materials.bed)
        if (print != null) {
            val plastic = remember(materialLoader) { materialLoader.createColorInstance(printColor, 0f, 0.45f, 0.5f) }
            Print(print, layers, plastic, Position(0f, bed * SCALE, 0f), zoom * SCALE)
        }
        Tool(materials, print, layers, zoom, nozzlePart)
    }
}

private fun zoomFor(print: PrintMesh) = min(
    LARGEST_ZOOM,
    min(ROOM_ON_BED / maxOf(print.width, print.depth, 1f), ROOM_BELOW_NOZZLE / print.height.coerceAtLeast(1f)),
)

private class PrinterMaterials(loader: MaterialLoader) {
    val frame = loader.createColorInstance(Color(0xFF3A4249), 0f, 0.6f, 0.5f)
    val inside = loader.createColorInstance(Color(0xFF6B757E), 0f, 0.8f, 0.4f)
    val bed = loader.createColorInstance(Color(0xFF2A2E32), 0f, 0.7f, 0.4f)
    val rod = loader.createColorInstance(Color(0xFFC3CBD1), 1f, 0.35f, 0.5f)
    val tool = loader.createColorInstance(Color(0xFFE8ECEF), 0f, 0.5f, 0.5f)
    val brass = loader.createColorInstance(Color(0xFFD9A441), 1f, 0.35f, 0.5f)
    val screen = loader.createUnlitColorInstance(Color(0xFFFFB23E))
    val glass = loader.createColorInstance(Color(0x1FBFD3E0), 0f, 0.1f, 0.5f)
}

@Composable
private fun SceneScope.Cabinet(materials: PrinterMaterials) {
    val side = (WIDTH - WALL) / 2
    val front = (DEPTH - WALL) / 2
    Block(WIDTH, 50f, DEPTH, 0f, 25f, 0f, materials.frame)
    Block(WALL, HEIGHT, DEPTH, -side, HEIGHT / 2, 0f, materials.frame)
    Block(WALL, HEIGHT, DEPTH, side, HEIGHT / 2, 0f, materials.frame)
    Block(WIDTH - 2 * WALL, HEIGHT, WALL, 0f, HEIGHT / 2, -front, materials.inside)
    // The front has a bar above and beside the glass door, with the screen on the left.
    Block(WIDTH - 2 * WALL, 60f, WALL, 0f, HEIGHT - 30f, front, materials.frame)
    Block(80f, 34f, 4f, -125f, HEIGHT - 30f, DEPTH / 2, materials.screen)
    Glass(WIDTH - 2 * WALL, HEIGHT - 110f, 4f, 0f, HEIGHT / 2 - 5f, front, materials.glass)
    Glass(WIDTH, 4f, DEPTH, 0f, HEIGHT + 2f, 0f, materials.glass)
}

/** The part that prints. It moves over the layer, along two rods. */
@Composable
private fun SceneScope.Tool(
    materials: PrinterMaterials,
    print: PrintMesh?,
    layers: Int,
    zoom: Float,
    nozzlePart: () -> Float,
) {
    val (x, z) = print?.nozzleAt(layers, nozzlePart()) ?: (0f to 0f)
    Block(WIDTH - 2 * WALL, 8f, 8f, 0f, NOZZLE_HEIGHT + 34f, z * zoom - 12f, materials.rod)
    Block(WIDTH - 2 * WALL, 8f, 8f, 0f, NOZZLE_HEIGHT + 34f, z * zoom + 12f, materials.rod)
    Block(44f, 60f, 46f, x * zoom, NOZZLE_HEIGHT + 40f, z * zoom, materials.tool)
    Block(8f, 14f, 8f, x * zoom, NOZZLE_HEIGHT + 4f, z * zoom, materials.brass)
}

/** A box, with its size and middle in mm. */
@Composable
private fun SceneScope.Block(
    width: Float, height: Float, depth: Float, x: Float, y: Float, z: Float, material: MaterialInstance,
) = CubeNode(
    size = Size(width * SCALE, height * SCALE, depth * SCALE),
    materialInstance = material,
    position = Position(x * SCALE, y * SCALE, z * SCALE),
)

/** Like [Block], but light goes through without leaving a shadow. */
@Composable
private fun SceneScope.Glass(
    width: Float, height: Float, depth: Float, x: Float, y: Float, z: Float, material: MaterialInstance,
) = CubeNode(
    size = Size(width * SCALE, height * SCALE, depth * SCALE),
    materialInstance = material,
    position = Position(x * SCALE, y * SCALE, z * SCALE),
    apply = {
        isShadowCaster = false
        isShadowReceiver = false
    },
)

@Composable
private fun SceneScope.Print(
    print: PrintMesh, layers: Int, material: MaterialInstance, position: Position, scale: Float,
) {
    val buffers = remember(engine, print) { PrintBuffers(engine, print) }
    DisposableEffect(buffers) { onDispose { buffers.destroy() } }
    // Filament can't draw nothing, so an empty bed has to hide the print instead.
    val count = print.indexCount(layers)
    val holder = remember(buffers) { arrayOfNulls<MeshNode>(1) }
    MeshNode(
        primitiveType = PrimitiveType.TRIANGLES,
        vertexBuffer = buffers.vertices,
        indexBuffer = buffers.indices,
        boundingBox = buffers.box,
        materialInstance = material,
        apply = { holder[0] = this },
    )
    SideEffect {
        holder[0]?.let {
            it.position = position
            it.scale = Scale(scale)
            it.isVisible = count > 0
            if (count > 0) it.setGeometryAt(0, PrimitiveType.TRIANGLES, buffers.vertices, buffers.indices, 0, count)
        }
    }
}

/** The mesh in the graphics chip's memory. It isn't cleaned up by itself, so [destroy] has to be called. */
private class PrintBuffers(private val engine: Engine, print: PrintMesh) {
    val vertices: VertexBuffer = VertexBuffer.Builder()
        .vertexCount(print.positions.size / 3)
        .bufferCount(2)
        .attribute(VertexAttribute.POSITION, 0, AttributeType.FLOAT3)
        .attribute(VertexAttribute.TANGENTS, 1, AttributeType.FLOAT4, 0, 16)
        // The material asks for picture coordinates but we have no picture, so any numbers will do.
        .attribute(VertexAttribute.UV0, 1, AttributeType.FLOAT2, 0, 16)
        .build(engine)
        .apply {
            setBufferAt(engine, 0, FloatBuffer.wrap(print.positions))
            setBufferAt(engine, 1, FloatBuffer.wrap(rotationsTo(print.normals)))
        }

    val indices: IndexBuffer = IndexBuffer.Builder()
        .indexCount(print.indices.size)
        .bufferType(IndexBuffer.Builder.IndexType.UINT)
        .build(engine)
        .apply { setBuffer(engine, IntBuffer.wrap(print.indices)) }

    val box = Box(
        0f, print.height / 2, 0f,
        print.width / 2, print.height / 2, print.depth / 2,
    )

    fun destroy() {
        engine.safeDestroyVertexBuffer(vertices)
        engine.safeDestroyIndexBuffer(indices)
    }
}

/**
 * Filament wants each direction as the rotation that turns the z axis into it, written as four numbers (a
 * quaternion). For a direction (x, y, z) that is (-y, x, 0, 1 + z), made one long.
 */
internal fun rotationsTo(normals: FloatArray): FloatArray {
    val result = FloatArray(normals.size / 3 * 4)
    for (i in 0 until normals.size / 3) {
        val x = normals[i * 3]
        val y = normals[i * 3 + 1]
        val w = 1 + normals[i * 3 + 2]
        val length = sqrt(x * x + y * y + w * w)
        if (length < 1e-4f) {
            // Straight back: half a turn around the x axis
            result[i * 4] = 1f
        } else {
            result[i * 4] = -y / length
            result[i * 4 + 1] = x / length
            result[i * 4 + 3] = w / length
        }
    }
    return result
}
