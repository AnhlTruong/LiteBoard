package com.liteboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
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

/**
 * High-performance Canvas-rendered keyboard view supporting:
 * - Signature gradient theme & luminous Spacebar accent bar
 * - Custom user photo background with adjustable dim overlay
 * - Spacebar cursor swipe & Backspace word-delete swipe
 */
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

    var enterLabel: String = "↵"
        set(value) {
            field = value
            invalidate()
        }

    private data class RenderedKey(val def: KeyDef, val rect: RectF)

    private val renderedKeys = mutableListOf<RenderedKey>()
    private var pressedKey: RenderedKey? = null
    private var lastShiftTapTime = 0L

    // Cached wallpaper bitmap
    private var loadedBgPath: String = ""
    private var bgBitmap: Bitmap? = null
    private val srcRect = Rect()
    private val dstRect = Rect()

    // Gesture tracking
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
                handler.postDelayed(this, 55L)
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
        strokeWidth = 1f * dp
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

    private fun currentRows(): List<List<KeyDef>> {
        val base = when (page) {
            KeyboardPage.LETTERS -> KeyboardLayouts.lettersRows
            KeyboardPage.SYMBOLS_1 -> KeyboardLayouts.symbols1Rows
            KeyboardPage.SYMBOLS_2 -> KeyboardLayouts.symbols2Rows
        }
        return if (page == KeyboardPage.LETTERS && prefs.showNumberRow) {
            listOf(KeyboardLayouts.numberRow) + base
        } else {
            base
        }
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
        val baseRowDp = if (rows >= 5) 44f else 52f
        val scaledHeight = (rows * baseRowDp * dp * (prefs.heightPercent / 100f) + 14f * dp).toInt()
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
        val padH = 4f * dp
        val padV = 6f * dp
        val gapX = 4.5f * dp
        val gapY = 6f * dp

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

        val rowH = (height - padV * 2 - gapY * (rows.size - 1)) / rows.size

        for (rIdx in rows.indices) {
            val row = rows[rIdx]
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val isStaggeredRow = (page == KeyboardPage.LETTERS && row.size == 9)
            val rowInset = if (isStaggeredRow) boardW * 0.045f else 0f
            val rowW = boardW - rowInset * 2
            val availableW = rowW - gapX * (row.size - 1)

            var curX = startX + rowInset
            val top = padV + rIdx * (rowH + gapY)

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
            // Center-crop custom photo background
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

            // Adjustable dark scrim so keys stay legible
            val scrimAlpha = (prefs.bgDimPercent * 255 / 100).coerceIn(50, 225)
            dimPaint.color = Color.argb(scrimAlpha, 0, 0, 0)
            canvas.drawRect(0f, 0f, vw, vh, dimPaint)
        } else {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        }

        val radius = 7.5f * dp
        val showBorders = prefs.showKeyBorders

        for (item in renderedKeys) {
            val isPressed = item == pressedKey
            val action = item.def.action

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

            // Signature luminous accent pill under Spacebar label
            if (palette.isSignature && action == KeyAction.SPACE) {
                val barW = item.rect.width() * 0.28f
                val barH = 2.2f * dp
                val barLeft = item.rect.centerX() - barW / 2f
                val barTop = item.rect.bottom - 5.5f * dp
                accentGradPaint.shader = LinearGradient(
                    barLeft, barTop, barLeft + barW, barTop,
                    palette.accentBg, palette.accentEnd, Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(
                    RectF(barLeft, barTop, barLeft + barW, barTop + barH),
                    barH, barH, accentGradPaint
                )
            }

            val label = resolveLabel(item.def)
            textPaint.color = when {
                action == KeyAction.ENTER -> palette.accentText
                action == KeyAction.SHIFT && shiftState != ShiftState.OFF -> palette.accentText
                hasPhoto -> 0xFFFFFFFF.toInt()
                else -> palette.keyText
            }
            textPaint.textSize = when {
                action == KeyAction.SPACE -> 12.5f * dp
                label.length > 2 -> 13.5f * dp
                else -> 19f * dp
            }

            val textY = item.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, item.rect.centerX(), textY, textPaint)

            val alt = item.def.altChar
            if (alt != null && page == KeyboardPage.LETTERS && !(prefs.showNumberRow && alt[0].isDigit())) {
                hintPaint.color = if (hasPhoto) 0xCCFFFFFF.toInt() else palette.hintText
                canvas.drawText(alt, item.rect.right - 4f * dp, item.rect.top + 11f * dp, hintPaint)
            }
        }

        // Floating key popup preview
        val active = pressedKey
        if (prefs.showKeyPopup && active != null && active.def.action == KeyAction.CHAR) {
            val popW = active.rect.width() * 1.25f
            val popH = active.rect.height() * 1.15f
            val cx = active.rect.centerX().coerceIn(popW / 2f + 2f * dp, width - popW / 2f - 2f * dp)
            val bottom = active.rect.top - 4f * dp
            val top = (bottom - popH).coerceAtLeast(2f * dp)
            val popRect = RectF(cx - popW / 2f, top, cx + popW / 2f, top + popH)

            popupPaint.color = palette.popupBg
            canvas.drawRoundRect(popRect, 9f * dp, 9f * dp, popupPaint)

            textPaint.color = palette.keyText
            textPaint.textSize = 24f * dp
            val popY = popRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(resolveLabel(active.def), popRect.centerX(), popY, textPaint)
        }
    }

    private fun resolveLabel(def: KeyDef): String = when (def.action) {
        KeyAction.ENTER -> enterLabel
        KeyAction.SPACE -> prefs.vietnameseMode.label
        KeyAction.SHIFT -> when (shiftState) {
            ShiftState.OFF -> "⇧"
            ShiftState.ONCE -> "⬆"
            ShiftState.CAPS_LOCK -> "⇪"
        }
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
        renderedKeys.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        return renderedKeys.minByOrNull {
            val dx = it.rect.centerX() - x
            val dy = it.rect.centerY() - y
            dx * dx + dy * dy
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                touchDownY = event.y
                spaceSwipeActive = false
                spaceSwipeAccum = 0f
                backspaceSwipeConsumed = false
                longPressTriggered = false

                pressedKey = findKeyAt(event.x, event.y)
                if (pressedKey != null) {
                    listener.onFeedback()
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 380L)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val active = pressedKey ?: return true
                val dx = event.x - touchDownX
                val dy = event.y - touchDownY

                if (active.def.action == KeyAction.SPACE && prefs.spaceCursorSwipe) {
                    val step = 14f * dp
                    if (!spaceSwipeActive && abs(dx) > step) {
                        spaceSwipeActive = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (spaceSwipeActive) {
                        spaceSwipeAccum += (event.x - touchDownX)
                        touchDownX = event.x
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

                if (active.def.action == KeyAction.BACKSPACE && !backspaceSwipeConsumed && dx < -36f * dp && abs(dy) < 40f * dp) {
                    backspaceSwipeConsumed = true
                    handler.removeCallbacks(longPressRunnable)
                    handler.removeCallbacks(repeatBackspaceRunnable)
                    listener.onDeleteWord()
                    listener.onFeedback()
                    return true
                }

                if (!spaceSwipeActive && !backspaceSwipeConsumed && !longPressTriggered) {
                    val hovered = findKeyAt(event.x, event.y)
                    if (hovered != null && hovered != pressedKey) {
                        pressedKey = hovered
                        handler.removeCallbacks(longPressRunnable)
                        handler.removeCallbacks(repeatBackspaceRunnable)
                        handler.postDelayed(longPressRunnable, 380L)
                        invalidate()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(repeatBackspaceRunnable)
                val active = pressedKey
                pressedKey = null
                invalidate()

                if (active != null && !longPressTriggered && !spaceSwipeActive && !backspaceSwipeConsumed) {
                    dispatchKey(active.def)
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(repeatBackspaceRunnable)
                pressedKey = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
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
