package com.liteboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView
import java.io.File
import kotlin.math.abs

enum class KeyboardPage { LETTERS, SYMBOLS_1, SYMBOLS_2, NUMPAD }
enum class ShiftState { OFF, ONCE, CAPS_LOCK }

interface KeyboardListener {
    fun onKeyChar(text: String)
    fun onBackspace()
    fun onDeleteWord()
    fun onEnter()
    fun onSpace()
    fun onCursorMove(delta: Int)
    fun onEmojiToggle()
    fun onFeedback()
}

class LiteKeyboardView(
    context: Context,
    private val prefs: Prefs,
    private val listener: KeyboardListener
) : View(context) {

    var palette: ThemePalette = ThemeRegistry.resolve(prefs)
        set(value) {
            field = value
            updateBgShader()
            updatePopupAppearance()
            invalidate()
        }

    var page: KeyboardPage = KeyboardPage.LETTERS
        set(value) {
            field = value
            dismissKeyPopup()
            requestLayout()
            rebuildKeyRects()
            invalidate()
        }

    var shiftState: ShiftState = ShiftState.OFF
        set(value) {
            field = value
            invalidate()
        }

    var enterLabel: String = ""
        set(value) {
            field = value
            invalidate()
        }

    private data class RenderedKey(val def: KeyDef, val rect: RectF)

    private val renderedKeys = mutableListOf<RenderedKey>()
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var pressedKey: RenderedKey? = null
    private var lastShiftTapTime = 0L

    private var loadedBgPath: String = ""
    private var bgBitmap: Bitmap? = null
    private val srcRect = Rect()
    private val dstRect = Rect()

    private val iconPath = Path()
    private val pillRect = RectF()
    private val locInWindow = IntArray(2)

    private val dp = resources.displayMetrics.density
    private val popupBgDrawable = GradientDrawable().apply {
        cornerRadius = 11f * dp
    }
    private val popupTextView = TextView(context).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        background = popupBgDrawable
        elevation = 8f * dp
    }
    private val keyPopupWindow = PopupWindow(popupTextView, 1, 1, false).apply {
        isTouchable = false
        isFocusable = false
        isClippingEnabled = false
        animationStyle = 0
    }

    private var touchDownX = 0f
    private var touchDownY = 0f
    private var spaceSwipeActive = false
    private var spaceSwipeAccum = 0f
    private var backspaceSwipeConsumed = false
    private var longPressTriggered = false

    private val handler = Handler(Looper.getMainLooper())

    private val repeatBackspaceRunnable = object : Runnable {
        override fun run() {
            if (pressedKey?.def?.action == KeyAction.BACKSPACE && !backspaceSwipeConsumed) {
                listener.onBackspace()
                listener.onFeedback()
                handler.postDelayed(this, 50L)
            }
        }
    }

    private val longPressRunnable = Runnable {
        val key = pressedKey ?: return@Runnable
        val alt = key.def.altChar
        if (alt != null && key.def.action == KeyAction.CHAR) {
            longPressTriggered = true
            dismissKeyPopup()
            listener.onKeyChar(alt)
            listener.onFeedback()
            pressedKey = null
            invalidate()
        } else if (key.def.action == KeyAction.BACKSPACE) {
            handler.post(repeatBackspaceRunnable)
        }
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accentGradPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * dp
    }
    private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.9f * dp
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = 9.5f * dp
    }

    init {
        updatePopupAppearance()
    }

    private fun updatePopupAppearance() {
        popupBgDrawable.setColor(palette.popupBg)
        popupBgDrawable.setStroke((1 * dp).toInt(), palette.keyBorder)
        popupTextView.setTextColor(palette.keyText)
    }

    private fun showKeyPopup(item: RenderedKey?) {
        if (!prefs.showKeyPopup || item == null || item.def.action != KeyAction.CHAR || page == KeyboardPage.NUMPAD || !isAttachedToWindow) {
            dismissKeyPopup()
            return
        }
        val keyScale = prefs.keyTextScalePercent / 100f
        popupTextView.text = resolveLabel(item.def)
        popupTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, 27f * dp * keyScale)

        val popW = (item.rect.width() * 1.42f).toInt().coerceAtLeast((44 * dp).toInt())
        val popH = (item.rect.height() * 1.24f).toInt().coerceAtLeast((54 * dp).toInt())

        getLocationInWindow(locInWindow)
        val x = (locInWindow[0] + item.rect.centerX() - popW / 2f)
            .toInt()
            .coerceIn(4, (width - popW - 4).coerceAtLeast(4))
        val y = (locInWindow[1] + item.rect.top - popH - 6f * dp).toInt()

        try {
            if (keyPopupWindow.isShowing) {
                keyPopupWindow.update(x, y, popW, popH)
            } else {
                keyPopupWindow.width = popW
                keyPopupWindow.height = popH
                keyPopupWindow.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
            }
        } catch (_: Exception) {
            dismissKeyPopup()
        }
    }

    fun dismissKeyPopup() {
        try {
            if (keyPopupWindow.isShowing) {
                keyPopupWindow.dismiss()
            }
        } catch (_: Exception) {
        }
    }

    override fun onDetachedFromWindow() {
        dismissKeyPopup()
        super.onDetachedFromWindow()
    }

    private fun currentRows(): List<List<KeyDef>> = when (page) {
        KeyboardPage.LETTERS -> KeyboardLayouts.lettersRows(prefs.showNumberRow, prefs.showEmojiKey)
        KeyboardPage.SYMBOLS_1 -> KeyboardLayouts.symbols1Rows
        KeyboardPage.SYMBOLS_2 -> KeyboardLayouts.symbols2Rows
        KeyboardPage.NUMPAD -> KeyboardLayouts.numpadRows
    }

    fun refreshLayout() {
        palette = ThemeRegistry.resolve(prefs)
        reloadBgBitmapIfNeeded()
        requestLayout()
        rebuildKeyRects()
        invalidate()
    }

    private fun reloadBgBitmapIfNeeded() {
        val path = prefs.bgImagePath
        if (path == loadedBgPath) return
        loadedBgPath = path
        bgBitmap?.recycle()
        bgBitmap = null
        if (path.isNotEmpty()) {
            val file = File(path)
            if (file.exists()) {
                bgBitmap = BitmapFactory.decodeFile(file.absolutePath)
            }
        }
    }

    private fun updateBgShader() {
        if (height > 0 && palette.background != palette.backgroundEnd) {
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                palette.background, palette.backgroundEnd,
                Shader.TileMode.CLAMP
            )
        } else {
            bgPaint.shader = null
            bgPaint.color = palette.background
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val rows = currentRows().size
        val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val baseRowDp = if (isLandscape) {
            when {
                page == KeyboardPage.NUMPAD -> 43f
                rows >= 5 -> 35f
                else -> 41f
            }
        } else {
            when {
                page == KeyboardPage.NUMPAD -> 52f
                rows >= 5 -> 42.5f
                else -> 50f
            }
        }
        val heightPct = if (isLandscape) prefs.landscapeHeightPercent else prefs.heightPercent
        val padExtraDp = if (isLandscape) 16f else 22f
        val scaledHeight = (rows * baseRowDp * dp * (heightPct / 100f) + padExtraDp * dp).toInt()
        setMeasuredDimension(width, scaledHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateBgShader()
        rebuildKeyRects()
    }

    private fun rebuildKeyRects() {
        renderedKeys.clear()
        if (width <= 0 || height <= 0) return

        val rows = currentRows()
        val padH = 5f * dp
        val padTop = 7f * dp
        val padBottom = 10f * dp
        val gapX = 5.5f * dp
        val gapY = 9f * dp

        val totalUsableW = width - padH * 2
        val boardW: Float
        val startX: Float
        when (prefs.oneHandMode) {
            OneHandMode.LEFT -> {
                boardW = totalUsableW * 0.84f
                startX = padH
            }
            OneHandMode.RIGHT -> {
                boardW = totalUsableW * 0.84f
                startX = width - padH - boardW
            }
            OneHandMode.OFF -> {
                boardW = totalUsableW
                startX = padH
            }
        }

        val hasSlimNumRow = (page == KeyboardPage.LETTERS && prefs.showNumberRow && rows.size == 5)
        val totalAvailH = height - padTop - padBottom - gapY * (rows.size - 1)
        val unitRowH = if (hasSlimNumRow) totalAvailH / 4.74f else totalAvailH / rows.size
        val numRowH = unitRowH * 0.74f
        val uniformW = (boardW - gapX * 9f) / 10f

        var curTop = padTop
        for (rIdx in rows.indices) {
            val row = rows[rIdx]
            val thisRowH = if (hasSlimNumRow && rIdx == 0) numRowH else unitRowH
            val top = curTop
            val bottom = top + thisRowH
            curTop = bottom + gapY

            if (page == KeyboardPage.NUMPAD) {
                val totalW = row.sumOf { it.weight.toDouble() }.toFloat()
                val availW = boardW - gapX * (row.size - 1)
                var curX = startX
                for (key in row) {
                    val kw = availW * (key.weight / totalW)
                    renderedKeys.add(RenderedKey(key, RectF(curX, top, curX + kw, bottom)))
                    curX += kw + gapX
                }
                continue
            }

            if (row.size == 10) {
                var curX = startX
                for (key in row) {
                    renderedKeys.add(RenderedKey(key, RectF(curX, top, curX + uniformW, bottom)))
                    curX += uniformW + gapX
                }
                continue
            }

            // Row 3 (SHIFT/Symbols + 7 center keys + BACKSPACE): stretch outer edge keys flush with Q and P
            if (row.size == 9 && (row.first().action == KeyAction.SHIFT ||
                    row.first().action == KeyAction.SWITCH_SYMBOLS ||
                    row.first().action == KeyAction.SWITCH_SYMBOLS_2)
            ) {
                val middleSpan = 7f * uniformW + 6f * gapX
                val middleStartX = startX + (boardW - middleSpan) / 2f
                val middleEndX = middleStartX + middleSpan

                renderedKeys.add(RenderedKey(row.first(), RectF(startX, top, middleStartX - gapX, bottom)))
                var curX = middleStartX
                for (i in 1..7) {
                    renderedKeys.add(RenderedKey(row[i], RectF(curX, top, curX + uniformW, bottom)))
                    curX += uniformW + gapX
                }
                renderedKeys.add(RenderedKey(row.last(), RectF(middleEndX + gapX, top, startX + boardW, bottom)))
                continue
            }

            // Row 2 (a..l, 9 letter keys): centered with exact same uniformW as q..p
            if (page == KeyboardPage.LETTERS && row.size == 9 && row.first().action == KeyAction.CHAR) {
                val rowSpan = 9f * uniformW + 8f * gapX
                var curX = startX + (boardW - rowSpan) / 2f
                for (key in row) {
                    renderedKeys.add(RenderedKey(key, RectF(curX, top, curX + uniformW, bottom)))
                    curX += uniformW + gapX
                }
                continue
            }

            val edgeW = uniformW * 1.48f
            val leftKey = row.first()
            val rightKey = row.last()
            renderedKeys.add(RenderedKey(leftKey, RectF(startX, top, startX + edgeW, bottom)))
            renderedKeys.add(RenderedKey(rightKey, RectF(startX + boardW - edgeW, top, startX + boardW, bottom)))

            val innerKeys = row.subList(1, row.size - 1)
            val spaceIdx = innerKeys.indexOfFirst { it.action == KeyAction.SPACE }
            val nonSpaceCount = innerKeys.size - 1
            val innerStartX = startX + edgeW + gapX
            val innerEndX = startX + boardW - edgeW - gapX
            val totalInnerGaps = (innerKeys.size - 1) * gapX
            val spaceW = (innerEndX - innerStartX - nonSpaceCount * uniformW - totalInnerGaps).coerceAtLeast(uniformW * 2f)

            var curX = innerStartX
            for (i in innerKeys.indices) {
                val kw = if (i == spaceIdx) spaceW else uniformW
                renderedKeys.add(RenderedKey(innerKeys[i], RectF(curX, top, curX + kw, bottom)))
                curX += kw + gapX
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val bmp = bgBitmap
        val hasPhoto = bmp != null && !bmp.isRecycled
        if (hasPhoto && bmp != null) {
            val vw = width.toFloat()
            val vh = height.toFloat()
            val bw = bmp.width.toFloat()
            val bh = bmp.height.toFloat()
            val scale = maxOf(vw / bw, vh / bh)
            val cropW = (vw / scale).toInt()
            val cropH = (vh / scale).toInt()
            val left = ((bmp.width - cropW) / 2).coerceAtLeast(0)
            val top = ((bmp.height - cropH) / 2).coerceAtLeast(0)
            srcRect.set(left, top, (left + cropW).coerceAtMost(bmp.width), (top + cropH).coerceAtMost(bmp.height))
            dstRect.set(0, 0, width, height)
            canvas.drawBitmap(bmp, srcRect, dstRect, null)

            val scrimAlpha = (prefs.bgDimPercent * 255 / 100).coerceIn(50, 225)
            dimPaint.color = Color.argb(scrimAlpha, 0, 0, 0)
            canvas.drawRect(0f, 0f, vw, vh, dimPaint)
        } else {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        }

        val keyScale = prefs.keyTextScalePercent / 100f
        val showBorders = prefs.showKeyBorders

        for (item in renderedKeys) {
            val isPressed = item == pressedKey
            val action = item.def.action
            val isPillKey = action == KeyAction.ENTER || action == KeyAction.SWITCH_SYMBOLS || action == KeyAction.SWITCH_LETTERS
            val radius = if (isPillKey) item.rect.height() * 0.48f else 8.5f * dp

            val useGradientAccent = !isPressed &&
                (action == KeyAction.ENTER || (action == KeyAction.SHIFT && shiftState != ShiftState.OFF)) &&
                palette.accentBg != palette.accentEnd

            if (useGradientAccent) {
                accentGradPaint.shader = LinearGradient(
                    item.rect.left, item.rect.top, item.rect.right, item.rect.bottom,
                    palette.accentBg, palette.accentEnd, Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(item.rect, radius, radius, accentGradPaint)
            } else {
                val baseColor = when {
                    isPressed -> palette.keyPressedBg
                    action == KeyAction.ENTER -> palette.accentBg
                    action == KeyAction.SHIFT && shiftState != ShiftState.OFF -> palette.accentBg
                    action != KeyAction.CHAR && action != KeyAction.SPACE -> palette.specialKeyBg
                    else -> palette.keyBg
                }
                keyPaint.color = if (hasPhoto && action != KeyAction.ENTER) {
                    withAlpha(baseColor, if (isPressed) 225 else 175)
                } else {
                    baseColor
                }
                canvas.drawRoundRect(item.rect, radius, radius, keyPaint)
            }

            if (showBorders && action != KeyAction.ENTER) {
                borderPaint.color = if (hasPhoto) withAlpha(palette.keyBorder, 160) else palette.keyBorder
                canvas.drawRoundRect(item.rect, radius, radius, borderPaint)
            }

            if (palette.isSignature && action == KeyAction.SPACE) {
                val barW = item.rect.width() * 0.24f
                val barH = 2.2f * dp
                val barLeft = item.rect.centerX() - barW / 2f
                val barTop = item.rect.bottom - 5.5f * dp
                pillRect.set(barLeft, barTop, barLeft + barW, barTop + barH)
                accentGradPaint.shader = LinearGradient(
                    barLeft, barTop, barLeft + barW, barTop,
                    palette.accentBg, palette.accentEnd, Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(pillRect, barH, barH, accentGradPaint)
            }

            val fgColor = when {
                action == KeyAction.ENTER -> palette.accentText
                action == KeyAction.SHIFT && shiftState != ShiftState.OFF -> palette.accentText
                hasPhoto -> 0xFFFFFFFF.toInt()
                else -> palette.keyText
            }

            when (action) {
                KeyAction.SHIFT -> drawShiftIcon(canvas, item.rect, fgColor)
                KeyAction.BACKSPACE -> drawBackspaceIcon(canvas, item.rect, fgColor)
                KeyAction.EMOJI -> drawEmojiIcon(canvas, item.rect, fgColor)
                KeyAction.ENTER -> {
                    if (shiftState != ShiftState.OFF || enterLabel.isEmpty()) {
                        drawEnterIcon(canvas, item.rect, fgColor)
                    } else {
                        textPaint.color = fgColor
                        textPaint.textSize = 14f * dp * keyScale.coerceAtMost(1.15f)
                        val textY = item.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                        canvas.drawText(enterLabel, item.rect.centerX(), textY, textPaint)
                    }
                }
                else -> {
                    val label = resolveLabel(item.def)
                    textPaint.color = fgColor
                    textPaint.textSize = when {
                        action == KeyAction.SPACE -> 13f * dp
                        page == KeyboardPage.NUMPAD && label.length == 1 -> 23f * dp * keyScale
                        page == KeyboardPage.LETTERS && prefs.showNumberRow && label.length == 1 && label[0].isDigit() -> 16.5f * dp * keyScale
                        label.length > 2 -> 14f * dp
                        else -> 21f * dp * keyScale
                    }
                    val textY = item.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(label, item.rect.centerX(), textY, textPaint)
                }
            }

            val alt = item.def.altChar
            if (alt != null && page == KeyboardPage.LETTERS && !prefs.showNumberRow && alt[0].isDigit()) {
                hintPaint.color = if (hasPhoto) 0xCCFFFFFF.toInt() else palette.hintText
                canvas.drawText(alt, item.rect.right - 4.5f * dp, item.rect.top + 11.5f * dp, hintPaint)
            }
        }
    }

    private fun drawShiftIcon(canvas: Canvas, rect: RectF, color: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val s = 7.5f * dp
        iconPath.reset()
        iconPath.moveTo(cx, cy - s)
        iconPath.lineTo(cx + s, cy + 0.5f * dp)
        iconPath.lineTo(cx + s * 0.45f, cy + 0.5f * dp)
        iconPath.lineTo(cx + s * 0.45f, cy + s * 0.85f)
        iconPath.lineTo(cx - s * 0.45f, cy + s * 0.85f)
        iconPath.lineTo(cx - s * 0.45f, cy + 0.5f * dp)
        iconPath.lineTo(cx - s, cy + 0.5f * dp)
        iconPath.close()

        if (shiftState == ShiftState.OFF) {
            iconStrokePaint.color = color
            canvas.drawPath(iconPath, iconStrokePaint)
        } else {
            iconFillPaint.color = color
            canvas.drawPath(iconPath, iconFillPaint)
            if (shiftState == ShiftState.CAPS_LOCK) {
                iconStrokePaint.color = color
                canvas.drawLine(cx - s * 0.6f, cy + s * 1.25f, cx + s * 0.6f, cy + s * 1.25f, iconStrokePaint)
            }
        }
    }

    private fun drawBackspaceIcon(canvas: Canvas, rect: RectF, color: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val w = 9.5f * dp
        val h = 6.5f * dp
        iconStrokePaint.color = color

        iconPath.reset()
        iconPath.moveTo(cx - w, cy)
        iconPath.lineTo(cx - w * 0.45f, cy - h)
        iconPath.lineTo(cx + w * 0.9f, cy - h)
        iconPath.lineTo(cx + w * 0.9f, cy + h)
        iconPath.lineTo(cx - w * 0.45f, cy + h)
        iconPath.close()
        canvas.drawPath(iconPath, iconStrokePaint)

        val xSize = 3f * dp
        val xCenter = cx + 1.8f * dp
        canvas.drawLine(xCenter - xSize, cy - xSize, xCenter + xSize, cy + xSize, iconStrokePaint)
        canvas.drawLine(xCenter + xSize, cy - xSize, xCenter - xSize, cy + xSize, iconStrokePaint)
    }

    private fun drawEnterIcon(canvas: Canvas, rect: RectF, color: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        iconStrokePaint.color = color

        iconPath.reset()
        iconPath.moveTo(cx + 6.5f * dp, cy - 4.5f * dp)
        iconPath.lineTo(cx + 6.5f * dp, cy + 1.5f * dp)
        iconPath.lineTo(cx - 6.5f * dp, cy + 1.5f * dp)
        canvas.drawPath(iconPath, iconStrokePaint)

        iconPath.reset()
        iconPath.moveTo(cx - 2.5f * dp, cy - 2.5f * dp)
        iconPath.lineTo(cx - 6.5f * dp, cy + 1.5f * dp)
        iconPath.lineTo(cx - 2.5f * dp, cy + 5.5f * dp)
        canvas.drawPath(iconPath, iconStrokePaint)
    }

    private fun drawEmojiIcon(canvas: Canvas, rect: RectF, color: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val r = 8.5f * dp
        iconStrokePaint.color = color
        iconFillPaint.color = color
        canvas.drawCircle(cx, cy, r, iconStrokePaint)
        canvas.drawCircle(cx - 3f * dp, cy - 2f * dp, 1.3f * dp, iconFillPaint)
        canvas.drawCircle(cx + 3f * dp, cy - 2f * dp, 1.3f * dp, iconFillPaint)
        pillRect.set(cx - 4.5f * dp, cy - 2f * dp, cx + 4.5f * dp, cy + 4.5f * dp)
        canvas.drawArc(pillRect, 20f, 140f, false, iconStrokePaint)
    }

    private fun resolveLabel(def: KeyDef): String = when (def.action) {
        KeyAction.SPACE -> prefs.vietnameseMode.label
        KeyAction.CHAR -> {
            if (page == KeyboardPage.LETTERS && shiftState != ShiftState.OFF && def.label.length == 1) {
                def.label.uppercase()
            } else {
                def.label
            }
        }
        else -> def.label
    }

    @Volatile var nextCharBoosts: Map<Char, Float> = emptyMap()

    /**
     * Apple-style Dynamic Key Hitbox Resizing (US 8,232,973 principle):
     * - Center 52% core tap on any key ALWAYS respects the exact key tapped.
     * - Edge/border taps or gap taps evaluate nearby letter keys using probability-weighted
     *   Euclidean distance (expanding likely next keys up to ~30% into neighbor borders).
     */
    private fun findKeyAt(x: Float, y: Float): RenderedKey? {
        val direct = renderedKeys.firstOrNull { it.rect.contains(x, y) }

        if (!prefs.dynamicHitboxEnabled || page != KeyboardPage.LETTERS || nextCharBoosts.isEmpty()) {
            if (direct != null) return direct
            return renderedKeys.minByOrNull {
                val dx = it.rect.centerX() - x
                val dy = it.rect.centerY() - y
                dx * dx + dy * dy
            }
        }

        if (direct != null) {
            if (direct.def.action != KeyAction.CHAR) return direct
            val cx = direct.rect.centerX()
            val cy = direct.rect.centerY()
            if (abs(x - cx) <= direct.rect.width() * 0.26f && abs(y - cy) <= direct.rect.height() * 0.26f) {
                return direct
            }
        }

        val refRect = direct?.rect ?: renderedKeys.firstOrNull { it.def.action == KeyAction.CHAR }?.rect
        val maxDx = (refRect?.width() ?: (36f * dp)) * 1.25f
        val maxDy = (refRect?.height() ?: (48f * dp)) * 1.05f

        var bestKey: RenderedKey? = direct
        var bestScore = Float.MAX_VALUE

        for (k in renderedKeys) {
            if (k.def.action != KeyAction.CHAR) continue
            val label = k.def.label
            if (label.length != 1) continue
            val dx = k.rect.centerX() - x
            val dy = k.rect.centerY() - y
            if (abs(dx) > maxDx || abs(dy) > maxDy) continue

            val rawDist = kotlin.math.sqrt(dx * dx + dy * dy)
            val boost = nextCharBoosts[label[0].lowercaseChar()] ?: 0f
            val effectiveDist = rawDist * (1.0f - 0.30f * boost)
            if (effectiveDist < bestScore) {
                bestScore = effectiveDist
                bestKey = k
            }
        }
        return bestKey ?: renderedKeys.minByOrNull {
            val dx = it.rect.centerX() - x
            val dy = it.rect.centerY() - y
            dx * dx + dy * dy
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startKeyPress(event.getPointerId(0), event.x, event.y)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val prev = pressedKey
                if (prev != null && !longPressTriggered && !spaceSwipeActive && !backspaceSwipeConsumed) {
                    handler.removeCallbacks(longPressRunnable)
                    handler.removeCallbacks(repeatBackspaceRunnable)
                    dispatchKey(prev.def)
                }
                val idx = event.actionIndex
                startKeyPress(event.getPointerId(idx), event.getX(idx), event.getY(idx))
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val ptrIdx = event.findPointerIndex(activePointerId)
                if (ptrIdx < 0) return true
                val curX = event.getX(ptrIdx)
                val curY = event.getY(ptrIdx)
                val active = pressedKey ?: return true
                val dx = curX - touchDownX
                val dy = curY - touchDownY

                if (active.def.action == KeyAction.SPACE && prefs.spaceCursorSwipe) {
                    val step = 13f * dp
                    if (!spaceSwipeActive && abs(dx) > step) {
                        spaceSwipeActive = true
                        dismissKeyPopup()
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (spaceSwipeActive) {
                        spaceSwipeAccum += (curX - touchDownX)
                        touchDownX = curX
                        while (spaceSwipeAccum >= step) {
                            listener.onCursorMove(1)
                            spaceSwipeAccum -= step
                        }
                        while (spaceSwipeAccum <= -step) {
                            listener.onCursorMove(-1)
                            spaceSwipeAccum += step
                        }
                        return true
                    }
                }

                if (active.def.action == KeyAction.BACKSPACE && !backspaceSwipeConsumed && dx < -34f * dp && abs(dy) < 42f * dp) {
                    backspaceSwipeConsumed = true
                    dismissKeyPopup()
                    handler.removeCallbacks(longPressRunnable)
                    handler.removeCallbacks(repeatBackspaceRunnable)
                    listener.onDeleteWord()
                    listener.onFeedback()
                    return true
                }

                // Only switch hovered key if finger clearly moved outside the original key bounds (prevents accidental slip!)
                if (!spaceSwipeActive && !backspaceSwipeConsumed && !longPressTriggered) {
                    val hovered = findKeyAt(curX, curY)
                    if (hovered != null && hovered != pressedKey && (abs(dx) > 10f * dp || abs(dy) > 10f * dp)) {
                        pressedKey = hovered
                        showKeyPopup(hovered)
                        handler.removeCallbacks(longPressRunnable)
                        handler.removeCallbacks(repeatBackspaceRunnable)
                        handler.postDelayed(longPressRunnable, 380L)
                        invalidate()
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val liftedId = event.getPointerId(event.actionIndex)
                if (liftedId == activePointerId) {
                    finishKeyPress()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                finishKeyPress()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(repeatBackspaceRunnable)
                dismissKeyPopup()
                activePointerId = MotionEvent.INVALID_POINTER_ID
                pressedKey = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startKeyPress(pointerId: Int, x: Float, y: Float) {
        activePointerId = pointerId
        touchDownX = x
        touchDownY = y
        spaceSwipeActive = false
        spaceSwipeAccum = 0f
        backspaceSwipeConsumed = false
        longPressTriggered = false

        pressedKey = findKeyAt(x, y)
        if (pressedKey != null) {
            listener.onFeedback()
            showKeyPopup(pressedKey)
            handler.removeCallbacks(longPressRunnable)
            handler.removeCallbacks(repeatBackspaceRunnable)
            handler.postDelayed(longPressRunnable, 380L)
            invalidate()
        }
    }

    private fun finishKeyPress() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(repeatBackspaceRunnable)
        dismissKeyPopup()
        val active = pressedKey
        activePointerId = MotionEvent.INVALID_POINTER_ID
        pressedKey = null
        invalidate()

        if (active != null && !longPressTriggered && !spaceSwipeActive && !backspaceSwipeConsumed) {
            dispatchKey(active.def)
        }
    }

    private fun dispatchKey(def: KeyDef) {
        when (def.action) {
            KeyAction.CHAR -> {
                val out = if (page == KeyboardPage.LETTERS && shiftState != ShiftState.OFF) {
                    def.code.uppercase()
                } else {
                    def.code
                }
                listener.onKeyChar(out)
                if (shiftState == ShiftState.ONCE) {
                    shiftState = ShiftState.OFF
                }
            }
            KeyAction.SHIFT -> {
                val now = System.currentTimeMillis()
                shiftState = when (shiftState) {
                    ShiftState.OFF -> ShiftState.ONCE
                    ShiftState.ONCE -> if (now - lastShiftTapTime < 350L) ShiftState.CAPS_LOCK else ShiftState.OFF
                    ShiftState.CAPS_LOCK -> ShiftState.OFF
                }
                lastShiftTapTime = now
            }
            KeyAction.BACKSPACE -> listener.onBackspace()
            KeyAction.ENTER -> listener.onEnter()
            KeyAction.SPACE -> listener.onSpace()
            KeyAction.SWITCH_SYMBOLS -> page = KeyboardPage.SYMBOLS_1
            KeyAction.SWITCH_SYMBOLS_2 -> page = KeyboardPage.SYMBOLS_2
            KeyAction.SWITCH_LETTERS -> page = KeyboardPage.LETTERS
            KeyAction.EMOJI -> listener.onEmojiToggle()
        }
    }
}
