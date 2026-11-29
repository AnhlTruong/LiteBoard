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
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import java.io.File
import kotlin.math.abs

enum class KeyboardPage { LETTERS, SYMBOLS_1, SYMBOLS_2 }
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
            invalidate()
        }

    var page: KeyboardPage = KeyboardPage.LETTERS
        set(value) {
            field = value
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
    private val popRect = RectF()
    private val pillRect = RectF()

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
            listener.onKeyChar(alt)
            listener.onFeedback()
            pressedKey = null
            invalidate()
        } else if (key.def.action == KeyAction.BACKSPACE) {
            handler.post(repeatBackspaceRunnable)
        }
    }

    private val dp = resources.displayMetrics.density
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
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun currentRows(): List<List<KeyDef>> = when (page) {
        KeyboardPage.LETTERS -> KeyboardLayouts.lettersRows(prefs.showNumberRow, prefs.showEmojiKey)
        KeyboardPage.SYMBOLS_1 -> KeyboardLayouts.symbols1Rows
        KeyboardPage.SYMBOLS_2 -> KeyboardLayouts.symbols2Rows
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
        val baseRowDp = if (rows >= 5) 46f else 54f
        val scaledHeight = (rows * baseRowDp * dp * (prefs.heightPercent / 100f) + 22f * dp).toInt()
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

        val rowH = (height - padTop - padBottom - gapY * (rows.size - 1)) / rows.size

        for (rIdx in rows.indices) {
            val row = rows[rIdx]
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val isStaggeredRow = (page == KeyboardPage.LETTERS && row.size == 9)
            val rowInset = if (isStaggeredRow) boardW * 0.05f else 0f
            val rowW = boardW - rowInset * 2
            val availableW = rowW - gapX * (row.size - 1)

            var curX = startX + rowInset
            val top = padTop + rIdx * (rowH + gapY)

            for (key in row) {
                val keyW = availableW * (key.weight / totalWeight)
                renderedKeys.add(RenderedKey(key, RectF(curX, top, curX + keyW, top + rowH)))
                curX += keyW + gapX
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
            val radius = if (isPillKey) item.rect.height() * 0.45f else 8.5f * dp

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
                    if (enterLabel.isEmpty()) {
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
                        label.length > 2 -> 14f * dp
                        else -> 21f * dp * keyScale
                    }
                    val textY = item.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(label, item.rect.centerX(), textY, textPaint)
                }
            }

            val alt = item.def.altChar
            if (alt != null && page == KeyboardPage.LETTERS && !(prefs.showNumberRow && alt[0].isDigit())) {
                hintPaint.color = if (hasPhoto) 0xCCFFFFFF.toInt() else palette.hintText
                canvas.drawText(alt, item.rect.right - 4.5f * dp, item.rect.top + 11.5f * dp, hintPaint)
            }
        }

        val active = pressedKey
        if (prefs.showKeyPopup && active != null && active.def.action == KeyAction.CHAR) {
            val popW = active.rect.width() * 1.25f
            val popH = active.rect.height() * 1.15f
            val cx = active.rect.centerX().coerceIn(popW / 2f + 2f * dp, width - popW / 2f - 2f * dp)
            val bottom = active.rect.top - 5f * dp
            val top = (bottom - popH).coerceAtLeast(2f * dp)
            popRect.set(cx - popW / 2f, top, cx + popW / 2f, top + popH)

            popupPaint.color = palette.popupBg
            canvas.drawRoundRect(popRect, 10f * dp, 10f * dp, popupPaint)

            textPaint.color = palette.keyText
            textPaint.textSize = 25f * dp * keyScale
            val popY = popRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(resolveLabel(active.def), popRect.centerX(), popY, textPaint)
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

    private fun findKeyAt(x: Float, y: Float): RenderedKey? {
        for (k in renderedKeys) {
            if (k.rect.contains(x, y)) return k
        }
        return renderedKeys.minByOrNull {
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
                    handler.removeCallbacks(longPressRunnable)
                    handler.removeCallbacks(repeatBackspaceRunnable)
                    listener.onDeleteWord()
                    listener.onFeedback()
                    return true
                }

                if (!spaceSwipeActive && !backspaceSwipeConsumed && !longPressTriggered) {
                    val hovered = findKeyAt(curX, curY)
                    if (hovered != null && hovered != pressedKey) {
                        pressedKey = hovered
                        handler.removeCallbacks(longPressRunnable)
                        handler.removeCallbacks(repeatBackspaceRunnable)
                        handler.postDelayed(longPressRunnable, 360L)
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
            handler.removeCallbacks(longPressRunnable)
            handler.removeCallbacks(repeatBackspaceRunnable)
            handler.postDelayed(longPressRunnable, 360L)
            invalidate()
        }
    }

    private fun finishKeyPress() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(repeatBackspaceRunnable)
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
