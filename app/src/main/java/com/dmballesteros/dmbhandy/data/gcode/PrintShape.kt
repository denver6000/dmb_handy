package com.dmballesteros.dmbhandy.data.gcode

/** The form of a print, as one flat slice on top of the other. All sizes are in mm. */
class PrintShape(
    val layers: List<PrintLayer>,
    /** Where in the print the printer changes the percentage it reports. In printing order. */
    private val marks: List<ProgressMark> = emptyList(),
) {
    val filamentLength: Double get() = layers.lastOrNull()?.filamentUsed ?: 0.0

    /**
     * How much of the filament has been laid down, from 0 to 1.
     *
     * [layer] is the layer being printed, counted from 1. That alone only tells us which layer, so
     * [percent], as reported by the printer, finds the spot inside it. The percentage can't be used by
     * itself: it follows time, so it includes heating up, when nothing has been printed yet.
     */
    fun progressAt(layer: Int, percent: Int?): Float {
        if (layers.isEmpty() || filamentLength <= 0.0 || layer < 1) return 0f
        val index = minOf(layer, layers.size) - 1
        val start = if (index == 0) 0.0 else layers[index - 1].filamentUsed
        val end = layers[index].filamentUsed
        val reached = marks.lastOrNull { percent != null && it.percent <= percent }?.filamentUsed ?: start
        return (reached.coerceIn(start, end) / filamentLength).toFloat()
    }

    /** At most [count] layers, evenly spread, for drawing. Each becomes thicker to fill the gaps. */
    fun thinnedTo(count: Int): PrintShape {
        if (layers.size <= count) return this
        var bottom = layers.first().let { it.top - it.height }
        val kept = (1..count).map { step ->
            val layer = layers[step * layers.size / count - 1]
            PrintLayer(layer.top, layer.top - bottom, layer.outlines, layer.filamentUsed).also { bottom = layer.top }
        }
        return PrintShape(kept, marks)
    }
}

class PrintLayer(
    /** Height of its upper side above the bed. */
    val top: Float,
    val height: Float,
    /** Closed loops, each as x, y, x, y and so on. A loop inside another one is a hole. */
    val outlines: List<FloatArray>,
    /** Filament used from the start of the print to the end of this layer. */
    val filamentUsed: Double,
)

class ProgressMark(val percent: Int, val filamentUsed: Double)
