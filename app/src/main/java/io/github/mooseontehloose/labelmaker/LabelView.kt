package io.github.mooseontehloose.labelmaker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.mooseontehloose.labelmaker.model.Box
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.Element
import io.github.mooseontehloose.labelmaker.render.LabelPainter
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shows the first label of a design, and lets you arrange it: tap an
 * element to select it, drag it to move it, drag its corner handle to
 * resize it, and tap it again to edit it.
 */
class LabelView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var design: Design = Design()
        set(value) {
            field = value
            if (selectedId != null && value.elements.none { it.id == selectedId }) selectedId = null
            invalidate()
        }

    var selectedId: String? = null
        set(value) {
            field = value
            onSelect(value)
            invalidate()
        }

    /** The selection changed. */
    var onSelect: (String?) -> Unit = {}

    /** An element was moved or resized (called once, when the finger lifts). */
    var onChange: (Design) -> Unit = {}

    /** The selected element was tapped again. */
    var onEdit: (Element) -> Unit = {}

    /** Problems drawing the label, such as a barcode that doesn't fit. */
    var problems: List<LabelPainter.Problem> = emptyList()
        private set

    private val density = resources.displayMetrics.density
    private val margin = 12 * density
    private val handleRadius = 9 * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val labelPaint = Paint().apply { color = Color.WHITE }
    private val shadowPaint = Paint().apply { color = 0x22000000 }
    private val selectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT; style = Paint.Style.STROKE; strokeWidth = 2 * density
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55888888; style = Paint.Style.STROKE; strokeWidth = density
        pathEffect = DashPathEffect(floatArrayOf(4 * density, 3 * density), 0f)
    }
    private val problemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC62828.toInt(); style = Paint.Style.STROKE; strokeWidth = 2 * density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }

    /** Screen pixels per mil, and where the label's top-left corner is. */
    private var scale = 1f
    private var left = 0f
    private var top = 0f

    private fun layoutLabel() {
        val size = design.canvas
        scale = min((width - 2 * margin) / size.widthMils, (height - 2 * margin) / size.heightMils)
        left = (width - size.widthMils * scale) / 2
        top = (height - size.heightMils * scale) / 2
    }

    override fun onDraw(canvas: Canvas) {
        layoutLabel()
        val w = design.canvas.widthMils * scale
        val h = design.canvas.heightMils * scale
        canvas.drawRect(left + 2 * density, top + 3 * density, left + w + 2 * density, top + h + 3 * density, shadowPaint)
        canvas.drawRect(left, top, left + w, top + h, labelPaint)
        canvas.save()
        canvas.translate(left, top)
        canvas.clipRect(0f, 0f, w, h)
        problems = LabelPainter.draw(canvas, design, 0, scale)
        canvas.restore()

        val bad = problems.map { it.elementId }.toSet()
        for (e in design.elements) {
            val r = screenRect(e.box)
            val paint = when {
                e.id == selectedId -> selectPaint
                e.id in bad -> problemPaint
                else -> outlinePaint
            }
            canvas.drawRect(r[0], r[1], r[2], r[3], paint)
            if (e.id == selectedId) canvas.drawCircle(r[2], r[3], handleRadius, handlePaint)
        }
    }

    private fun screenRect(b: Box) = floatArrayOf(left + b.x * scale, top + b.y * scale, left + b.right * scale, top + b.bottom * scale)

    // ---- Touch ----

    private enum class Mode { NONE, MOVE, RESIZE }

    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var startBox: Box? = null
    private var dragged = false
    private var wasSelected = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; dragged = false
                val selected = design.elements.firstOrNull { it.id == selectedId }
                val corner = selected?.let { screenRect(it.box) }
                mode = if (corner != null && hypot(event.x - corner[2], event.y - corner[3]) < handleRadius * 2.5f) {
                    Mode.RESIZE
                } else {
                    val mx = (event.x - left) / scale
                    val my = (event.y - top) / scale
                    // The topmost element under the finger; the selected one wins ties.
                    val hit = design.elements.lastOrNull { it.id == selectedId && it.box.contains(mx, my) }
                        ?: design.elements.lastOrNull { it.box.contains(mx, my) }
                    wasSelected = hit != null && hit.id == selectedId
                    if (hit == null) {
                        selectedId = null
                        Mode.NONE
                    } else {
                        if (hit.id != selectedId) selectedId = hit.id
                        Mode.MOVE
                    }
                }
                startBox = design.elements.firstOrNull { it.id == selectedId }?.box
                parent?.requestDisallowInterceptTouchEvent(mode != Mode.NONE)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val box = startBox ?: return true
                if (!dragged && hypot(event.x - downX, event.y - downY) < touchSlop) return true
                dragged = true
                val dx = snap((event.x - downX) / scale)
                val dy = snap((event.y - downY) / scale)
                val size = design.canvas
                val moved = when (mode) {
                    Mode.MOVE -> Box(
                        (box.x + dx).coerceIn(0, max(0, size.widthMils - box.w)),
                        (box.y + dy).coerceIn(0, max(0, size.heightMils - box.h)),
                        box.w, box.h,
                    )
                    Mode.RESIZE -> Box(
                        box.x, box.y,
                        (box.w + dx).coerceIn(MIN_SIZE, size.widthMils - box.x),
                        (box.h + dy).coerceIn(MIN_SIZE, size.heightMils - box.y),
                    )
                    Mode.NONE -> return true
                }
                val e = design.elements.first { it.id == selectedId }
                design = design.replace(e.moved(moved))
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragged) {
                    onChange(design)
                } else if (mode == Mode.MOVE && wasSelected) {
                    design.elements.firstOrNull { it.id == selectedId }?.let(onEdit)
                    performClick()
                }
                mode = Mode.NONE
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragged) onChange(design)
                mode = Mode.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    /** Moves go in steps of 1/40 inch, so things line up easily. */
    private fun snap(mils: Float): Int = (mils / SNAP).roundToInt() * SNAP

    companion object {
        const val SNAP = 25
        const val MIN_SIZE = Design.MIN_ELEMENT
        const val ACCENT = 0xFF1F4FD1.toInt()

    }
}
