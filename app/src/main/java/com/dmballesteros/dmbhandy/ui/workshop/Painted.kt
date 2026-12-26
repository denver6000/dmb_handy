package com.dmballesteros.dmbhandy.ui.workshop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.dmballesteros.dmbhandy.data.gcode.DARK_LAYER
import com.dmballesteros.dmbhandy.data.gcode.LIGHT_STEPS
import com.dmballesteros.dmbhandy.data.gcode.PrintMesh
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager.PrimitiveType
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.android.filament.VertexBuffer.AttributeType
import com.google.android.filament.VertexBuffer.VertexAttribute
import io.github.sceneview.SceneScope
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Direction
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Scale
import io.github.sceneview.math.Size
import io.github.sceneview.node.MeshNode
import io.github.sceneview.safeDestroyIndexBuffer
import io.github.sceneview.safeDestroyTexture
import io.github.sceneview.safeDestroyVertexBuffer
import kotlinx.coroutines.flow.Flow
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

// The engine's own numbers are 10 times smaller than our cm, and have y pointing up and z towards the viewer.
internal const val UNIT = 0.1f
internal fun Point3.inEngine() = Position(x * UNIT, z * UNIT, y * UNIT)

/**
 * The values of [read], each time one changes. [read] itself changes too, such as when another printer comes into focus,
 * and a running effect would keep using the first one. So this always calls the newest.
 */
@Composable
internal fun <T> following(read: () -> T): Flow<T> {
    val newest by rememberUpdatedState(read)
    return remember { snapshotFlow { newest() } }
}

/** What the room fades to around the printer that you are looking at. */
private val DIMMED = rgb(0x101417)

private fun dimmed(color: Int, dim: Float) = if (dim == 0f) color else color.mixedWith(DIMMED, dim)

/** The order of drawing: see-through things go over solid ones. */
private const val SOLID = 2
private const val GLASS = 5
private const val OUTLINE = 6

/**
 * Up to 32 colours as a picture of 32 by 1, one per pixel. Repainting that changes the colour of a whole shape.
 */
private class Palette(private val engine: Engine, loader: MaterialLoader, colors: List<Int>, isGlass: Boolean) {
    private val width = generateSequence(32) { it * 2 }.first { it >= colors.size }
    private val texture: Texture = Texture.Builder().width(width).height(1).levels(1)
        .sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.SRGB8_A8).build(engine)
    val material: MaterialInstance = loader.createImageInstance(
        texture, TextureSampler(TextureSampler.MinFilter.NEAREST, TextureSampler.MagFilter.NEAREST, TextureSampler.WrapMode.CLAMP_TO_EDGE),
    ).apply {
        setCullingMode(Material.CullingMode.NONE)
        setDepthWrite(!isGlass)
    }
    private var painted: List<Int>? = null

    fun u(number: Int) = (number + 0.5f) / width

    fun paint(colors: List<Int>, dim: Float) = paint(colors.map { dimmed(it, dim) })

    fun paint(wanted: List<Int>) {
        if (wanted == painted) return
        painted = wanted
        val pixels = ByteBuffer.allocateDirect(width * 4)
        for (color in wanted) for (byte in premultiplied(color)) pixels.put(byte)
        pixels.rewind()
        texture.setImage(engine, 0, Texture.PixelBufferDescriptor(pixels, Texture.Format.RGBA, Texture.Type.UBYTE))
    }

    fun destroy(loader: MaterialLoader) {
        loader.destroyMaterialInstance(material)
        engine.safeDestroyTexture(texture)
    }
}

private const val LAMP_PIXELS = 64

/**
 * Warm light on the wall, brightest in the middle. The engine mixes see-through colours as real light, which makes a
 * faint glow almost disappear on a dark wall. So this is the wall itself again, already in the mixed colours.
 */
@Composable
internal fun SceneScope.LampLight(dim: () -> Float) {
    val texture = remember {
        Texture.Builder().width(LAMP_PIXELS).height(LAMP_PIXELS).levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.SRGB8_A8).build(engine)
    }
    val material = remember(texture) { materialLoader.createImageInstance(texture) }
    val dims = following(dim)
    LaunchedEffect(texture) {
        val lit = List(LAMP_PIXELS * LAMP_PIXELS) { i ->
            fun fromMiddle(pixel: Int) = (pixel + 0.5f) / LAMP_PIXELS * 2 - 1
            val distance = hypot(fromMiddle(i % LAMP_PIXELS), fromMiddle(i / LAMP_PIXELS)).coerceAtMost(1f)
            WALL.mixedWith(rgb(0xFFD696), 0.2f * (1 - distance))
        }
        dims.collect { amount ->
            val pixels = ByteBuffer.allocateDirect(lit.size * 4)
            for (color in lit) for (byte in premultiplied(color.mixedWith(DIMMED, amount))) pixels.put(byte)
            pixels.rewind()
            texture.setImage(engine, 0, Texture.PixelBufferDescriptor(pixels, Texture.Format.RGBA, Texture.Type.UBYTE))
        }
    }
    DisposableEffect(texture) { onDispose { engine.safeDestroyTexture(texture) } }
    PlaneNode(
        size = Size(400 * UNIT, 400 * UNIT), normal = Direction(0f, 0f, 1f), materialInstance = material,
        // Between the wall and its holes. It has to be drawn after the wall, which would cover it otherwise.
        position = Point3(0f, 0.1f, 150f).inEngine(),
        apply = { setPriority(SOLID + 1) },
    )
}

/** The engine wants the colour already multiplied by its alpha, in real light instead of in screen values. */
private fun premultiplied(color: Int): ByteArray {
    val alpha = (color ushr 24) / 255f
    fun channel(shift: Int) = ((color shr shift and 0xFF) * alpha.pow(1 / 2.2f)).roundToInt().toByte()
    return byteArrayOf(channel(16), channel(8), channel(0), (color ushr 24).toByte())
}

private class Buffers(
    private val engine: Engine, positions: FloatArray, us: FloatArray, indices: IntArray, val box: Box,
) {
    val vertices: VertexBuffer = VertexBuffer.Builder()
        .vertexCount(us.size)
        .bufferCount(2)
        .attribute(VertexAttribute.POSITION, 0, AttributeType.FLOAT3)
        .attribute(VertexAttribute.UV0, 1, AttributeType.FLOAT2)
        .build(engine)
        .apply {
            setBufferAt(engine, 0, FloatBuffer.wrap(positions))
            setBufferAt(engine, 1, FloatBuffer.wrap(FloatArray(us.size * 2) { if (it % 2 == 0) us[it / 2] else 0.5f }))
        }
    val indices: IndexBuffer = indexBuffer(engine, indices)

    fun destroy() {
        engine.safeDestroyVertexBuffer(vertices)
        engine.safeDestroyIndexBuffer(indices)
    }
}

private fun indexBuffer(engine: Engine, indices: IntArray) = IndexBuffer.Builder()
    .indexCount(indices.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
    .apply { setBuffer(engine, IntBuffer.wrap(indices)) }

/** Where something is, in cm, and how far it's turned round its left-to-right axle, in degrees. */
internal data class Place(val at: Point3, val turned: Float = 0f)

@Composable
internal fun SceneScope.Painted(shapes: Shapes, dim: () -> Float, place: () -> Place) {
    if (!shapes.solid.isEmpty) PaintedMesh(shapes.solid, SOLID, dim, place)
    if (!shapes.glass.isEmpty) PaintedMesh(shapes.glass, GLASS, dim, place)
}

/** Lit edges, from [strength] 0, which is invisible, to 1. Anything solid in front still covers them. */
@Composable
internal fun SceneScope.Outline(mesh: ColorMesh, strength: () -> Float, place: () -> Place) =
    PaintedMesh(mesh, OUTLINE, strength, place) { color, amount -> color.withAlpha(amount) }

private fun Int.withAlpha(alpha: Float) = rgb(this, alpha.coerceIn(0f, 1f))

@Composable
private fun SceneScope.PaintedMesh(
    mesh: ColorMesh, priority: Int, amount: () -> Float, place: () -> Place, colorAt: (color: Int, amount: Float) -> Int = ::dimmed,
) {
    val palette = remember(mesh) {
        Palette(engine, materialLoader, mesh.colors, isGlass = priority >= GLASS).apply { paint(mesh.colors.map { colorAt(it, amount()) }) }
    }
    val buffers = remember(mesh) {
        val corners = mesh.positions.map { it.inEngine() }
        Buffers(
            engine, FloatArray(corners.size * 3) { corners[it / 3][it % 3] }, FloatArray(corners.size) { palette.u(mesh.colorNumbers[it]) },
            mesh.indices.toIntArray(), boxAround(corners),
        )
    }
    val holder = remember(mesh) { arrayOfNulls<MeshNode>(1) }
    // This comes before the node, so it's cleaned up after it.
    DisposableEffect(mesh) {
        onDispose {
            buffers.destroy()
            palette.destroy(materialLoader)
        }
    }
    MeshNode(
        PrimitiveType.TRIANGLES, buffers.vertices, buffers.indices, buffers.box, palette.material,
        apply = { setUp(priority); moveTo(place()); holder[0] = this },
    )
    val places = following(place)
    val amounts = following(amount)
    LaunchedEffect(mesh) { places.collect { holder[0]?.moveTo(it) } }
    LaunchedEffect(mesh) { amounts.collect { now -> palette.paint(mesh.colors.map { colorAt(it, now) }) } }
}

private fun MeshNode.setUp(priority: Int) {
    isShadowCaster = false
    isShadowReceiver = false
    setPriority(priority)
}

private fun MeshNode.moveTo(place: Place) {
    position = place.at.inEngine()
    if (place.turned != 0f) rotation = Rotation(x = -place.turned)
}

private fun boxAround(corners: List<Position>): Box {
    fun middle(axis: Int) = (corners.minOf { it[axis] } + corners.maxOf { it[axis] }) / 2
    fun half(axis: Int) = (corners.maxOf { it[axis] } - corners.minOf { it[axis] }) / 2 + 0.01f
    return Box(middle(0), middle(1), middle(2), half(0), half(1), half(2))
}

/** The printed part, [zoom] times its real size, with thin outlines of what is still to come. */
@Composable
internal fun SceneScope.Print(
    print: PrintMesh, layers: Int, color: Int, isLit: Boolean, hasGuides: Boolean, zoom: Float, dim: () -> Float, place: () -> Place,
) {
    val colors = remember(color, isLit) { printColors(color, if (isLit) 1f else 0.55f) }
    val palette = remember(print) { Palette(engine, materialLoader, colors, isGlass = false) }
    val guidePalette = remember(print) { Palette(engine, materialLoader, listOf(GUIDE), isGlass = true).apply { paint(listOf(GUIDE), 0f) } }
    val buffers = remember(print) {
        Buffers(
            engine, print.positions, FloatArray(print.tones.size) { palette.u(print.tones[it].toInt()) }, print.indices,
            Box(0f, print.height / 2, 0f, print.width / 2 + 1, print.height / 2 + 1, print.depth / 2 + 1),
        )
    }
    val guideIndices = remember(print) { indexBuffer(engine, print.guides.takeIf { it.isNotEmpty() } ?: intArrayOf(0, 0)) }
    val nodes = remember(print) { arrayOfNulls<MeshNode>(3) }
    DisposableEffect(print) {
        onDispose {
            buffers.destroy()
            engine.safeDestroyIndexBuffer(guideIndices)
            palette.destroy(materialLoader)
            guidePalette.destroy(materialLoader)
        }
    }
    // The newest layer is lighter. It's the same shape again, painted with the last colour.
    val bright = remember(print) { Palette(engine, materialLoader, colors, isGlass = false) }
    DisposableEffect(print) { onDispose { bright.destroy(materialLoader) } }
    MeshNode(PrimitiveType.TRIANGLES, buffers.vertices, buffers.indices, buffers.box, palette.material, apply = { setUp(SOLID); nodes[0] = this })
    MeshNode(PrimitiveType.TRIANGLES, buffers.vertices, buffers.indices, buffers.box, bright.material, apply = { setUp(SOLID + 1); nodes[1] = this })
    MeshNode(PrimitiveType.LINES, buffers.vertices, guideIndices, buffers.box, guidePalette.material, apply = { setUp(GLASS); nodes[2] = this })
    // Filament can't draw nothing, so an empty bed has to hide the print instead.
    fun MeshNode.show(type: PrimitiveType, indices: IndexBuffer, from: Int, count: Int) {
        scale = Scale(zoom * UNIT / 10)
        isVisible = count > 0
        if (count > 0) setGeometryAt(0, type, buffers.vertices, indices, from, count)
    }
    SideEffect {
        nodes[0]?.show(PrimitiveType.TRIANGLES, buffers.indices, 0, print.indexCount(layers))
        val top = print.topRange(layers)
        nodes[1]?.show(PrimitiveType.TRIANGLES, buffers.indices, top.first.coerceAtLeast(0), if (top.isEmpty()) 0 else top.last + 1 - top.first)
        val guide = print.firstGuide(layers)
        nodes[2]?.show(PrimitiveType.LINES, guideIndices, guide, if (hasGuides) print.guides.size - guide else 0)
    }
    val places = following(place)
    val dims = following(dim)
    LaunchedEffect(print) {
        places.collect {
            nodes[0]?.position = it.at.inEngine()
            nodes[1]?.position = (it.at + Point3(0f, 0f, 0.02f)).inEngine()
            nodes[2]?.position = it.at.inEngine()
        }
    }
    LaunchedEffect(print, colors) {
        dims.collect {
            palette.paint(colors, it)
            bright.paint(List(colors.size) { colors.last() }, it)
        }
    }
}

private val GUIDE = rgb(0xECF2F6, 0.26f)

/** A colour for every tone of a [PrintMesh], and then the one for the newest layer. */
private fun printColors(color: Int, light: Float): List<Int> =
    listOf(1f, 0.92f).flatMapIndexed { row, layer ->
        check(row * DARK_LAYER == row * (LIGHT_STEPS + 1))
        List(LIGHT_STEPS + 1) { shade(color, (0.42f + 0.58f * it / LIGHT_STEPS) * layer * light) }
    } + shade(color, 0.86f * light) + shade(color, 1.02f * light)
