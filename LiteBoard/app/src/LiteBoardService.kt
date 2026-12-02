package com.liteboard.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class LiteBoardService : InputMethodService(), KeyboardListener {

    private lateinit var prefs: Prefs
    private lateinit var predictor: WordPredictor
    private val clipboardStore = ClipboardStore()
    private var clipboardManager: ClipboardManager? = null

    // Off-UI-thread prediction executor so typing NEVER stutters or drops letters!
    private val suggestExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val suggestGen = AtomicInteger(0)
    private val translateExecutor = Executors.newSingleThreadExecutor()
    private val translateGen = AtomicInteger(0)
    private var translatePendingRunnable: Runnable? = null

    private lateinit var rootContainer: LinearLayout
    private lateinit var topBarContainer: LinearLayout
    private lateinit var menuToggleBtn: ImageView
    private lateinit var topContentHost: FrameLayout
    private lateinit var toolbarRow: LinearLayout
    private lateinit var suggestionRow: LinearLayout
    private lateinit var quickClipRow: LinearLayout
    private lateinit var quickClipIcon: ImageView
    private lateinit var quickClipLabel: TextView
    private lateinit var quickClipDismiss: TextView
    private lateinit var translateBar: LinearLayout
    private lateinit var translateSrcBtn: TextView
    private lateinit var translateSwapBtn: TextView
    private lateinit var translateDstBtn: TextView
    private lateinit var translatePreviewTv: TextView
    private lateinit var translateGoBtn: TextView
    private lateinit var translateCloseBtn: TextView
    private val toolbarIcons = mutableListOf<ImageView>()
    private val suggestionBtns = mutableListOf<TextView>()
    private val suggestionDividers = mutableListOf<View>()
    private lateinit var panelHost: FrameLayout
    private lateinit var keyboardView: LiteKeyboardView

    private var activePanel: PanelMode = PanelMode.KEYBOARD
    private var menuForcedOpen = false
    private var selectedEmojiCategory = 0
    private var lastSpaceTime = 0L
    private var selectModeActive = false
    private var suggestionReplaceMode = true

    // Quick-Paste Clipboard Chip state (shows strictly ONCE per newly copied text or image)
    private var quickClipItem: ClipItem? = null
    private var quickClipDismissedKey: String? = null
    private var lastSeenClipKey: String? = null
    private var lastSeenClipTimestamp: Long = -1L
    private var quickClipShownOnce: Boolean = false
    private val rawWordBuffer = StringBuilder()
    private var englishLockForCurrentWord: Boolean = false
    private var translateModeActive: Boolean = false
    private val translateBuffer = StringBuilder()

    // Active SwiftKey-style autocorrect state + 1-tap Backspace undo memory
    @Volatile private var pendingAutoCorrect: String? = null
    private var lastAutoRaw: String? = null
    private var lastAutoCommitted: String? = null

    private enum class PanelMode { KEYBOARD, EMOJI, CLIPBOARD, TEXT_EDIT }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard(showQuickChip = true)
    }

    private fun captureCurrentClipboard(showQuickChip: Boolean) {
        val clip = clipboardManager?.primaryClip ?: return
        if (clip.itemCount <= 0) return
        val desc = clip.description
        val item0 = clip.getItemAt(0)

        val uri = item0.uri
        val imageMime = (0 until (desc?.mimeTypeCount ?: 0))
            .mapNotNull { desc?.getMimeType(it) }
            .firstOrNull { it.startsWith("image/") }

        val captured: ClipItem? = if (uri != null && imageMime != null) {
            clipboardStore.addImageClip(uri, imageMime)
        } else {
            val text = item0.coerceToText(this)?.toString()
            clipboardStore.addTextClip(text)
        }

        if (captured != null) {
            val clipTs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                desc?.timestamp ?: 0L
            } else 0L
            val isBrandNew = (captured.key != lastSeenClipKey) ||
                (clipTs > 0L && clipTs != lastSeenClipTimestamp)
            if (showQuickChip) {
                lastSeenClipKey = captured.key
                if (clipTs > 0L) lastSeenClipTimestamp = clipTs
                if (isBrandNew && prefs.quickClipboardChip) {
                    quickClipItem = captured
                    quickClipDismissedKey = null
                    quickClipShownOnce = false
                }
            } else {
                val isStale = clipTs > 0L && (System.currentTimeMillis() - clipTs > 15_000L)
                if (isStale) {
                    lastSeenClipKey = captured.key
                    lastSeenClipTimestamp = clipTs
                }
            }
        }

        if (::rootContainer.isInitialized) {
            if (activePanel == PanelMode.CLIPBOARD) {
                renderClipboardPanel()
            } else {
                updateTopBarState()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        predictor = WordPredictor(this, prefs)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        captureCurrentClipboard(showQuickChip = false)
    }

    override fun onDestroy() {
        predictor.flushNow()
        suggestExecutor.shutdownNow()
        translateExecutor.shutdownNow()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::keyboardView.isInitialized) {
            keyboardView.refreshLayout()
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        captureCurrentClipboard(showQuickChip = true)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        consumeQuickClipIfShown()
        resetRawWordTracking()
        if (translateModeActive) exitTranslateMode(commitComposing = true)
        if (::keyboardView.isInitialized) keyboardView.dismissKeyPopup()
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

        topBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (44 * dp).toInt()
            )
            setPadding((4 * dp).toInt(), 0, (6 * dp).toInt(), 0)
        }

        menuToggleBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_grid_menu)
            visibility = View.GONE
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams((44 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener {
                onFeedback()
                if (activePanel != PanelMode.KEYBOARD) {
                    activePanel = PanelMode.KEYBOARD
                    showKeyboardPanel()
                    menuForcedOpen = true
                } else {
                    menuForcedOpen = !menuForcedOpen
                }
                updateTopBarState()
            }
        }

        topContentHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }

        buildCachedTopBarViews(dp)

        topBarContainer.addView(menuToggleBtn)
        topBarContainer.addView(topContentHost)

        panelHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        keyboardView = LiteKeyboardView(this, prefs, this)
        panelHost.addView(keyboardView)

        buildTranslateBar(dp)
        rootContainer.addView(topBarContainer)
        rootContainer.addView(translateBar)
        rootContainer.addView(panelHost)

        applyTheme()
        return rootContainer
    }

    private fun buildCachedTopBarViews(dp: Float) {
        toolbarIcons.clear()
        suggestionBtns.clear()
        suggestionDividers.clear()

        // 1. Toolbar icons row
        toolbarRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        fun addIconBtn(resId: Int, onClick: () -> Unit) {
            val iv = ImageView(this).apply {
                setImageResource(resId)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding((6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt())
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
        addIconBtn(R.drawable.ic_translate) { toggleTranslateMode() }
        addIconBtn(R.drawable.ic_palette) {
            prefs.themeId = ThemeRegistry.nextThemeId(prefs.themeId)
            applyTheme()
        }
        addIconBtn(R.drawable.ic_onehand) {
            prefs.cycleOneHandMode()
            keyboardView.refreshLayout()
        }

        addIconBtn(R.drawable.ic_settings) {
            val intent = Intent(this, SettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }

        // 2. Suggestions strip
        suggestionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        for (i in 0 until 3) {
            if (i > 0) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams((1 * dp).toInt(), (20 * dp).toInt())
                }
                suggestionDividers.add(divider)
                suggestionRow.addView(divider)
            }
            val tv = TextView(this).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(0, (34 * dp).toInt(), 1f).apply {
                    marginStart = (3 * dp).toInt()
                    marginEnd = (3 * dp).toInt()
                }
                setOnClickListener {
                    val word = text?.toString() ?: return@setOnClickListener
                    if (word.isEmpty()) return@setOnClickListener
                    clearUndoState()
                    val (prev2, prev1, _) = extractTrailingContext()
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

        // 3. Quick Clipboard Paste Chip (Text or Image) right on the top toolbar!
        quickClipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val chipPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (34 * dp).toInt(), 1f)
            setOnClickListener {
                val clip = quickClipItem ?: return@setOnClickListener
                onFeedback()
                pasteClipItem(clip)
                quickClipDismissedKey = clip.key
                quickClipItem = null
                updateTopBarState()
            }
        }

        quickClipIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_clipboard)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams((18 * dp).toInt(), (18 * dp).toInt()).apply {
                marginEnd = (8 * dp).toInt()
            }
        }

        quickClipLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        chipPill.addView(quickClipIcon)
        chipPill.addView(quickClipLabel)

        quickClipDismiss = TextView(this).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams((34 * dp).toInt(), (34 * dp).toInt()).apply {
                marginStart = (4 * dp).toInt()
            }
            setOnClickListener {
                onFeedback()
                quickClipDismissedKey = quickClipItem?.key
                quickClipItem = null
                updateTopBarState()
            }
        }

        quickClipRow.addView(chipPill)
        quickClipRow.addView(quickClipDismiss)

        topContentHost.addView(toolbarRow)
        topContentHost.addView(suggestionRow)
        topContentHost.addView(quickClipRow)
    }

    private fun pasteClipItem(clip: ClipItem) {
        val ic = currentInputConnection ?: return
        if (clip.isImage && clip.imageUri != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                try {
                    val desc = ClipDescription("LiteBoard Image", arrayOf(clip.mimeType))
                    val info = InputContentInfo(clip.imageUri, desc, null)
                    val ok = ic.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
                    if (!ok) {
                        Toast.makeText(this, "Ô nhập này không hỗ trợ dán ảnh trực tiếp.", Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(this, "Không thể dán ảnh vào ứng dụng này.", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "Cần Android 7.1+ để dán ảnh trực tiếp.", Toast.LENGTH_SHORT).show()
            }
        } else if (clip.text.isNotEmpty()) {
            ic.commitText(clip.text, 1)
        }
    }

    private fun hasActiveQuickClip(): Boolean {
        if (!prefs.quickClipboardChip) return false
        val item = quickClipItem ?: return false
        if (item.key == quickClipDismissedKey) return false
        val ageMs = System.currentTimeMillis() - item.timestampMs
        if (ageMs > 90_000L) {
            quickClipItem = null
            return false
        }
        return true
    }

    private fun consumeQuickClipIfShown() {
        if (quickClipShownOnce) {
            quickClipDismissedKey = quickClipItem?.key ?: quickClipDismissedKey
            quickClipItem = null
            quickClipShownOnce = false
        }
    }

    private fun buildTranslateBar(dp: Float) {
        translateBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (44 * dp).toInt()
            )
        }

        fun makeLangPill(initial: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = initial
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding((7 * dp).toInt(), (4 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    (28 * dp).toInt()
                )
                setOnClickListener {
                    onFeedback()
                    onClick()
                }
            }
        }

        translateSrcBtn = makeLangPill(TranslateClient.shortLabel(prefs.translateSourceLang)) {
            prefs.translateSourceLang = TranslateClient.nextLang(prefs.translateSourceLang, prefs.translateTargetLang)
            translateSrcBtn.text = TranslateClient.shortLabel(prefs.translateSourceLang)
            if (translateBuffer.isNotEmpty()) scheduleLiveTranslation(delayMs = 50L)
        }
        translateSwapBtn = TextView(this).apply {
            text = "⇄"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding((5 * dp).toInt(), 0, (5 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                onFeedback()
                val tmp = prefs.translateSourceLang
                prefs.translateSourceLang = prefs.translateTargetLang
                prefs.translateTargetLang = tmp
                translateSrcBtn.text = TranslateClient.shortLabel(prefs.translateSourceLang)
                translateDstBtn.text = TranslateClient.shortLabel(prefs.translateTargetLang)
                if (translateBuffer.isNotEmpty()) scheduleLiveTranslation(delayMs = 50L)
            }
        }
        translateDstBtn = makeLangPill(TranslateClient.shortLabel(prefs.translateTargetLang)) {
            prefs.translateTargetLang = TranslateClient.nextLang(prefs.translateTargetLang, prefs.translateSourceLang)
            translateDstBtn.text = TranslateClient.shortLabel(prefs.translateTargetLang)
            if (translateBuffer.isNotEmpty()) scheduleLiveTranslation(delayMs = 50L)
        }

        translatePreviewTv = TextView(this).apply {
            text = "Gõ để dịch trực tiếp..."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (32 * dp).toInt(), 1f).apply {
                marginStart = (6 * dp).toInt()
                marginEnd = (4 * dp).toInt()
            }
        }

        translateGoBtn = TextView(this).apply {
            text = "Dịch"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding((9 * dp).toInt(), (4 * dp).toInt(), (9 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (30 * dp).toInt()
            )
            setOnClickListener {
                onFeedback()
                if (translateBuffer.isNotEmpty()) {
                    scheduleLiveTranslation(delayMs = 0L)
                } else {
                    val selected = currentInputConnection?.getSelectedText(0)?.toString()?.trim().orEmpty()
                    if (selected.isNotEmpty()) {
                        translateBuffer.clear()
                        translateBuffer.append(selected)
                        updateTranslatePreview()
                        scheduleLiveTranslation(delayMs = 0L)
                    }
                }
            }
        }

        translateCloseBtn = TextView(this).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding((6 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                onFeedback()
                exitTranslateMode(commitComposing = true)
            }
        }

        translateBar.addView(translateSrcBtn)
        translateBar.addView(translateSwapBtn)
        translateBar.addView(translateDstBtn)
        translateBar.addView(translatePreviewTv)
        translateBar.addView(translateGoBtn)
        translateBar.addView(translateCloseBtn)
    }

    private fun toggleTranslateMode() {
        if (translateModeActive) {
            exitTranslateMode(commitComposing = true)
        } else {
            enterTranslateMode()
        }
    }

    private fun enterTranslateMode() {
        activePanel = PanelMode.KEYBOARD
        showKeyboardPanel()
        translateModeActive = true
        translateBuffer.clear()
        translateSrcBtn.text = TranslateClient.shortLabel(prefs.translateSourceLang)
        translateDstBtn.text = TranslateClient.shortLabel(prefs.translateTargetLang)
        translateBar.visibility = View.VISIBLE
        menuForcedOpen = false

        val selected = currentInputConnection?.getSelectedText(0)?.toString()?.trim().orEmpty()
        if (selected.isNotEmpty()) {
            translateBuffer.append(selected)
            updateTranslatePreview()
            scheduleLiveTranslation(delayMs = 0L)
        } else {
            updateTranslatePreview()
        }
    }

    private fun exitTranslateMode(commitComposing: Boolean) {
        translatePendingRunnable?.let { mainHandler.removeCallbacks(it) }
        translatePendingRunnable = null
        translateGen.incrementAndGet()
        if (commitComposing && translateModeActive) {
            currentInputConnection?.finishComposingText()
        }
        translateModeActive = false
        translateBuffer.clear()
        if (::translateBar.isInitialized) {
            translateBar.visibility = View.GONE
        }
        updateTopBarState()
    }

    private fun updateTranslatePreview(statusSuffix: String = "") {
        if (!::translatePreviewTv.isInitialized) return
        val palette = ThemeRegistry.resolve(prefs)
        val raw = translateBuffer.toString()
        if (raw.isEmpty()) {
            translatePreviewTv.text = "Gõ để dịch trực tiếp..."
            translatePreviewTv.setTextColor(palette.hintText)
        } else {
            translatePreviewTv.text = if (statusSuffix.isEmpty()) raw else "$raw $statusSuffix"
            translatePreviewTv.setTextColor(palette.keyText)
        }
    }

    private fun scheduleLiveTranslation(delayMs: Long = 520L) {
        translatePendingRunnable?.let { mainHandler.removeCallbacks(it) }
        val textSnapshot = translateBuffer.toString().trim()
        if (textSnapshot.isEmpty()) {
            currentInputConnection?.setComposingText("", 1)
            updateTranslatePreview()
            return
        }
        val gen = translateGen.incrementAndGet()
        val runnable = Runnable {
            if (!translateModeActive || gen != translateGen.get()) return@Runnable
            updateTranslatePreview("…")
            val srcLang = prefs.translateSourceLang
            val dstLang = prefs.translateTargetLang
            val email = prefs.myMemoryEmail
            translateExecutor.execute {
                val res = TranslateClient.translate(textSnapshot, srcLang, dstLang, email)
                mainHandler.post {
                    if (!translateModeActive || gen != translateGen.get()) return@post
                    if (res.translated != null) {
                        currentInputConnection?.setComposingText(res.translated, 1)
                        updateTranslatePreview()
                    } else if (res.error != null) {
                        updateTranslatePreview()
                        Toast.makeText(this@LiteBoardService, res.error, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        translatePendingRunnable = runnable
        if (delayMs <= 0L) {
            mainHandler.post(runnable)
        } else {
            mainHandler.postDelayed(runnable, delayMs)
        }
    }

    private fun resetRawWordTracking() {
        rawWordBuffer.clear()
        englishLockForCurrentWord = false
    }

    private fun clearUndoState() {
        lastAutoRaw = null
        lastAutoCommitted = null
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        activePanel = PanelMode.KEYBOARD
        menuForcedOpen = false
        selectModeActive = false
        pendingAutoCorrect = null
        clearUndoState()
        showKeyboardPanel()

        consumeQuickClipIfShown()
        resetRawWordTracking()
        if (translateModeActive) exitTranslateMode(commitComposing = false)
        // Check immediately AND again after 140ms once Android 10-15 IME window gains clipboard focus
        captureCurrentClipboard(showQuickChip = true)
        mainHandler.postDelayed({ captureCurrentClipboard(showQuickChip = true) }, 140L)

        keyboardView.enterLabel = when ((info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "Tìm"
            EditorInfo.IME_ACTION_SEND -> "Gửi"
            EditorInfo.IME_ACTION_GO -> "Đi"
            EditorInfo.IME_ACTION_NEXT -> "Tiếp"
            EditorInfo.IME_ACTION_DONE -> "Xong"
            else -> ""
        }

        val inputClass = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
        keyboardView.page = when (inputClass) {
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME -> KeyboardPage.NUMPAD
            else -> KeyboardPage.LETTERS
        }

        updateAutoCap()
        keyboardView.refreshLayout()
        applyTheme()
    }

    private fun applyTheme() {
        val dp = resources.displayMetrics.density
        val palette = ThemeRegistry.resolve(prefs)
        rootContainer.setBackgroundColor(palette.background)
        topBarContainer.setBackgroundColor(palette.toolbarBg)
        keyboardView.palette = palette

        menuToggleBtn.setColorFilter(
            if (menuForcedOpen) palette.accentBg else palette.keyText,
            PorterDuff.Mode.SRC_IN
        )
        toolbarIcons.forEach { iv ->
            iv.setColorFilter(palette.keyText, PorterDuff.Mode.SRC_IN)
        }
        suggestionDividers.forEach { div ->
            div.setBackgroundColor(palette.keyBorder)
        }
        // Style Quick Clipboard Chip
        (quickClipRow.getChildAt(0) as? LinearLayout)?.background = GradientDrawable().apply {
            setColor(palette.keyBg)
            cornerRadius = 17f * dp
            setStroke((1.2f * dp).toInt(), palette.accentBg)
        }
        quickClipIcon.setColorFilter(palette.accentBg, PorterDuff.Mode.SRC_IN)
        quickClipLabel.setTextColor(palette.keyText)
        quickClipDismiss.setTextColor(palette.hintText)

        if (::translateBar.isInitialized) {
            translateBar.setBackgroundColor(palette.toolbarBg)
            translateSrcBtn.background = GradientDrawable().apply {
                setColor(palette.specialKeyBg)
                cornerRadius = 8f * dp
            }
            translateSrcBtn.setTextColor(palette.keyText)
            translateDstBtn.background = GradientDrawable().apply {
                setColor(palette.specialKeyBg)
                cornerRadius = 8f * dp
            }
            translateDstBtn.setTextColor(palette.keyText)
            translateSwapBtn.setTextColor(palette.accentBg)
            translatePreviewTv.background = GradientDrawable().apply {
                setColor(palette.keyBg)
                cornerRadius = 10f * dp
                setStroke((1f * dp).toInt(), palette.keyBorder)
            }
            translatePreviewTv.setTextColor(if (translateBuffer.isEmpty()) palette.hintText else palette.keyText)
            translateGoBtn.background = GradientDrawable().apply {
                setColor(palette.accentBg)
                cornerRadius = 9f * dp
            }
            translateGoBtn.setTextColor(palette.accentText)
            translateCloseBtn.setTextColor(palette.hintText)
        }

        updateTopBarState()
    }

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
                if (c == '.' || c == '!' || c == '?' || c == '\n') break
            }
        }
        if (cur.isNotEmpty() && words.size < 3) {
            words.add(cur.reverse().toString())
        }

        return if (endsWithSpace) {
            val p1 = words.getOrElse(0) { "" }
            val p2 = words.getOrElse(1) { "" }
            Triple(p2, p1, "")
        } else {
            val current = words.getOrElse(0) { "" }
            val p1 = words.getOrElse(1) { "" }
            val p2 = words.getOrElse(2) { "" }
            Triple(p2, p1, current)
        }
    }

    /**
     * Async prediction dispatch: reads context cleanly, computes fuzzy/dictionary matches
     * on background executor so typing latency stays 0ms with ZERO dropped keys!
     */
    private fun updateTopBarState() {
        val palette = ThemeRegistry.resolve(prefs)
        menuToggleBtn.setColorFilter(
            if (menuForcedOpen) palette.accentBg else palette.keyText,
            PorterDuff.Mode.SRC_IN
        )

        if (menuForcedOpen || activePanel != PanelMode.KEYBOARD) {
            pendingAutoCorrect = null
            showToolbar()
            return
        }

        // On Numpad (e.g. OTP entry), still show Quick Clipboard Chip if available!
        if (keyboardView.page == KeyboardPage.NUMPAD) {
            pendingAutoCorrect = null
            if (hasActiveQuickClip()) showQuickClipChip() else showToolbar()
            return
        }

        val (prev2, prev1, currentWord) = extractTrailingContext()

        // If user hasn't started typing a word and has a fresh copied text/image -> show 1-tap Quick-Paste Chip!
        if (currentWord.isEmpty() && hasActiveQuickClip()) {
            pendingAutoCorrect = null
            showQuickClipChip()
            return
        }

        if (!prefs.showSuggestions) {
            pendingAutoCorrect = null
            showToolbar()
            return
        }

        val gen = suggestGen.incrementAndGet()
        suggestExecutor.execute {
            if (prefs.dynamicHitboxEnabled) {
                keyboardView.nextCharBoosts = predictor.predictNextCharBoosts(currentWord, prefs.vietnameseMode)
            } else if (keyboardView.nextCharBoosts.isNotEmpty()) {
                keyboardView.nextCharBoosts = emptyMap()
            }
            val res: SuggestionResult
            val replaceMode: Boolean
            if (currentWord.isNotEmpty()) {
                res = predictor.suggestWithAutocorrect(currentWord, prev2 = prev2, prev1 = prev1)
                replaceMode = true
            } else if (prev1.isNotEmpty()) {
                res = predictor.suggestNext(prev2 = prev2, prev1 = prev1, limit = 3)
                replaceMode = false
            } else {
                res = SuggestionResult(emptyList())
                replaceMode = false
            }

            mainHandler.post {
                if (gen != suggestGen.get() || menuForcedOpen || activePanel != PanelMode.KEYBOARD) return@post
                pendingAutoCorrect = if (replaceMode) res.autoCorrectWord else null
                if (res.slots.isNotEmpty()) {
                    showSuggestions(res, replaceCurrent = replaceMode, palette = ThemeRegistry.resolve(prefs))
                } else {
                    showToolbar()
                }
            }
        }
    }

    private fun showToolbar() {
        menuToggleBtn.visibility = View.GONE
        toolbarRow.visibility = View.VISIBLE
        suggestionRow.visibility = View.GONE
        quickClipRow.visibility = View.GONE
    }

    private fun showQuickClipChip() {
        val item = quickClipItem ?: run { showToolbar(); return }
        if (item.isImage) {
            quickClipIcon.setImageResource(R.drawable.ic_image)
            quickClipLabel.text = "Dán ảnh vừa sao chép"
        } else {
            quickClipIcon.setImageResource(R.drawable.ic_clipboard)
            quickClipLabel.text = item.text.replace('\n', ' ')
        }
        quickClipShownOnce = true
        menuToggleBtn.visibility = View.GONE
        toolbarRow.visibility = View.GONE
        suggestionRow.visibility = View.GONE
        quickClipRow.visibility = View.VISIBLE
    }

    private fun showSuggestions(res: SuggestionResult, replaceCurrent: Boolean, palette: ThemePalette) {
        val dp = resources.displayMetrics.density
        suggestionReplaceMode = replaceCurrent

        for (i in 0 until 3) {
            val btn = suggestionBtns[i]
            if (i < res.slots.size) {
                btn.text = res.slots[i]
                btn.visibility = View.VISIBLE
                val isHighlighted = (i == res.highlightIndex)
                if (isHighlighted) {
                    btn.setTypeface(null, Typeface.BOLD)
                    btn.setTextColor(palette.keyText)
                    btn.background = GradientDrawable().apply {
                        setColor(palette.keyBg)
                        cornerRadius = 10f * dp
                        setStroke((1.5f * dp).toInt(), palette.accentBg)
                    }
                } else {
                    btn.setTypeface(null, Typeface.NORMAL)
                    btn.setTextColor(if (res.highlightIndex >= 0 && i == 0) palette.hintText else palette.keyText)
                    btn.background = null
                }
            } else {
                btn.text = ""
                btn.visibility = View.INVISIBLE
                btn.background = null
            }
        }
        for (i in suggestionDividers.indices) {
            suggestionDividers[i].visibility = if (i + 1 < res.slots.size && res.highlightIndex < 0) View.VISIBLE else View.INVISIBLE
        }
        menuToggleBtn.visibility = View.VISIBLE
        toolbarRow.visibility = View.GONE
        quickClipRow.visibility = View.GONE
        suggestionRow.visibility = View.VISIBLE
    }

    private fun togglePanel(target: PanelMode) {
        keyboardView.dismissKeyPopup()
        activePanel = if (activePanel == target) PanelMode.KEYBOARD else target
        if (activePanel == PanelMode.KEYBOARD) {
            menuForcedOpen = false
        }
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
        val panelHeight = (242 * dp).toInt()

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (30 * dp).toInt()).apply {
                bottomMargin = (6 * dp).toInt()
            }
        }
        header.addView(TextView(this).apply {
            text = "Chỉnh sửa văn bản"
            setTextColor(palette.hintText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "ABC"
            setTextColor(palette.accentText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(palette.accentBg)
                cornerRadius = 14f * dp
            }
            setPadding((14 * dp).toInt(), (4 * dp).toInt(), (14 * dp).toInt(), (4 * dp).toInt())
            setOnClickListener {
                onFeedback()
                selectModeActive = false
                togglePanel(PanelMode.KEYBOARD)
            }
        })
        outer.addView(header)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        fun padBtn(label: String, textSp: Float = 16f, highlighted: Boolean = false, subtle: Boolean = false, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                maxLines = 1
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
                if (highlighted) setTypeface(null, Typeface.BOLD)
                setTextColor(
                    when {
                        highlighted -> palette.accentText
                        subtle -> palette.hintText
                        else -> palette.keyText
                    }
                )
                background = GradientDrawable().apply {
                    setColor(
                        when {
                            highlighted -> palette.accentBg
                            subtle -> palette.specialKeyBg
                            else -> palette.keyBg
                        }
                    )
                    cornerRadius = 10f * dp
                    setStroke((1 * dp).toInt(), palette.keyBorder)
                }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins((3.5f * dp).toInt(), (3.5f * dp).toInt(), (3.5f * dp).toInt(), (3.5f * dp).toInt())
                }
                setOnClickListener {
                    onFeedback()
                    onClick()
                }
            }
        }

        val dpadCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f).apply {
                marginEnd = (6 * dp).toInt()
            }
        }

        val dRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        dRow1.addView(padBtn("⇤", 16f, subtle = true) { sendNavigationKey(KeyEvent.KEYCODE_MOVE_HOME) })
        dRow1.addView(padBtn("▲", 15f) { sendNavigationKey(KeyEvent.KEYCODE_DPAD_UP) })
        dRow1.addView(padBtn("⇥", 16f, subtle = true) { sendNavigationKey(KeyEvent.KEYCODE_MOVE_END) })

        val dRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        dRow2.addView(padBtn("◀", 15f) { sendNavigationKey(KeyEvent.KEYCODE_DPAD_LEFT) })
        dRow2.addView(padBtn("Chọn", 13.5f, highlighted = selectModeActive) {
            selectModeActive = !selectModeActive
            renderTextEditPanel()
        })
        dRow2.addView(padBtn("▶", 15f) { sendNavigationKey(KeyEvent.KEYCODE_DPAD_RIGHT) })

        val dRow3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        dRow3.addView(padBtn("↩", 16f, subtle = true) {
            currentInputConnection?.performContextMenuAction(android.R.id.undo)
        })
        dRow3.addView(padBtn("▼", 15f) { sendNavigationKey(KeyEvent.KEYCODE_DPAD_DOWN) })
        dRow3.addView(padBtn("⌫", 16f, subtle = true) { onBackspace() })

        dpadCol.addView(dRow1)
        dpadCol.addView(dRow2)
        dpadCol.addView(dRow3)

        val actionsCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }

        fun sideActionBtn(label: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                maxLines = 1
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(palette.keyText)
                background = GradientDrawable().apply {
                    setColor(palette.specialKeyBg)
                    cornerRadius = 10f * dp
                    setStroke((1 * dp).toInt(), palette.keyBorder)
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    setMargins((2 * dp).toInt(), (3.5f * dp).toInt(), (2 * dp).toInt(), (3.5f * dp).toInt())
                }
                setOnClickListener {
                    onFeedback()
                    onClick()
                }
            }
        }

        actionsCol.addView(sideActionBtn("Chọn tất cả") {
            currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
        })
        actionsCol.addView(sideActionBtn("Sao chép") {
            currentInputConnection?.performContextMenuAction(android.R.id.copy)
        })
        actionsCol.addView(sideActionBtn("Cắt") {
            currentInputConnection?.performContextMenuAction(android.R.id.cut)
        })
        actionsCol.addView(sideActionBtn("Dán") {
            currentInputConnection?.performContextMenuAction(android.R.id.paste)
        })

        body.addView(dpadCol)
        body.addView(actionsCol)
        outer.addView(body)

        panelHost.removeAllViews()
        panelHost.addView(outer)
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
        val panelHeight = (252 * dp).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight)
        }

        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(palette.toolbarBg)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (38 * dp).toInt())
        }

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((4 * dp).toInt(), 0, (4 * dp).toInt(), 0)
        }

        KeyboardLayouts.emojiCategories.forEachIndexed { idx, (title, _) ->
            val selected = idx == selectedEmojiCategory
            val tab = TextView(this).apply {
                text = title
                gravity = Gravity.CENTER
                maxLines = 1
                setTextColor(if (selected) palette.accentText else palette.hintText)
                if (selected) setTypeface(null, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                background = if (selected) {
                    GradientDrawable().apply {
                        setColor(palette.accentBg)
                        cornerRadius = 14f * dp
                    }
                } else null
                setPadding((11 * dp).toInt(), (5 * dp).toInt(), (11 * dp).toInt(), (5 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (4 * dp).toInt()
                }
                setOnClickListener {
                    selectedEmojiCategory = idx
                    renderEmojiPanel()
                }
            }
            tabRow.addView(tab)
        }
        tabScroll.addView(tabRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val grid = GridLayout(this).apply {
            columnCount = 8
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
        }

        val emojis = KeyboardLayouts.emojiCategories[selectedEmojiCategory].second
        emojis.forEach { emoji ->
            val cell = TextView(this).apply {
                text = emoji
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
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

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.toolbarBg)
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (42 * dp).toInt())
        }

        bottomBar.addView(TextView(this).apply {
            text = "ABC"
            setTextColor(palette.accentText)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = GradientDrawable().apply {
                setColor(palette.accentBg)
                cornerRadius = 16f * dp
            }
            layoutParams = LinearLayout.LayoutParams((62 * dp).toInt(), (32 * dp).toInt())
            setOnClickListener {
                onFeedback()
                togglePanel(PanelMode.KEYBOARD)
            }
        })

        bottomBar.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })

        bottomBar.addView(TextView(this).apply {
            text = "⌫"
            setTextColor(palette.keyText)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            background = GradientDrawable().apply {
                setColor(palette.keyBg)
                cornerRadius = 16f * dp
            }
            layoutParams = LinearLayout.LayoutParams((56 * dp).toInt(), (32 * dp).toInt())
            setOnClickListener {
                onFeedback()
                onBackspace()
            }
        })

        container.addView(tabScroll)
        container.addView(scroll)
        container.addView(bottomBar)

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
                    text = if (clip.isImage) "[Ảnh] Dán hình ảnh đã sao chép" else clip.text
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(palette.keyText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        pasteClipItem(clip)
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
                        clipboardStore.togglePin(clip.key)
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
        ic.beginBatchEdit()
        try {
            if (current.isNotEmpty()) {
                ic.deleteSurroundingText(current.length, 0)
            }
            ic.commitText(replacement, 1)
        } finally {
            ic.endBatchEdit()
        }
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

    /**
     * ZERO-DROP FAST TYPING:
     * - When no Vietnamese diacritic transformation happens (transformed == currentWord + ch),
     *   commits the single char directly with NO deleteSurroundingText race!
     * - When a transformation DOES happen, wraps delete + commit atomically inside beginBatchEdit/endBatchEdit!
     */
    override fun onKeyChar(text: String) {
        consumeQuickClipIfShown()
        val ic = currentInputConnection ?: return
        menuForcedOpen = false
        clearUndoState()

        if (translateModeActive) {
            if (text.length == 1 && prefs.vietnameseMode != VietnameseMode.OFF && keyboardView.page == KeyboardPage.LETTERS) {
                val ch = text[0]
                val bufStr = translateBuffer.toString()
                val lastSpace = bufStr.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
                val trailingWord = if (lastSpace >= 0) bufStr.substring(lastSpace + 1) else bufStr
                if (trailingWord.isNotEmpty()) {
                    val transformed = VietnameseEngine.processChar(trailingWord, ch, prefs.vietnameseMode)
                    translateBuffer.delete(translateBuffer.length - trailingWord.length, translateBuffer.length)
                    translateBuffer.append(transformed)
                } else {
                    translateBuffer.append(text)
                }
            } else {
                translateBuffer.append(text)
            }
            updateTranslatePreview()
            scheduleLiveTranslation()
            return
        }

        if (text.length == 1 && prefs.vietnameseMode != VietnameseMode.OFF && keyboardView.page == KeyboardPage.LETTERS) {
            val ch = text[0]
            val currentWord = getCurrentWordBeforeCursor()

            if (ch.isLetter()) {
                if (currentWord.isEmpty()) {
                    resetRawWordTracking()
                } else if (rawWordBuffer.isEmpty() || (englishLockForCurrentWord && !currentWord.equals(rawWordBuffer.toString(), ignoreCase = true))) {
                    resetRawWordTracking()
                    rawWordBuffer.append(currentWord)
                }
                rawWordBuffer.append(ch)

                if (englishLockForCurrentWord) {
                    ic.commitText(text, 1)
                    updateTopBarState()
                    return
                }
            } else if (prefs.vietnameseMode != VietnameseMode.VNI || !ch.isDigit()) {
                resetRawWordTracking()
            }

            val lower = ch.lowercaseChar()
            val isPossibleModifier = when (prefs.vietnameseMode) {
                VietnameseMode.TELEX -> lower in "sfrxzaeowd" || lower == 'j'
                VietnameseMode.VNI -> lower in "0123456789"
                VietnameseMode.OFF -> false
            }

            val candidateWord = if (isPossibleModifier && currentWord.isNotEmpty()) {
                VietnameseEngine.processChar(currentWord, ch, prefs.vietnameseMode)
            } else {
                currentWord + ch
            }

            // Telex Undo detection (e.g. "dơ" + 'w' -> "dow", "dơn" + 'w' -> "down", "tê" + 'e' -> "tee"):
            // Never let SmartEnglishDetect overwrite a Telex undo with the duplicate raw undo key ("doww"/"downw")!
            val isTelexUndo = isPossibleModifier && currentWord.isNotEmpty() &&
                candidateWord != currentWord + ch &&
                candidateWord.length == currentWord.length + 1 &&
                candidateWord.endsWith(ch, ignoreCase = true)

            if (isTelexUndo) {
                val rawStr = rawWordBuffer.toString()
                val rawLo = rawStr.lowercase()
                val isEnDouble = prefs.smartEnglishDetect && (
                    predictor.isEnglishWord(rawLo) ||
                    (rawLo.length >= 3 && predictor.isEnglishPrefix(rawLo) && lower in "sfr")
                )
                val restored = if (isEnDouble) {
                    rawStr
                } else {
                    val prevRaw = if (rawWordBuffer.length >= 2) rawWordBuffer.substring(0, rawWordBuffer.length - 1) else ""
                    if (prevRaw.length == candidateWord.length && !prevRaw.equals(currentWord, ignoreCase = true)) {
                        prevRaw
                    } else {
                        candidateWord
                    }
                }
                rawWordBuffer.clear()
                rawWordBuffer.append(restored)
                englishLockForCurrentWord = true
                ic.beginBatchEdit()
                try {
                    ic.deleteSurroundingText(currentWord.length, 0)
                    ic.commitText(restored, 1)
                } finally {
                    ic.endBatchEdit()
                }
                updateTopBarState()
                return
            }

            if (prefs.smartEnglishDetect && ch.isLetter() && rawWordBuffer.length >= 2) {
                val rawStr = rawWordBuffer.toString()
                val rawDiffers = !rawStr.equals(candidateWord, ignoreCase = true)
                val isProtectedVnShorthand = predictor.isKnownShorthand(candidateWord) ||
                    rawStr.lowercase().startsWith("dd")
                val isVnDoubleTailTypo = currentWord.isNotEmpty() &&
                    predictor.hasVietnameseDiacritics(currentWord) &&
                    currentWord.lowercase().endsWith(lower) &&
                    !predictor.isEnglishPrefix(rawStr)
                if (rawDiffers && !isProtectedVnShorthand && !isVnDoubleTailTypo) {
                    val invalidVn = !predictor.isValidVietnameseSyllable(candidateWord)
                    val exactEn = rawStr.length >= 4 && predictor.isEnglishWord(rawStr) && !predictor.isKnownWord(candidateWord)
                    if (invalidVn || exactEn) {
                        englishLockForCurrentWord = true
                        ic.beginBatchEdit()
                        try {
                            if (currentWord.isNotEmpty()) {
                                ic.deleteSurroundingText(currentWord.length, 0)
                            }
                            ic.commitText(rawStr, 1)
                        } finally {
                            ic.endBatchEdit()
                        }
                        updateTopBarState()
                        return
                    }
                }
            }

            if (candidateWord != currentWord + ch) {
                ic.beginBatchEdit()
                try {
                    ic.deleteSurroundingText(currentWord.length, 0)
                    ic.commitText(candidateWord, 1)
                } finally {
                    ic.endBatchEdit()
                }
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
        consumeQuickClipIfShown()
        val ic = currentInputConnection ?: return
        menuForcedOpen = false

        if (translateModeActive) {
            if (translateBuffer.isNotEmpty()) {
                translateBuffer.deleteCharAt(translateBuffer.length - 1)
                updateTranslatePreview()
                scheduleLiveTranslation()
            } else {
                ic.deleteSurroundingText(1, 0)
            }
            return
        }

        val undoRaw = lastAutoRaw
        val undoCommitted = lastAutoCommitted
        if (undoRaw != null && undoCommitted != null) {
            val checkLen = undoCommitted.length + 1
            val before = ic.getTextBeforeCursor(checkLen, 0)?.toString() ?: ""
            if (before == "$undoCommitted ") {
                ic.beginBatchEdit()
                try {
                    ic.deleteSurroundingText(checkLen, 0)
                    ic.commitText(undoRaw, 1)
                } finally {
                    ic.endBatchEdit()
                }
                clearUndoState()
                updateTopBarState()
                return
            }
            clearUndoState()
        }

        val selected = ic.getSelectedText(0)
        if (!TextUtils.isEmpty(selected)) {
            ic.commitText("", 1)
            resetRawWordTracking()
        } else {
            ic.deleteSurroundingText(1, 0)
            // Always unlock English mode on Backspace so fixing a typo (e.g. muuu -> muo) immediately restores Telex!
            englishLockForCurrentWord = false
            val remaining = getCurrentWordBeforeCursor()
            if (remaining.isEmpty()) {
                rawWordBuffer.clear()
            } else if (rawWordBuffer.length > remaining.length) {
                rawWordBuffer.setLength(remaining.length)
            } else if (rawWordBuffer.isEmpty()) {
                rawWordBuffer.append(remaining)
            }
        }
        updateAutoCap()
        updateTopBarState()
    }

    override fun onDeleteWord() {
        val ic = currentInputConnection ?: return
        menuForcedOpen = false
        clearUndoState()

        if (translateModeActive && translateBuffer.isNotEmpty()) {
            while (translateBuffer.isNotEmpty() && translateBuffer.last().isWhitespace()) {
                translateBuffer.deleteCharAt(translateBuffer.length - 1)
            }
            while (translateBuffer.isNotEmpty() && !translateBuffer.last().isWhitespace()) {
                translateBuffer.deleteCharAt(translateBuffer.length - 1)
            }
            updateTranslatePreview()
            scheduleLiveTranslation()
            return
        }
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
        resetRawWordTracking()
        updateTopBarState()
    }

    override fun onSpace() {
        consumeQuickClipIfShown()
        val ic = currentInputConnection ?: return
        menuForcedOpen = false

        if (translateModeActive) {
            translateBuffer.append(' ')
            updateTranslatePreview()
            scheduleLiveTranslation()
            return
        }
        val (prev2, prev1, currentWord) = extractTrailingContext()

        val autoTarget = pendingAutoCorrect
        if (prefs.autoCorrectEnabled && autoTarget != null && currentWord.isNotEmpty() && autoTarget != currentWord) {
            ic.beginBatchEdit()
            try {
                ic.deleteSurroundingText(currentWord.length, 0)
                ic.commitText("$autoTarget ", 1)
            } finally {
                ic.endBatchEdit()
            }
            lastAutoRaw = currentWord
            lastAutoCommitted = autoTarget
            pendingAutoCorrect = null
            predictor.learnSequence(prev2, prev1, autoTarget)
            lastSpaceTime = System.currentTimeMillis()
            updateAutoCap()
            updateTopBarState()
            return
        }

        clearUndoState()
        if (currentWord.isNotEmpty()) {
            predictor.learnSequence(prev2, prev1, currentWord)
        }

        val now = System.currentTimeMillis()
        if (prefs.doubleSpacePeriod && now - lastSpaceTime < 320L) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                ic.beginBatchEdit()
                try {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(". ", 1)
                } finally {
                    ic.endBatchEdit()
                }
                lastSpaceTime = 0L
                updateAutoCap()
                updateTopBarState()
                return
            }
        }

        resetRawWordTracking()
        ic.commitText(" ", 1)
        lastSpaceTime = now
        updateAutoCap()
        updateTopBarState()
    }

    override fun onEnter() {
        consumeQuickClipIfShown()
        val ic = currentInputConnection ?: return
        menuForcedOpen = false
        clearUndoState()

        if (translateModeActive && translateBuffer.isNotEmpty()) {
            translatePendingRunnable?.let { mainHandler.removeCallbacks(it) }
            ic.finishComposingText()
            translateBuffer.clear()
            updateTranslatePreview()
            return
        }
        val (prev2, prev1, currentWord) = extractTrailingContext()
        if (currentWord.isNotEmpty()) {
            predictor.learnSequence(prev2, prev1, currentWord)
        }
        predictor.flushNow()

        resetRawWordTracking()

        // Shift + Enter -> insert literal newline instead of sending message!
        if (keyboardView.shiftState != ShiftState.OFF) {
            ic.commitText("\n", 1)
            if (keyboardView.shiftState == ShiftState.ONCE) {
                keyboardView.shiftState = ShiftState.OFF
                keyboardView.invalidate()
            }
            updateAutoCap()
            updateTopBarState()
            return
        }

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
            val ms = prefs.hapticMs.toLong().coerceAtLeast(8L)
            val amp = (120 + prefs.hapticMs * 4).coerceIn(140, 255)
            var vibrated = false
            try {
                val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vibrator != null && vibrator.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val effect = if (vibrator.hasAmplitudeControl()) {
                            VibrationEffect.createOneShot(ms, amp)
                        } else {
                            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                        }
                        val attrs = VibrationAttributes.Builder()
                            .setUsage(VibrationAttributes.USAGE_TOUCH)
                            .build()
                        vibrator.vibrate(effect, attrs)
                        vibrated = true
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val effAmp = if (vibrator.hasAmplitudeControl()) amp else VibrationEffect.DEFAULT_AMPLITUDE
                        vibrator.vibrate(VibrationEffect.createOneShot(ms, effAmp))
                        vibrated = true
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(ms)
                        vibrated = true
                    }
                }
            } catch (_: Exception) {
            }
            if (!vibrated && ::keyboardView.isInitialized) {
                @Suppress("DEPRECATION")
                keyboardView.performHapticFeedback(
                    HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                )
            }
        }
        if (prefs.soundEnabled) {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.5f)
        }
    }
}
