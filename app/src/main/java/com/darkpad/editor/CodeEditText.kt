package com.darkpad.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText

class CodeEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    var showLineNumbers: Boolean = true
        set(value) {
            field = value
            updatePaddingForGutter()
            invalidate()
        }

    var wordWrapEnabled: Boolean = true
        set(value) {
            field = value
            setHorizontallyScrolling(!value)
            invalidate()
        }

    private val gutterBgPaint = Paint()
    private val dividerPaint = Paint().apply { strokeWidth = 1.5f }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }

    private val density = resources.displayMetrics.density
    private var gutterWidthPx = (44 * density).toInt()
    private val textGapPx = (10 * density).toInt()
    private val baseLeftPadPx = (12 * density).toInt()

    var onSelectionChangedListener: ((Int, Int) -> Unit)? = null

    init {
        updatePaddingForGutter()
    }

    fun applyPalette(palette: ThemePalette) {
        setTextColor(palette.text)
        setHintTextColor(palette.mutedText)
        gutterBgPaint.color = palette.surface
        dividerPaint.color = palette.divider
        numberPaint.color = palette.mutedText
        invalidate()
    }

    fun setEditorFont(monospace: Boolean, sizeSp: Float) {
        typeface = if (monospace) Typeface.MONOSPACE else Typeface.SANS_SERIF
        textSize = sizeSp
        numberPaint.textSize = textSize * 0.82f
        updatePaddingForGutter()
        invalidate()
    }

    private fun updatePaddingForGutter() {
        val digits = (lineCount.coerceAtLeast(1)).toString().length.coerceAtLeast(3)
        val charW = numberPaint.measureText("0").coerceAtLeast(8 * density)
        gutterWidthPx = (digits * charW + 14 * density).toInt()
        val leftPad = if (showLineNumbers) gutterWidthPx + textGapPx else baseLeftPadPx
        setPadding(leftPad, paddingTop, paddingRight, paddingBottom)
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        if (showLineNumbers) {
            updatePaddingForGutter()
        }
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelectionChangedListener?.invoke(selStart, selEnd)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!showLineNumbers) return
        val textLayout = layout ?: return
        val chars = text ?: return

        val sx = scrollX.toFloat()
        val sy = scrollY.toFloat()
        val gWidth = gutterWidthPx.toFloat()

        // Draw pinned gutter over horizontally scrolled text
        canvas.drawRect(sx, sy, sx + gWidth, sy + height, gutterBgPaint)
        canvas.drawLine(sx + gWidth - 1f, sy, sx + gWidth - 1f, sy + height, dividerPaint)

        val firstLine = textLayout.getLineForVertical((scrollY - paddingTop).coerceAtLeast(0))
        val lastLine = textLayout.getLineForVertical((scrollY + height - paddingTop).coerceAtLeast(0))

        val startOffset = textLayout.getLineStart(firstLine).coerceAtMost(chars.length)
        var logicalLine = 1
        for (i in 0 until startOffset) {
            if (chars[i] == '\n') logicalLine++
        }

        val numX = sx + gWidth - (6 * density)
        for (line in firstLine..lastLine) {
            val lStart = textLayout.getLineStart(line)
            val isLogicalStart = line == 0 || (lStart > 0 && lStart <= chars.length && chars[lStart - 1] == '\n')
            if (isLogicalStart) {
                val baseline = textLayout.getLineBaseline(line) + paddingTop.toFloat()
                canvas.drawText(logicalLine.toString(), numX, baseline, numberPaint)
                logicalLine++
            }
        }
    }
}
