package com.liteboard.ime

data class ThemePalette(
    val id: String,
    val name: String,
    val background: Int,
    val backgroundEnd: Int,
    val toolbarBg: Int,
    val keyBg: Int,
    val keyPressedBg: Int,
    val specialKeyBg: Int,
    val accentBg: Int,
    val accentEnd: Int,
    val keyText: Int,
    val hintText: Int,
    val accentText: Int,
    val keyBorder: Int,
    val popupBg: Int,
    val isSignature: Boolean = false
)

object ThemeRegistry {
    val themes: List<ThemePalette> = listOf(
        // Exclusive signature LiteBoard theme: Obsidian Mint–Cobalt Prism
        ThemePalette(
            id = "liteboard_signature",
            name = "✦ LiteBoard Signature",
            background = 0xFF0A1019.toInt(),
            backgroundEnd = 0xFF101C2B.toInt(),
            toolbarBg = 0xFF070C14.toInt(),
            keyBg = 0xFF152232.toInt(),
            keyPressedBg = 0xFF1F364C.toInt(),
            specialKeyBg = 0xFF101A27.toInt(),
            accentBg = 0xFF14B8A6.toInt(),
            accentEnd = 0xFF0EA5E9.toInt(),
            keyText = 0xFFF1F5F9.toInt(),
            hintText = 0xFF5EEAD4.toInt(),
            accentText = 0xFF042029.toInt(),
            keyBorder = 0xFF1F3B4D.toInt(),
            popupBg = 0xFF193246.toInt(),
            isSignature = true
        ),
        ThemePalette(
            id = "dark",
            name = "Tối (Material)",
            background = 0xFF1B1C1F.toInt(),
            backgroundEnd = 0xFF1B1C1F.toInt(),
            toolbarBg = 0xFF151619.toInt(),
            keyBg = 0xFF2D2F34.toInt(),
            keyPressedBg = 0xFF434750.toInt(),
            specialKeyBg = 0xFF24262B.toInt(),
            accentBg = 0xFF1A73E8.toInt(),
            accentEnd = 0xFF1A73E8.toInt(),
            keyText = 0xFFF1F3F4.toInt(),
            hintText = 0xFF9AA0A6.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyBorder = 0xFF3A3D45.toInt(),
            popupBg = 0xFF3C4043.toInt()
        ),
        ThemePalette(
            id = "light",
            name = "Sáng (Material)",
            background = 0xFFECEFF4.toInt(),
            backgroundEnd = 0xFFECEFF4.toInt(),
            toolbarBg = 0xFFE3E7EE.toInt(),
            keyBg = 0xFFFFFFFF.toInt(),
            keyPressedBg = 0xFFD8DEE9.toInt(),
            specialKeyBg = 0xFFDCE1EA.toInt(),
            accentBg = 0xFF1A73E8.toInt(),
            accentEnd = 0xFF1A73E8.toInt(),
            keyText = 0xFF1F2328.toInt(),
            hintText = 0xFF5F6368.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyBorder = 0xFFD0D7DE.toInt(),
            popupBg = 0xFFFFFFFF.toInt()
        ),
        ThemePalette(
            id = "amoled",
            name = "AMOLED Đen tuyền",
            background = 0xFF000000.toInt(),
            backgroundEnd = 0xFF000000.toInt(),
            toolbarBg = 0xFF060606.toInt(),
            keyBg = 0xFF141414.toInt(),
            keyPressedBg = 0xFF292929.toInt(),
            specialKeyBg = 0xFF0E0E0E.toInt(),
            accentBg = 0xFF10B981.toInt(),
            accentEnd = 0xFF10B981.toInt(),
            keyText = 0xFFF5F5F5.toInt(),
            hintText = 0xFF8A8A8A.toInt(),
            accentText = 0xFF000000.toInt(),
            keyBorder = 0xFF222222.toInt(),
            popupBg = 0xFF262626.toInt()
        ),
        ThemePalette(
            id = "nord",
            name = "Nord Frost",
            background = 0xFF2E3440.toInt(),
            backgroundEnd = 0xFF2E3440.toInt(),
            toolbarBg = 0xFF272C36.toInt(),
            keyBg = 0xFF3B4252.toInt(),
            keyPressedBg = 0xFF4C566A.toInt(),
            specialKeyBg = 0xFF333947.toInt(),
            accentBg = 0xFF88C0D0.toInt(),
            accentEnd = 0xFF81A1C1.toInt(),
            keyText = 0xFFECEFF4.toInt(),
            hintText = 0xFFA5B1C2.toInt(),
            accentText = 0xFF2E3440.toInt(),
            keyBorder = 0xFF434C5E.toInt(),
            popupBg = 0xFF4C566A.toInt()
        ),
        ThemePalette(
            id = "sunset",
            name = "Sunset Warm",
            background = 0xFF24191E.toInt(),
            backgroundEnd = 0xFF2D1C22.toInt(),
            toolbarBg = 0xFF1C1317.toInt(),
            keyBg = 0xFF37272E.toInt(),
            keyPressedBg = 0xFF4E3741.toInt(),
            specialKeyBg = 0xFF2E2026.toInt(),
            accentBg = 0xFFF97316.toInt(),
            accentEnd = 0xFFEC4899.toInt(),
            keyText = 0xFFFFF7ED.toInt(),
            hintText = 0xFFCDB4B8.toInt(),
            accentText = 0xFFFFFFFF.toInt(),
            keyBorder = 0xFF4A353E.toInt(),
            popupBg = 0xFF4E3741.toInt()
        )
    )

    val accentSwatches: List<Pair<String, Int>> = listOf(
        "Mặc định" to 0,
        "Ngọc lam" to 0xFF14B8A6.toInt(),
        "Xanh dương" to 0xFF1A73E8.toInt(),
        "Tím" to 0xFF8B5CF6.toInt(),
        "Cam" to 0xFFF97316.toInt(),
        "Hồng" to 0xFFEC4899.toInt()
    )

    fun resolve(prefs: Prefs): ThemePalette {
        val base = themes.firstOrNull { it.id == prefs.themeId } ?: themes.first()
        val accent = prefs.customAccent
        return if (accent != 0) {
            base.copy(accentBg = accent, accentEnd = accent, accentText = 0xFFFFFFFF.toInt())
        } else {
            base
        }
    }

    fun nextThemeId(currentId: String): String {
        val idx = themes.indexOfFirst { it.id == currentId }
        val nextIdx = if (idx < 0) 0 else (idx + 1) % themes.size
        return themes[nextIdx].id
    }
}
