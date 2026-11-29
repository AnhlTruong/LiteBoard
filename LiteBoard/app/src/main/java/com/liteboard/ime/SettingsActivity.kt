package com.liteboard.ime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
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
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        setContentView(buildUi())
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_WALLPAPER && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            if (saveScaledWallpaper(uri)) {
                Toast.makeText(this, "Đã đặt ảnh nền bàn phím!", Toast.LENGTH_SHORT).show()
                setContentView(buildUi())
            } else {
                Toast.makeText(this, "Không đọc được ảnh này.", Toast.LENGTH_SHORT).show()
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
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (18 * dp).toInt(), (16 * dp).toInt(), (32 * dp).toInt())
        }

        root.addView(TextView(this).apply {
            text = "LiteBoard v1.8"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTypeface(null, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Chống mất chữ · ~18.000 từ nén GZIP · Dán nhanh Ảnh & Chữ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, (2 * dp).toInt(), 0, (16 * dp).toInt())
        })

        root.addView(sectionTitle("Kích hoạt nhanh"))
        val setupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * dp).toInt() }
        }
        setupRow.addView(Button(this).apply {
            text = "1. Bật bàn phím"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * dp).toInt()
            }
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        })
        setupRow.addView(Button(this).apply {
            text = "2. Chọn LiteBoard"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (6 * dp).toInt()
            }
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showInputMethodPicker()
            }
        })
        root.addView(setupRow)

        root.addView(EditText(this).apply {
            hint = "Gõ nhanh hoặc copy chữ/ảnh rồi chạm vào đây để test..."
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * dp).toInt() }
        })

        root.addView(EditText(this).apply {
            hint = "Chạm để test bàn phím số (OTP / mã số)..."
            inputType = InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * dp).toInt() }
        })

        root.addView(sectionTitle("Kiểu gõ tiếng Việt"))
        val viRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * dp).toInt() }
        }
        val viButtons = mutableListOf<Button>()
        VietnameseMode.entries.forEach { mode ->
            val btn = Button(this).apply {
                text = mode.shortLabel
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                alpha = if (prefs.vietnameseMode == mode) 1f else 0.55f
                setOnClickListener {
                    prefs.vietnameseMode = mode
                    viButtons.forEachIndexed { idx, b ->
                        b.alpha = if (VietnameseMode.entries[idx] == mode) 1f else 0.55f
                    }
                }
            }
            viButtons.add(btn)
            viRow.addView(btn)
        }
        root.addView(viRow)

        root.addView(sectionTitle("Giao diện (Theme)"))
        val themeContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * dp).toInt() }
        }
        ThemeRegistry.themes.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { theme ->
                val btn = Button(this).apply {
                    text = theme.name
                    setTextColor(theme.keyText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(theme.background, theme.backgroundEnd)
                    ).apply {
                        cornerRadius = 10f * dp
                        setStroke(
                            if (prefs.themeId == theme.id) (3 * dp).toInt() else (1 * dp).toInt(),
                            if (prefs.themeId == theme.id) theme.accentBg else theme.keyBorder
                        )
                    }
                    layoutParams = LinearLayout.LayoutParams(0, (46 * dp).toInt(), 1f).apply {
                        setMargins((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
                    }
                    setOnClickListener {
                        prefs.themeId = theme.id
                        setContentView(buildUi())
                    }
                }
                row.addView(btn)
            }
            themeContainer.addView(row)
        }
        root.addView(themeContainer)

        root.addView(sectionTitle("Ảnh nền cá nhân (từ thư viện ảnh)"))
        val hasWall = prefs.bgImagePath.isNotEmpty() && File(prefs.bgImagePath).exists()
        val wallRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * dp).toInt() }
        }
        wallRow.addView(Button(this).apply {
            text = if (hasWall) "Đổi ảnh nền" else "Chọn ảnh nền"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_PICK_WALLPAPER)
            }
        })
        if (hasWall) {
            wallRow.addView(Button(this).apply {
                text = "Xóa ảnh nền"
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (8 * dp).toInt()
                }
                setOnClickListener {
                    File(prefs.bgImagePath).delete()
                    prefs.bgImagePath = ""
                    setContentView(buildUi())
                }
            })
        }
        root.addView(wallRow)

        if (hasWall) {
            val dimLabel = TextView(this).apply {
                text = "Độ tối lớp phủ ảnh nền: ${prefs.bgDimPercent}%"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            }
            root.addView(dimLabel)
            root.addView(SeekBar(this).apply {
                max = 65
                progress = prefs.bgDimPercent - 20
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        val value = progress + 20
                        prefs.bgDimPercent = value
                        dimLabel.text = "Độ tối lớp phủ ảnh nền: $value%"
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            })
        }

        root.addView(sectionTitle("Màu nhấn phím Enter / Shift"))
        val accentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * dp).toInt() }
        }
        ThemeRegistry.accentSwatches.forEach { (label, colorVal) ->
            val chip = Button(this).apply {
                text = if (colorVal == 0) "Auto" else ""
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                background = GradientDrawable().apply {
                    setColor(if (colorVal == 0) 0xFF64748B.toInt() else colorVal)
                    cornerRadius = 18f * dp
                    setStroke(
                        if (prefs.customAccent == colorVal) (3 * dp).toInt() else 0,
                        0xFFFFFFFF.toInt()
                    )
                }
                layoutParams = LinearLayout.LayoutParams(0, (36 * dp).toInt(), 1f).apply {
                    setMargins((3 * dp).toInt(), 0, (3 * dp).toInt(), 0)
                }
                setOnClickListener {
                    prefs.customAccent = colorVal
                    setContentView(buildUi())
                }
                contentDescription = label
            }
            accentRow.addView(chip)
        }
        root.addView(accentRow)

        root.addView(sectionTitle("Bố cục & Kích thước chữ"))
        val heightLabel = TextView(this).apply {
            text = "Chiều cao bàn phím (dọc): ${prefs.heightPercent}%"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        root.addView(heightLabel)
        root.addView(SeekBar(this).apply {
            max = 50
            progress = prefs.heightPercent - 80
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 80
                    prefs.heightPercent = value
                    heightLabel.text = "Chiều cao bàn phím (dọc): $value%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        val landHeightLabel = TextView(this).apply {
            text = "Chiều cao bàn phím (xoay ngang): ${prefs.landscapeHeightPercent}%"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, (8 * dp).toInt(), 0, 0)
        }
        root.addView(landHeightLabel)
        root.addView(SeekBar(this).apply {
            max = 70
            progress = prefs.landscapeHeightPercent - 60
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 60
                    prefs.landscapeHeightPercent = value
                    landHeightLabel.text = "Chiều cao bàn phím (xoay ngang): $value%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        val fontLabel = TextView(this).apply {
            text = "Cỡ chữ trong phím: ${prefs.keyTextScalePercent}%"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, (8 * dp).toInt(), 0, 0)
        }
        root.addView(fontLabel)
        root.addView(SeekBar(this).apply {
            max = 60
            progress = prefs.keyTextScalePercent - 80
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 80
                    prefs.keyTextScalePercent = value
                    fontLabel.text = "Cỡ chữ trong phím: $value%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        root.addView(toggleRow("Hiển thị hàng số (1–0)", prefs.showNumberRow) { prefs.showNumberRow = it })
        root.addView(toggleRow("Hiển thị phím Emoji cạnh phím Space", prefs.showEmojiKey) { prefs.showEmojiKey = it })
        root.addView(toggleRow("Hiển thị viền phím", prefs.showKeyBorders) { prefs.showKeyBorders = it })
        root.addView(toggleRow("Popup phóng to khi bấm phím", prefs.showKeyPopup) { prefs.showKeyPopup = it })

        root.addView(sectionTitle("SmartCorrect, Dán nhanh & Học từ"))
        root.addView(toggleRow("Hiện chip dán nhanh chữ / ảnh vừa sao chép", prefs.quickClipboardChip) { prefs.quickClipboardChip = it })
        root.addView(toggleRow("Gợi ý từ & cụm từ (16k+ từ đơn & 11k+ cụm từ nén)", prefs.showSuggestions) { prefs.showSuggestions = it })
        root.addView(toggleRow("Tự động sửa lỗi & tách từ khi bấm Space", prefs.autoCorrectEnabled) { prefs.autoCorrectEnabled = it })
        root.addView(toggleRow("Tự học cụm từ bạn hay gõ (AI N-gram)", prefs.smartLearningEnabled) { prefs.smartLearningEnabled = it })

        val (learnedWords, learnedPhrases) = WordPredictor.getLearnedStats(this)
        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * dp).toInt(), 0, (8 * dp).toInt())
        }
        statsRow.addView(TextView(this).apply {
            text = "Đã học: $learnedWords từ · $learnedPhrases liên kết cụm từ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        statsRow.addView(Button(this).apply {
            text = "Xóa dữ liệu học"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setOnClickListener {
                WordPredictor.clearLearnedData(this@SettingsActivity)
                Toast.makeText(this@SettingsActivity, "Đã xóa dữ liệu học từ cá nhân.", Toast.LENGTH_SHORT).show()
                setContentView(buildUi())
            }
        })
        root.addView(statsRow)

        root.addView(toggleRow("Tự động viết hoa đầu câu", prefs.autoCap) { prefs.autoCap = it })
        root.addView(toggleRow("Nhấn đúp Space để chấm câu", prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
        root.addView(toggleRow("Vuốt phím Space để di chuyển con trỏ", prefs.spaceCursorSwipe) { prefs.spaceCursorSwipe = it })

        root.addView(sectionTitle("Dịch trực tiếp (MyMemory API)"))
        root.addView(TextView(this).apply {
            text = "Mặc định miễn phí 5.000 ký tự/ngày (không cần đăng ký). Nhập email hợp lệ bên dưới để MyMemory nâng lên 50.000 ký tự/ngày:"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, 0, 0, (6 * dp).toInt())
        })
        val emailRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (8 * dp).toInt())
        }
        val emailInput = EditText(this).apply {
            hint = "Email tùy chọn (vd: ban@gmail.com)"
            setText(prefs.myMemoryEmail)
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        emailRow.addView(emailInput)
        emailRow.addView(Button(this).apply {
            text = "Lưu"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setOnClickListener {
                prefs.myMemoryEmail = emailInput.text?.toString()?.trim().orEmpty()
                Toast.makeText(this@SettingsActivity, "Đã lưu email MyMemory.", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(emailRow)

        root.addView(sectionTitle("Phản hồi khi gõ"))
        root.addView(toggleRow("Rung khi nhấn phím", prefs.hapticEnabled) { prefs.hapticEnabled = it })
        val hapticLabel = TextView(this).apply {
            text = "Độ rung: ${prefs.hapticMs} ms"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        root.addView(hapticLabel)
        root.addView(SeekBar(this).apply {
            max = 31
            progress = prefs.hapticMs - 4
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 4
                    prefs.hapticMs = value
                    hapticLabel.text = "Độ rung: $value ms"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        root.addView(toggleRow("Âm thanh gõ phím", prefs.soundEnabled) { prefs.soundEnabled = it })

        scroll.addView(root)
        return scroll
    }

    private fun sectionTitle(title: String): TextView {
        val dp = resources.displayMetrics.density
        return TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, (12 * dp).toInt(), 0, (6 * dp).toInt())
        }
    }

    private fun toggleRow(label: String, initial: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
            addView(TextView(this@SettingsActivity).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch(this@SettingsActivity).apply {
                isChecked = initial
                setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
            })
        }
    }
}
