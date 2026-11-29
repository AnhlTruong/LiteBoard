package com.liteboard.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.PorterDuff
import android.graphics.Typeface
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class LiteBoardService : InputMethodService(), KeyboardListener {

    private lateinit var prefs: Prefs
    private lateinit var predictor: WordPredictor
    private val clipboardStore = ClipboardStore()
    private var clipboardManager: ClipboardManager? = null

    private lateinit var rootContainer: LinearLayout
    private lateinit var topBarHost: FrameLayout
    private lateinit var toolbarRow: LinearLayout
    private lateinit var suggestionRow: LinearLayout
    private lateinit var langBadgeBtn: TextView
    private val toolbarIcons = mutableListOf<ImageView>()
    private val suggestionBtns = mutableListOf<TextView>()
    private lateinit var panelHost: FrameLayout
    private lateinit var keyboardView: LiteKeyboardView

    private var activePanel: PanelMode = PanelMode.KEYBOARD
    private var selectedEmojiCategory = 0
    private var lastSpaceTime = 0L
    private var selectModeActive = false
    private var suggestionReplaceMode = true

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
        predictor = WordPredictor(this, prefs)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        clipboardManager?.primaryClip?.let { clip ->
            if (clip.itemCount > 0) {
                clipboardStore.addClip(clip.getItemAt(0).coerceToText(this)?.toString())
            }
        }
    }

    override fun onDestroy() {
        predictor.flushNow()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        super.onDestroy()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        predictor.flushNow()
        super.onFinishInputView(finishingInput)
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

        topBarHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (42 * dp).toInt()
            )
        }

        buildCachedToolbarAndSuggestions(dp)

        panelHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        keyboardView = LiteKeyboardView(this, prefs, this)
        panelHost.addView(keyboardView)

        rootContainer.addView(topBarHost)
        rootContainer.addView(panelHost)

        applyTheme()
        return rootContainer
    }

    private fun buildCachedToolbarAndSuggestions(dp: Float) {
        toolbarIcons.clear()
        suggestionBtns.clear()

        toolbarRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        fun addIconBtn(resId: Int, onClick: () -> Unit) {
            val iv = ImageView(this).apply {
                setImageResource(resId)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding((8 * dp).toInt(), (9 * dp).toInt(), (8 * dp).toInt(), (9 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    onFeedback()
                    onClick()
                }
            }
            toolbarIcons.add(iv)
            toolbarRow.addView(iv)
        }

        addIconBtn(R.drawable.ic_emoji) { togglePanel(PanelMode.EMOJI) }
        addIconBtn(R.drawable.ic_clipboard) { togglePanel(PanelMode.CLIPBOARD) }
        addIconBtn(R.drawable.ic_edit) { togglePanel(PanelMode.TEXT_EDIT) }
        addIconBtn(R.drawable.ic_palette) {
            prefs.themeId = ThemeRegistry.nextThemeId(prefs.themeId)
            applyTheme()
        }
        addIconBtn(R.drawable.ic_onehand) {
            prefs.cycleOneHandMode()
            keyboardView.refreshLayout()
        }

        langBadgeBtn = TextView(this).apply {
            text = prefs.vietnameseMode.shortLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (26 * dp).toInt()
            ).apply {
                marginStart = (2 * dp).toInt()
                marginEnd = (2 * dp).toInt()
            }
            setOnClickListener {
                onFeedback()
                prefs.cycleVietnameseMode()
                text = prefs.vietnameseMode.shortLabel
                keyboardView.invalidate()
            }
        }
        toolbarRow.addView(langBadgeBtn)

        addIconBtn(R.drawable.ic_settings) {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }

        suggestionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        for (i in 0 until 3) {
            val tv = TextView(this).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    val word = text?.toString() ?: return@setOnClickListener
                    if (word.isEmpty()) return@setOnClickListener
                    val (prev2, prev1) = getContextWordsBeforeCurrent(replacingCurrent = suggestionReplaceMode)
                    if (suggestionReplaceMode) {
                        replaceCurrentWord("$word ")
                    } else {
                        currentInputConnection?.commitText("$word ", 1)
                    }
                    predictor.learnSequence(prev2, prev1, word)
                    onFeedback()
                    updateTopBarState()
                }
            }
            suggestionBtns.add(tv)
            suggestionRow.addView(tv)
        }

        topBarHost.addView(toolbarRow)
        topBarHost.addView(suggestionRow)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        activePanel = PanelMode.KEYBOARD
        selectModeActive = false
        showKeyboardPanel()

        keyboardView.enterLabel = when ((info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "Tìm"
            EditorInfo.IME_ACTION_SEND -> "Gửi"
            EditorInfo.IME_ACTION_GO -> "Đi"
            EditorInfo.IME_ACTION_NEXT -> "Tiếp"
            EditorInfo.IME_ACTION_DONE -> "Xong"
            else -> ""
        }

        keyboardView.page = KeyboardPage.LETTERS
        updateAutoCap()
        keyboardView.refreshLayout()
        applyTheme()
    }

    private fun applyTheme() {
        val dp = resources.displayMetrics.density
        val palette = ThemeRegistry.resolve(prefs)
        rootContainer.setBackgroundColor(palette.background)
        topBarHost.setBackgroundColor(palette.toolbarBg)
        keyboardView.palette = palette

        toolbarIcons.forEach { iv ->
            iv.setColorFilter(palette.keyText, PorterDuff.Mode.SRC_IN)
        }
        langBadgeBtn.text = prefs.vietnameseMode.shortLabel
        langBadgeBtn.setTextColor(palette.hintText)
        langBadgeBtn.background = GradientDrawable().apply {
            setColor(palette.keyBg)
            cornerRadius = 13f * dp
            setStroke((1 * dp).toInt(), palette.keyBorder)
        }
        suggestionBtns.forEach { tv ->
            tv.setTextColor(palette.keyText)
        }
        updateTopBarState()
    }

    /**
     * Reads the last up to 3 words before the cursor directly from InputConnection.
     * Ensures chain prediction works seamlessly even when the user taps suggestions repeatedly!
     */
    private fun extractTrailingContext(): Triple<String, String, String> {
        val before = currentInputConnection?.getTextBeforeCursor(80, 0)?.toString() ?: return Triple("", "", "")
        if (before.isEmpty()) return Triple("", "", "")

        val endsWithSpace = before.last().isWhitespace()
        val words = mutableListOf<String>()
        val cur = StringBuilder()

        for (i in before.indices.reversed()) {
            val c = before[i]
            if (c.isLetter()) {
                cur.append(c)
            } else {
                if (cur.isNotEmpty()) {
                    words.add(cur.reverse().toString())
                    cur.clear()
                    if (words.size >= 3) break
                }
                // Stop context chain at sentence boundary
                if (c == '.' || c == '!' || c == '?' || c == '\n') break
            }
        }
        if (cur.isNotEmpty() && words.size < 3) {
            words.add(cur.reverse().toString())
        }

        return if (endsWithSpace) {
            // Current word is empty; prev1 = words[0], prev2 = words[1]
            val p1 = words.getOrElse(0) { "" }
            val p2 = words.getOrElse(1) { "" }
            Triple(p2, p1, "")
        } else {
            // Current word being typed = words[0]; prev1 = words[1], prev2 = words[2]
            val current = words.getOrElse(0) { "" }
            val p1 = words.getOrElse(1) { "" }
            val p2 = words.getOrElse(2) { "" }
            Triple(p2, p1, current)
        }
    }

    private fun getContextWordsBeforeCurrent(replacingCurrent: Boolean): Pair<String, String> {
        val (p2, p1, _) = extractTrailingContext()
        return p2 to p1
    }

    private fun updateTopBarState() {
        if (!prefs.showSuggestions || activePanel != PanelMode.KEYBOARD) {
            showToolbar()
            return
        }

        val (prev2, prev1, currentWord) = extractTrailingContext()

        // 1. User is typing a word -> prefix completion boosted by learned context
        if (currentWord.isNotEmpty()) {
            val suggestions = predictor.suggest(currentWord, prev2 = prev2, prev1 = prev1, limit = 3)
            if (suggestions.isNotEmpty()) {
                showSuggestions(suggestions, replaceCurrent = true)
                return
            }
        }

        // 2. Right after a Space -> chain next-word prediction (e.g. "lên " -> "hải" -> "thần" -> "đi")
        if (currentWord.isEmpty() && prev1.isNotEmpty()) {
            val nextWords = predictor.suggestNext(prev2 = prev2, prev1 = prev1, limit = 3)
            if (nextWords.isNotEmpty()) {
                showSuggestions(nextWords, replaceCurrent = false)
                return
            }
        }

        showToolbar()
    }

    private fun showToolbar() {
        if (toolbarRow.visibility != View.VISIBLE) toolbarRow.visibility = View.VISIBLE
        if (suggestionRow.visibility != View.GONE) suggestionRow.visibility = View.GONE
    }

    private fun showSuggestions(words: List<String>, replaceCurrent: Boolean) {
        suggestionReplaceMode = replaceCurrent
        for (i in 0 until 3) {
            val btn = suggestionBtns[i]
            if (i < words.size) {
                btn.text = words[i]
                btn.visibility = View.VISIBLE
            } else {
                btn.text = ""
                btn.visibility = View.INVISIBLE
            }
        }
        if (toolbarRow.visibility != View.GONE) toolbarRow.visibility = View.GONE
        if (suggestionRow.visibility != View.VISIBLE) suggestionRow.visibility = View.VISIBLE
    }

    private fun togglePanel(target: PanelMode) {
        activePanel = if (activePanel == target) PanelMode.KEYBOARD else target
        when (activePanel) {
            PanelMode.KEYBOARD -> showKeyboardPanel()
            PanelMode.EMOJI -> renderEmojiPanel()
            PanelMode.CLIPBOARD -> renderClipboardPanel()
            PanelMode.TEXT_EDIT -> renderTextEditPanel()
        }
        updateTopBarState()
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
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

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        row1.addView(makeActionBtn("Chọn hết") {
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

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        row2.addView(makeActionBtn("Đầu dòng") { sendNavigationKey(KeyEvent.KEYCODE_MOVE_HOME) })
        row2.addView(makeActionBtn("▲ Lên") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_UP) })
        row2.addView(makeActionBtn("Cuối dòng") { sendNavigationKey(KeyEvent.KEYCODE_MOVE_END) })
        row2.addView(makeActionBtn(if (selectModeActive) "Đang chọn" else "Chọn chữ", highlighted = selectModeActive) {
            selectModeActive = !selectModeActive
            renderTextEditPanel()
        })

        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        row3.addView(makeActionBtn("◀ Trái") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_LEFT) })
        row3.addView(makeActionBtn("▼ Xuống") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_DOWN) })
        row3.addView(makeActionBtn("Phải ▶") { sendNavigationKey(KeyEvent.KEYCODE_DPAD_RIGHT) })
        row3.addView(makeActionBtn("Xóa") { onBackspace() })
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

        KeyboardLayouts.emojiCategories.forEachIndexed { idx, (title, _) ->
            val tab = TextView(this).apply {
                text = title
                gravity = Gravity.CENTER
                setTextColor(if (idx == selectedEmojiCategory) palette.accentBg else palette.hintText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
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
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams((52 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT)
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
            setTypeface(null, Typeface.BOLD)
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
                    background = GradientDrawable().apply {
                        setColor(palette.keyBg)
                        cornerRadius = 8f * dp
                    }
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
                    text = if (clip.pinned) "Đã ghim" else "Ghim"
                    setTextColor(if (clip.pinned) palette.accentBg else palette.hintText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding((10 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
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
        val before = currentInputConnection?.getTextBeforeCursor(32, 0)?.toString() ?: return ""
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
                updateTopBarState()
                return
            }
        }

        if (text == "." || text == "!" || text == "?" || text == ",") {
            val (p2, p1, cur) = extractTrailingContext()
            if (cur.isNotEmpty()) {
                predictor.learnSequence(p2, p1, cur)
            }
        }

        ic.commitText(text, 1)
        if (text == "." || text == "!" || text == "?") {
            updateAutoCap()
        }
        updateTopBarState()
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!TextUtils.isEmpty(selected)) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        updateAutoCap()
        updateTopBarState()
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
        updateTopBarState()
    }

    override fun onSpace() {
        val ic = currentInputConnection ?: return
        val (prev2, prev1, currentWord) = extractTrailingContext()
        if (currentWord.isNotEmpty()) {
            predictor.learnSequence(prev2, prev1, currentWord)
        }

        val now = System.currentTimeMillis()
        if (prefs.doubleSpacePeriod && now - lastSpaceTime < 320L) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastSpaceTime = 0L
                updateAutoCap()
                updateTopBarState()
                return
            }
        }

        ic.commitText(" ", 1)
        lastSpaceTime = now
        updateAutoCap()
        updateTopBarState()
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        val (prev2, prev1, currentWord) = extractTrailingContext()
        if (currentWord.isNotEmpty()) {
            predictor.learnSequence(prev2, prev1, currentWord)
        }
        predictor.flushNow()

        val imeAction = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (imeAction != EditorInfo.IME_ACTION_NONE && imeAction != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(imeAction)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        updateAutoCap()
        updateTopBarState()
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
