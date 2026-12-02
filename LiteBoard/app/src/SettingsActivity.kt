package com.liteboard.ime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs

    companion object {
        private const val REQ_PICK_WALLPAPER = 1001
        private const val COL_BG = 0xFF0D1016.toInt()
        private const val COL_CARD = 0xFF161B24.toInt()
        private const val COL_BORDER = 0xFF252C3A.toInt()
        private const val COL_INPUT = 0xFF1E2532.toInt()
        private const val COL_ACCENT = 0xFF2DD4BF.toInt()
        private const val COL_ACCENT_TXT = 0xFF071316.toInt()
        private const val COL_TEXT = 0xFFEAF0F7.toInt()
        private const val COL_MUTED = 0xFF8B95A7.toInt()
        private const val COL_DANGER = 0xFFEF4444.toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = COL_BG
        window.navigationBarColor = COL_BG
        setContentView(buildUi())
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_WALLPAPER && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            if (saveScaledWallpaper(uri)) {
                Toast.makeText(this, "Đã đặt ảnh nền", Toast.LENGTH_SHORT).show()
                setContentView(buildUi())
            } else {
                Toast.makeText(this, "Không đọc được ảnh", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveScaledWallpaper(uri: Uri): Boolean {
        return try {
            val input = contentResolver.openInputStream(uri) ?: return false
            val original = BitmapFactory.decodeStream(input)
            input.close()
            if (original == null) return false

            val maxDim = 1080
            val scale = minOf(1f, maxDim.toFloat() / maxOf(original.width, original.height))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    original,
                    (original.width * scale).toInt().coerceAtLeast(1),
                    (original.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                original
            }

            val outFile = File(filesDir, "bg_wallpaper.jpg")
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            if (scaled !== original) scaled.recycle()
            original.recycle()

            prefs.bgImagePath = outFile.absolutePath
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun buildUi(): ScrollView {
        val dp = resources.displayMetrics.density
        val padH = (16 * dp).toInt()
        val baseTop = (16 * dp).toInt()
        val baseBottom = (28 * dp).toInt()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(COL_BG)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(padH, baseTop, padH, baseBottom)
        }
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val topInset: Int
            val bottomInset: Int
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                topInset = bars.top
                bottomInset = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                topInset = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottomInset = insets.systemWindowInsetBottom
            }
            root.setPadding(padH, baseTop + topInset, padH, baseBottom + bottomInset)
            insets
        }
        root.requestFocus()

        // --- Minimal Header ---
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * dp).toInt())
        }
        headerRow.addView(TextView(this).apply {
            text = "LiteBoard"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(COL_TEXT)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(this).apply {
            text = "v2.4"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(COL_ACCENT)
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
            background = roundBg(COL_INPUT, 12f * dp, COL_BORDER)
        })
        root.addView(headerRow)

        // --- Quick Setup + Test Input Card ---
        val setupCard = makeCard(dp)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        btnRow.addView(pillButton("1. Bật bàn phím", active = true, dp = dp) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, (40 * dp).toInt(), 1f).apply { marginEnd = (8 * dp).toInt() }
        })
        btnRow.addView(pillButton("2. Chọn LiteBoard", active = false, dp = dp) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, (40 * dp).toInt(), 1f)
        })
        setupCard.addView(btnRow)
        setupCard.addView(EditText(this).apply {
            hint = "Gõ thử tại đây (vd: ko, download, Shift+Enter)..."
            setHintTextColor(COL_MUTED)
            setTextColor(COL_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 1
            maxLines = 3
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            background = roundBg(COL_INPUT, 12f * dp, COL_BORDER)
        })
        root.addView(setupCard)

        // --- Card 1: Gõ & Ngôn ngữ ---
        root.addView(sectionHeader("GÕ & NGÔN NGỮ", dp))
        val typingCard = makeCard(dp)
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        listOf(
            VietnameseMode.TELEX to "Telex",
            VietnameseMode.VNI to "VNI",
            VietnameseMode.OFF to "EN"
        ).forEachIndexed { idx, (mode, label) ->
            val selected = prefs.vietnameseMode == mode
            modeRow.addView(pillButton(label, active = selected, dp = dp) {
                prefs.vietnameseMode = mode
                setContentView(buildUi())
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, (36 * dp).toInt(), 1f).apply {
                    if (idx < 2) marginEnd = (6 * dp).toInt()
                }
            })
        }
        typingCard.addView(modeRow)
        typingCard.addView(toggleRow("Nhận diện tiếng Anh (download)", prefs.smartEnglishDetect, dp) { prefs.smartEnglishDetect = it })
        typingCard.addView(divider(dp))
        typingCard.addView(toggleRow("Viết hoa đầu câu", prefs.autoCap, dp) { prefs.autoCap = it })
        typingCard.addView(divider(dp))
        typingCard.addView(toggleRow("Chấm câu khi nhấn đúp Space", prefs.doubleSpacePeriod, dp) { prefs.doubleSpacePeriod = it })
        typingCard.addView(divider(dp))
        typingCard.addView(toggleRow("Vuốt Space di chuyển con trỏ", prefs.spaceCursorSwipe, dp) { prefs.spaceCursorSwipe = it })
        root.addView(typingCard)

        // --- Card 2: Giao diện & Bố cục ---
        root.addView(sectionHeader("GIAO DIỆN & BỐ CỤC", dp))
        val uiCard = makeCard(dp)

        // Horizontal theme pills
        val themeScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        val themeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ThemeRegistry.themes.forEach { theme ->
            val active = prefs.themeId == theme.id
            themeRow.addView(TextView(this).apply {
                text = theme.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) COL_ACCENT_TXT else COL_TEXT)
                gravity = Gravity.CENTER
                setPadding((12 * dp).toInt(), (7 * dp).toInt(), (12 * dp).toInt(), (7 * dp).toInt())
                background = roundBg(if (active) COL_ACCENT else COL_INPUT, 18f * dp, if (active) COL_ACCENT else COL_BORDER)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = (6 * dp).toInt()
                }
                setOnClickListener {
                    prefs.themeId = theme.id
                    setContentView(buildUi())
                }
            })
        }
        themeScroll.addView(themeRow)
        uiCard.addView(themeScroll)

        // Accent color dots
        val accentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        accentRow.addView(TextView(this).apply {
            text = "Màu nhấn"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(COL_MUTED)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        ThemeRegistry.accentSwatches.forEach { (_, colorInt) ->
            val selected = prefs.customAccent == colorInt
            val dotColor = if (colorInt == 0) COL_ACCENT else colorInt
            accentRow.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams((26 * dp).toInt(), (26 * dp).toInt()).apply {
                    marginStart = (8 * dp).toInt()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(dotColor)
                    if (selected) setStroke((2.5f * dp).toInt(), Color.WHITE)
                }
                setOnClickListener {
                    prefs.customAccent = colorInt
                    setContentView(buildUi())
                }
            })
        }
        uiCard.addView(accentRow)

        // Photo wallpaper compact row
        val hasBg = prefs.bgImagePath.isNotEmpty() && File(prefs.bgImagePath).exists()
        val bgRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (2 * dp).toInt(), 0, (8 * dp).toInt())
        }
        bgRow.addView(TextView(this).apply {
            text = if (hasBg) "Ảnh nền: Đang dùng" else "Ảnh nền tùy chọn"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(COL_TEXT)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        bgRow.addView(pillButton("Chọn ảnh", active = false, dp = dp) {
            val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(Intent.createChooser(pick, "Chọn ảnh nền"), REQ_PICK_WALLPAPER)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (34 * dp).toInt())
        })
        if (hasBg) {
            bgRow.addView(pillButton("Xóa", active = false, dp = dp, textColor = COL_DANGER) {
                File(prefs.bgImagePath).delete()
                prefs.bgImagePath = ""
                setContentView(buildUi())
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (34 * dp).toInt()).apply {
                    marginStart = (6 * dp).toInt()
                }
            })
        }
        uiCard.addView(bgRow)
        if (hasBg) {
            uiCard.addView(sliderRow("Độ tối ảnh nền", prefs.bgDimPercent, 20, 85, "%", dp) { prefs.bgDimPercent = it })
        }

        uiCard.addView(divider(dp))
        uiCard.addView(sliderRow("Chiều cao (dọc)", prefs.heightPercent, 80, 130, "%", dp) { prefs.heightPercent = it })
        uiCard.addView(sliderRow("Chiều cao (ngang)", prefs.landscapeHeightPercent, 60, 130, "%", dp) { prefs.landscapeHeightPercent = it })
        uiCard.addView(sliderRow("Cỡ chữ phím", prefs.keyTextScalePercent, 80, 140, "%", dp) { prefs.keyTextScalePercent = it })
        uiCard.addView(divider(dp))
        uiCard.addView(toggleRow("Hàng số 1–0", prefs.showNumberRow, dp) { prefs.showNumberRow = it })
        uiCard.addView(divider(dp))
        uiCard.addView(toggleRow("Phím Emoji cạnh Space", prefs.showEmojiKey, dp) { prefs.showEmojiKey = it })
        uiCard.addView(divider(dp))
        uiCard.addView(toggleRow("Viền phím", prefs.showKeyBorders, dp) { prefs.showKeyBorders = it })
        uiCard.addView(divider(dp))
        uiCard.addView(toggleRow("Popup phóng to phím", prefs.showKeyPopup, dp) { prefs.showKeyPopup = it })
        root.addView(uiCard)

        // --- Card 3: Thông minh & Gõ tắt ---
        root.addView(sectionHeader("THÔNG MINH & GÕ TẮT", dp))
        val smartCard = makeCard(dp)
        smartCard.addView(toggleRow("Gợi ý từ & cụm từ", prefs.showSuggestions, dp) { prefs.showSuggestions = it })
        smartCard.addView(divider(dp))
        smartCard.addView(toggleRow("Dynamic Hitbox (kiểu Apple)", prefs.dynamicHitboxEnabled, dp) { prefs.dynamicHitboxEnabled = it })
        smartCard.addView(divider(dp))
        smartCard.addView(toggleRow("Bung viết tắt (ko → không)", prefs.shorthandEnabled, dp) { prefs.shorthandEnabled = it })
        smartCard.addView(divider(dp))
        smartCard.addView(toggleRow("Tự sửa & tách từ khi bấm Space", prefs.autoCorrectEnabled, dp) { prefs.autoCorrectEnabled = it })
        smartCard.addView(divider(dp))
        smartCard.addView(toggleRow("Chip dán nhanh (1 lần)", prefs.quickClipboardChip, dp) { prefs.quickClipboardChip = it })
        smartCard.addView(divider(dp))
        smartCard.addView(toggleRow("Tự học cụm từ cá nhân", prefs.smartLearningEnabled, dp) { prefs.smartLearningEnabled = it })

        // Compact learned stats row
        val (learnedWords, learnedPhrases) = WordPredictor.getLearnedStats(this)
        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * dp).toInt(), 0, (10 * dp).toInt())
        }
        statsRow.addView(TextView(this).apply {
            text = "Đã học: $learnedWords từ · $learnedPhrases cụm"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(COL_MUTED)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        statsRow.addView(pillButton("Xóa", active = false, dp = dp, textColor = COL_DANGER) {
            WordPredictor.clearLearnedData(this@SettingsActivity)
            Toast.makeText(this@SettingsActivity, "Đã xóa dữ liệu học", Toast.LENGTH_SHORT).show()
            setContentView(buildUi())
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * dp).toInt())
        })
        smartCard.addView(statsRow)
        smartCard.addView(divider(dp))

        // Custom text shortcuts
        smartCard.addView(TextView(this).apply {
            text = "Gõ tắt cá nhân"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(COL_TEXT)
            setPadding(0, (8 * dp).toInt(), 0, (6 * dp).toInt())
        })
        val scInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (8 * dp).toInt())
        }
        val keyEt = EditText(this).apply {
            hint = "Từ tắt"
            setHintTextColor(COL_MUTED)
            setTextColor(COL_TEXT)
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            background = roundBg(COL_INPUT, 10f * dp, COL_BORDER)
            layoutParams = LinearLayout.LayoutParams(0, (38 * dp).toInt(), 0.34f).apply { marginEnd = (6 * dp).toInt() }
        }
        val valEt = EditText(this).apply {
            hint = "Nội dung thay thế"
            setHintTextColor(COL_MUTED)
            setTextColor(COL_TEXT)
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            background = roundBg(COL_INPUT, 10f * dp, COL_BORDER)
            layoutParams = LinearLayout.LayoutParams(0, (38 * dp).toInt(), 0.66f).apply { marginEnd = (6 * dp).toInt() }
        }
        scInputRow.addView(keyEt)
        scInputRow.addView(valEt)
        scInputRow.addView(pillButton("+", active = true, dp = dp) {
            val k = keyEt.text?.toString()?.trim().orEmpty()
            val v = valEt.text?.toString()?.trim().orEmpty()
            if (k.isNotEmpty() && v.isNotEmpty()) {
                prefs.addCustomShortcut(k, v)
                Toast.makeText(this@SettingsActivity, "Đã thêm: $k → $v", Toast.LENGTH_SHORT).show()
                setContentView(buildUi())
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams((38 * dp).toInt(), (38 * dp).toInt())
        })
        smartCard.addView(scInputRow)

        val savedShortcuts = prefs.getCustomShortcuts()
        if (savedShortcuts.isNotEmpty()) {
            savedShortcuts.forEach { (k, v) ->
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((10 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
                    background = roundBg(COL_INPUT, 10f * dp, COL_BORDER)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = (5 * dp).toInt()
                    }
                }
                itemRow.addView(TextView(this).apply {
                    text = "$k  →  $v"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(COL_TEXT)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                itemRow.addView(TextView(this).apply {
                    text = "✕"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(COL_MUTED)
                    setPadding((8 * dp).toInt(), (2 * dp).toInt(), (4 * dp).toInt(), (2 * dp).toInt())
                    setOnClickListener {
                        prefs.removeCustomShortcut(k)
                        setContentView(buildUi())
                    }
                })
                smartCard.addView(itemRow)
            }
        }
        root.addView(smartCard)

        // --- Card 4: Dịch & Phản hồi ---
        root.addView(sectionHeader("DỊCH & PHẢN HỒI", dp))
        val miscCard = makeCard(dp)
        val emailRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10 * dp).toInt())
        }
        val emailInput = EditText(this).apply {
            hint = "Email MyMemory (50k ký tự/ngày)"
            setHintTextColor(COL_MUTED)
            setTextColor(COL_TEXT)
            setText(prefs.myMemoryEmail)
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            background = roundBg(COL_INPUT, 10f * dp, COL_BORDER)
            layoutParams = LinearLayout.LayoutParams(0, (38 * dp).toInt(), 1f).apply { marginEnd = (6 * dp).toInt() }
        }
        emailRow.addView(emailInput)
        emailRow.addView(pillButton("Lưu", active = false, dp = dp) {
            prefs.myMemoryEmail = emailInput.text?.toString()?.trim().orEmpty()
            Toast.makeText(this@SettingsActivity, "Đã lưu", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (38 * dp).toInt())
        })
        miscCard.addView(emailRow)
        miscCard.addView(divider(dp))
        miscCard.addView(toggleRow("Rung khi nhấn phím", prefs.hapticEnabled, dp) { prefs.hapticEnabled = it })
        miscCard.addView(sliderRow("Độ rung", prefs.hapticMs, 4, 35, " ms", dp) { prefs.hapticMs = it })
        miscCard.addView(divider(dp))
        miscCard.addView(toggleRow("Âm thanh gõ phím", prefs.soundEnabled, dp) { prefs.soundEnabled = it })
        root.addView(miscCard)

        scroll.addView(root)
        return scroll
    }

    private fun makeCard(dp: Float): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (14 * dp).toInt()
            setPadding(p, p, p, p)
            background = roundBg(COL_CARD, 16f * dp, COL_BORDER)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (14 * dp).toInt()
            }
        }
    }

    private fun sectionHeader(title: String, dp: Float): TextView {
        return TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(COL_ACCENT)
            letterSpacing = 0.08f
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), 0, (6 * dp).toInt())
        }
    }

    private fun divider(dp: Float): View {
        return View(this).apply {
            setBackgroundColor(COL_BORDER)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (1 * dp).toInt().coerceAtLeast(1)).apply {
                topMargin = (2 * dp).toInt()
                bottomMargin = (2 * dp).toInt()
            }
        }
    }

    private fun roundBg(fillColor: Int, radiusPx: Float, strokeColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = radiusPx
            setStroke(1, strokeColor)
        }
    }

    private fun pillButton(
        label: String,
        active: Boolean,
        dp: Float,
        textColor: Int = if (active) COL_ACCENT_TXT else COL_TEXT,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            gravity = Gravity.CENTER
            setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
            background = roundBg(if (active) COL_ACCENT else COL_INPUT, 12f * dp, if (active) COL_ACCENT else COL_BORDER)
            setOnClickListener { onClick() }
        }
    }

    private fun toggleRow(label: String, initial: Boolean, dp: Float, onChange: (Boolean) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (7 * dp).toInt(), 0, (7 * dp).toInt())
            addView(TextView(this@SettingsActivity).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(COL_TEXT)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch(this@SettingsActivity).apply {
                isChecked = initial
                setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
            })
        }
    }

    private fun sliderRow(
        label: String,
        initial: Int,
        minVal: Int,
        maxVal: Int,
        suffix: String,
        dp: Float,
        onChange: (Int) -> Unit
    ): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, (4 * dp).toInt())
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(COL_TEXT)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val valTv = TextView(this).apply {
            text = "$initial$suffix"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(COL_ACCENT)
        }
        topRow.addView(valTv)
        box.addView(topRow)
        box.addView(SeekBar(this).apply {
            max = maxVal - minVal
            progress = (initial - minVal).coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + minVal
                    onChange(value)
                    valTv.text = "$value$suffix"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        return box
    }
}
