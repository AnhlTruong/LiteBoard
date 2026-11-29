package com.liteboard.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class LiteBoardService : InputMethodService(), KeyboardListener {

    private lateinit var prefs: Prefs
    private lateinit var predictor: WordPredictor
    private val clipboardStore = ClipboardStore()
    private var clipboardManager: ClipboardManager? = null

    private lateinit var rootContainer: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var panelHost: FrameLayout
    private lateinit var keyboardView: LiteKeyboardView

    private var activePanel: PanelMode = PanelMode.KEYBOARD
    private var selectedEmojiCategory = 0
    private var lastSpaceTime = 0L
    private var lastCommittedWord = ""
    private var selectModeActive = false

    private enum class PanelMode { KEYBOARD, EMOJI, CLIPBOARD, TEXT_EDIT }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = clipboardManager?.primaryClip
        if (clip != null && clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(this)?.toString()
            clipboardStore.addClip(text)
            if (activePanel == PanelMode.CLIPBOARD) {
                renderClipboardPanel()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        predictor = WordPredictor(prefs)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        clipboardManager?.primaryClip?.let { clip ->
            if (clip.itemCount > 0) {
                clipboardStore.addClip(clip.getItemAt(0).coerceToText(this)?.toString())
            }
        }
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val dp = resources.displayMetrics.density
        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (40 * dp).toInt()
            )
            setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
        }

        panelHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        keyboardView = LiteKeyboardView(this, prefs, this)
        panelHost.addView(keyboardView)

        rootContainer.addView(topBar)
        rootContainer.addView(panelHost)

        applyThemeAndToolbar()
        return rootContainer
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        activePanel = PanelMode.KEYBOARD
        selectModeActive = false
        lastCommittedWord = ""
        showKeyboardPanel()

        keyboardView.enterLabel = when ((info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "Tìm"
            EditorInfo.IME_ACTION_SEND -> "Gửi"
            EditorInfo.IME_ACTION_GO -> "Đi"
            EditorInfo.IME_ACTION_NEXT -> "Tiếp"
            EditorInfo.IME_ACTION_DONE -> "Xong"
            else -> "↵"
        }

        keyboardView.page = KeyboardPage.LETTERS
        updateAutoCap()
        keyboardView.refreshLayout()
        applyThemeAndToolbar()
    }

    private fun applyThemeAndToolbar() {
        val palette = ThemeRegistry.resolve(prefs)
        rootContainer.setBackgroundColor(palette.background)
        topBar.setBackgroundColor(palette.toolbarBg)
        keyboardView.palette = palette
        renderToolbarOrSuggestions()
    }

    private fun renderToolbarOrSuggestions() {
        topBar.removeAllViews()
        val palette = ThemeRegistry.resolve(prefs)
        val currentWord = getCurrentWordBeforeCursor()

        if (prefs.showSuggestions && activePanel == PanelMode.KEYBOARD) {
            // 1. Prefix suggestions while typing a word
            if (currentWord.length >= 2) {
                val suggestions = predictor.suggest(currentWord, limit = 3)
                if (suggestions.isNotEmpty()) {
                    addSuggestionButtons(suggestions, palette, replaceCurrent = true)
                    return
                }
            }
            // 2. Next-word bigram suggestions right after Space
            val before = currentInputConnection?.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (currentWord.isEmpty() && before.endsWith(" ") && lastCommittedWord.isNotEmpty()) {
                val nextWords = predictor.suggestNext(lastCommittedWord, limit = 3)
                if (nextWords.isNotEmpty()) {
                    addSuggestionButtons(nextWords, palette, replaceCurrent = false)
                    return
                }
            }
        }

        // Quick Gboard-style toolbar
        val actions = listOf(
            "☺" to { togglePanel(PanelMode.EMOJI) },
            "📋" to { togglePanel(PanelMode.CLIPBOARD) },
            "✂" to { togglePanel(PanelMode.TEXT_EDIT) },
            "🎨" to {
                prefs.themeId = ThemeRegistry.nextThemeId(prefs.themeId)
                applyThemeAndToolbar()
            },
            "✋" to {
                prefs.cycleOneHandMode()
                keyboardView.refreshLayout()
                applyThemeAndToolbar()
            },
            prefs.vietnameseMode.label to {
                prefs.cycleVietnameseMode()
                keyboardView.invalidate()
                renderToolbarOrSuggestions()
            },
            "⚙" to {
                val intent = Intent(this, SettingsActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            }
        )

        actions.forEach { (label, onClick) ->
            val btn = TextView(this).apply {
                text = label
                setTextColor(palette.keyText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (label.length > 2) 11.5f else 15.5f)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    onFeedback()
                    onClick()
                }
            }
            topBar.addView(btn)
        }
    }

    private fun addSuggestionButtons(words: List<String>, palette: ThemePalette, replaceCurrent: Boolean) {
        words.forEach { word ->
            val btn = TextView(this).apply {
                text = word
                setTextColor(palette.keyText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    if (replaceCurrent) {
                        replaceCurrentWord("$word ")
                    } else {
                        currentInputConnection?.commitText("$word ", 1)
                    }
                    lastCommittedWord = word
                    predictor.learnWord(word)
                    onFeedback()
                    renderToolbarOrSuggestions()
                }
            }
            topBar.addView(btn)
        }
    }

    private fun togglePanel(target: PanelMode) {
        activePanel = if (activePanel == target) PanelMode.KEYBOARD else target
        when (activePanel) {
            PanelMode.KEYBOARD -> showKeyboardPanel()
            PanelMode.EMOJI -> renderEmojiPanel()
            PanelMode.CLIPBOARD -> renderClipboardPanel()
            PanelMode.TEXT_EDIT -> renderTextEditPanel()
        }
        renderToolbarOrSuggestions()
    }

    private fun showKeyboardPanel() {
        panelHost.removeAllViews()
        panelHost.addView(keyboardView)
    }

    private fun renderTextEditPanel() {
        val dp = resources.displayMetrics.density
        val palette = ThemeRegistry.resolve(prefs)
        val panelHeight = (225 * dp).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight)
        }

        fun makeActionBtn(label: String, highlighted: Boolean = false, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(if (highlighted) palette.accentText else palette.keyText)
                background = GradientDrawable().apply {
                    setColor(if (highlighted) palette.accentBg else palette.keyBg)
                    cornerRadius = 8f * dp
                    setStroke((1 * dp).toInt(), palette.keyBorder)
                }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
                }
                setOnClickListener {
                    onFeedback()
                    onClick()
                }
            }
        }

        // Row 1: Select All, Cut, Copy, Paste, Undo
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        row1.addView(makeActionBtn("Chọn tất cả") {
            currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
        })
        row1.addView(makeActionBtn("Cắt") {
            currentInputConnection?.performContextMenuAction(android.R.id.cut)
        })
        row1.addView(makeActionBtn("Sao chép") {
            currentInputConnection?.performContextMenuAction(android.R.id.copy)
        })
        row1.addView(makeActionBtn("Dán") {
            currentInputConnection?.performContextMenuAction(android.R.id.paste)
        })
        row1.addView(makeActionBtn("Hoàn tác") {
            currentInputConnection?.performContextMenuAction(android.R.id.undo)
        })

        // Row 2: Home, Up, End, Select toggle
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        row2.addView(makeActionBtn("⇤ Đầu dòng") { sendNavigationKey(KeyEvent.KEYCODE_MOVE_HOME) })
        row2.addView(makeActionBtn("▲ Lên") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_UP) })
        row2.addView(makeActionBtn("Cuối dòng ⇥") { sendNavigationKey(KeyEvent.KEYCODE_MOVE_END) })
        row2.addView(makeActionBtn(if (selectModeActive) "✓ Đang chọn" else "Chọn chữ", highlighted = selectModeActive) {
            selectModeActive = !selectModeActive
            renderTextEditPanel()
        })

        // Row 3: Left, Down, Right, Backspace, Close
        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        row3.addView(makeActionBtn("◀ Trái") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_LEFT) })
        row3.addView(makeActionBtn("▼ Xuống") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_DOWN) })
        row3.addView(makeActionBtn("Phải ▶") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_RIGHT) })
        row3.addView(makeActionBtn("⌫ Xóa") { onBackspace() })
        row3.addView(makeActionBtn("ABC", highlighted = true) {
            selectModeActive = false
            togglePanel(PanelMode.KEYBOARD)
        })

        container.addView(row1)
        container.addView(row2)
        container.addView(row3)

        panelHost.removeAllViews()
        panelHost.addView(container)
    }

    private fun sendNavigationKey(keyCode: Int) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val meta = if (selectModeActive) KeyEvent.META_SHIFT_ON else 0
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    private fun renderEmojiPanel() {
        val dp = resources.displayMetrics.density
        val palette = ThemeRegistry.resolve(prefs)
        val panelHeight = (230 * dp).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight)
        }

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.toolbarBg)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (38 * dp).toInt())
        }

        KeyboardLayouts.emojiCategories.forEachIndexed { idx, (icon, _) ->
            val tab = TextView(this).apply {
                text = icon
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setBackgroundColor(if (idx == selectedEmojiCategory) palette.keyBg else palette.toolbarBg)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    selectedEmojiCategory = idx
                    renderEmojiPanel()
                }
            }
            tabRow.addView(tab)
        }

        val backBtn = TextView(this).apply {
            text = "ABC"
            setTextColor(palette.accentBg)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { togglePanel(PanelMode.KEYBOARD) }
        }
        tabRow.addView(backBtn)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val grid = GridLayout(this).apply {
            columnCount = 8
            setPadding((6 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt())
        }

        val emojis = KeyboardLayouts.emojiCategories[selectedEmojiCategory].second
        emojis.forEach { emoji ->
            val cell = TextView(this).apply {
                text = emoji
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = (42 * dp).toInt()
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                }
                setOnClickListener {
                    currentInputConnection?.commitText(emoji, 1)
                    onFeedback()
                }
            }
            grid.addView(cell)
        }

        scroll.addView(grid)
        container.addView(tabRow)
        container.addView(scroll)

        panelHost.removeAllViews()
        panelHost.addView(container)
    }

    private fun renderClipboardPanel() {
        val dp = resources.displayMetrics.density
        val palette = ThemeRegistry.resolve(prefs)
        val panelHeight = (230 * dp).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (6 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
        }

        header.addView(TextView(this).apply {
            text = "Bảng nhớ tạm"
            setTextColor(palette.keyText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        header.addView(TextView(this).apply {
            text = "Xóa tạm"
            setTextColor(palette.accentBg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
            setOnClickListener {
                clipboardStore.clearUnpinned()
                renderClipboardPanel()
            }
        })

        header.addView(TextView(this).apply {
            text = "Đóng"
            setTextColor(palette.hintText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            setOnClickListener { togglePanel(PanelMode.KEYBOARD) }
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())
        }

        val clips = clipboardStore.getAll()
        if (clips.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Chưa có nội dung sao chép gần đây."
                setTextColor(palette.hintText)
                setPadding((8 * dp).toInt(), (24 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())
                gravity = Gravity.CENTER
            })
        } else {
            clips.forEach { clip ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundColor(palette.keyBg)
                    setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (6 * dp).toInt() }
                }

                row.addView(TextView(this).apply {
                    text = clip.text
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(palette.keyText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        currentInputConnection?.commitText(clip.text, 1)
                        onFeedback()
                        togglePanel(PanelMode.KEYBOARD)
                    }
                })

                row.addView(TextView(this).apply {
                    text = if (clip.pinned) "📌" else "📍"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setPadding((8 * dp).toInt(), 0, (4 * dp).toInt(), 0)
                    setOnClickListener {
                        clipboardStore.togglePin(clip.text)
                        renderClipboardPanel()
                    }
                })

                list.addView(row)
            }
        }

        scroll.addView(list)
        container.addView(header)
        container.addView(scroll)

        panelHost.removeAllViews()
        panelHost.addView(container)
    }

    private fun getCurrentWordBeforeCursor(): String {
        val before = currentInputConnection?.getTextBeforeCursor(40, 0)?.toString() ?: return ""
        val sb = StringBuilder()
        for (i in before.indices.reversed()) {
            val c = before[i]
            if (c.isLetter()) sb.append(c) else break
        }
        return sb.reverse().toString()
    }

    private fun replaceCurrentWord(replacement: String) {
        val ic = currentInputConnection ?: return
        val current = getCurrentWordBeforeCursor()
        if (current.isNotEmpty()) {
            ic.deleteSurroundingText(current.length, 0)
        }
        ic.commitText(replacement, 1)
    }

    private fun updateAutoCap() {
        if (!prefs.autoCap || keyboardView.shiftState == ShiftState.CAPS_LOCK) return
        val before = currentInputConnection?.getTextBeforeCursor(3, 0)?.toString() ?: ""
        val shouldCap = before.isEmpty() ||
            before.endsWith(". ") ||
            before.endsWith("! ") ||
            before.endsWith("? ") ||
            before.endsWith("\n")
        if (shouldCap && keyboardView.page == KeyboardPage.LETTERS) {
            keyboardView.shiftState = ShiftState.ONCE
        }
    }

    override fun onKeyChar(text: String) {
        val ic = currentInputConnection ?: return
        if (text.length == 1 && prefs.vietnameseMode != VietnameseMode.OFF) {
            val ch = text[0]
            val currentWord = getCurrentWordBeforeCursor()
            if (currentWord.isNotEmpty() && (ch.isLetter() || (prefs.vietnameseMode == VietnameseMode.VNI && ch.isDigit()))) {
                val transformed = VietnameseEngine.processChar(currentWord, ch, prefs.vietnameseMode)
                ic.deleteSurroundingText(currentWord.length, 0)
                ic.commitText(transformed, 1)
                renderToolbarOrSuggestions()
                return
            }
        }

        ic.commitText(text, 1)
        if (text == "." || text == "!" || text == "?") {
            lastCommittedWord = ""
            updateAutoCap()
        }
        renderToolbarOrSuggestions()
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!TextUtils.isEmpty(selected)) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        lastCommittedWord = ""
        updateAutoCap()
        renderToolbarOrSuggestions()
    }

    override fun onDeleteWord() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(50, 0)?.toString() ?: return
        if (before.isEmpty()) return
        var count = 0
        var i = before.length - 1
        while (i >= 0 && before[i].isWhitespace()) {
            count++
            i--
        }
        while (i >= 0 && !before[i].isWhitespace()) {
            count++
            i--
        }
        if (count > 0) {
            ic.deleteSurroundingText(count, 0)
        }
        lastCommittedWord = ""
        renderToolbarOrSuggestions()
    }

    override fun onSpace() {
        val ic = currentInputConnection ?: return
        val word = getCurrentWordBeforeCursor()
        if (word.length >= 2) {
            predictor.learnWord(word)
            lastCommittedWord = word
        } else {
            lastCommittedWord = ""
        }

        val now = System.currentTimeMillis()
        if (prefs.doubleSpacePeriod && now - lastSpaceTime < 320L) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastSpaceTime = 0L
                lastCommittedWord = ""
                updateAutoCap()
                renderToolbarOrSuggestions()
                return
            }
        }

        ic.commitText(" ", 1)
        lastSpaceTime = now
        updateAutoCap()
        renderToolbarOrSuggestions()
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        val word = getCurrentWordBeforeCursor()
        if (word.length >= 2) predictor.learnWord(word)
        lastCommittedWord = ""

        val imeAction = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (imeAction != EditorInfo.IME_ACTION_NONE && imeAction != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(imeAction)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        updateAutoCap()
        renderToolbarOrSuggestions()
    }

    override fun onCursorMove(delta: Int) {
        val ic = currentInputConnection ?: return
        val keyCode = if (delta > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun onEmojiToggle() {
        togglePanel(PanelMode.EMOJI)
    }

    override fun onFeedback() {
        if (prefs.hapticEnabled) {
            val ms = prefs.hapticMs.toLong()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(
                        VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(ms)
                }
            }
        }
        if (prefs.soundEnabled) {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.5f)
        }
    }
}
