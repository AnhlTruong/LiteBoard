package com.liteboard.ime

/**
 * Expanded offline Vietnamese & English dictionary + lightweight next-word (bigram) predictor.
 */
class WordPredictor(private val prefs: Prefs) {

    private val baseWords: List<String> = (
        // High-frequency Vietnamese vocabulary
        "không nhưng được người trong những cũng nhiều chưa phải thời gian công việc hôm nay ngày mai tuần tháng năm " +
        "cảm ơn bạn mình chúng tôi anh chị em gia đình bố mẹ ông bà con cháu bạn bè đồng nghiệp " +
        "học tập làm bài thi điểm trường lớp nhóm dự án kế hoạch báo cáo tài chính kế toán kiểm toán thuế " +
        "dữ liệu hệ thống ứng dụng bàn phím điện thoại máy tính phần mềm mạng tốc độ nhanh nhẹ mượt pin " +
        "đang sẽ đã với cho của về từ đến khi nào đâu sao gì ai tất cả mọi thứ mỗi lần " +
        "rất quá luôn thôi nhé nha ạ vâng đúng rồi xong chưa nhé được rồi cảm giác thấy biết hiểu " +
        "gửi nhận xem kiểm tra cập nhật hoàn thành chuẩn bị sắp xếp quản lý phát triển thiết kế chỉnh sửa " +
        "nhắn tin gọi điện họp hành lịch trình hẹn giờ phút giây sáng trưa chiều tối đêm khuya " +
        "ăn uống cơm nước cà phê trà sữa quán nhà đường phố thành phố quận huyện tỉnh nước Việt Nam " +
        "mua bán giá tiền thanh toán chuyển khoản ngân hàng hóa đơn giảm giá khuyến mãi giao hàng " +
        "đẹp tốt hay mới cũ lớn nhỏ cao thấp dài ngắn rộng hẹp xa gần sớm muộn dễ khó " +
        "vui buồn mệt khỏe bình thường tuyệt vời xuất sắc thú vị quan trọng cần thiết đặc biệt " +
        "bắt đầu kết thúc tiếp tục dừng lại thay đổi mở rộng nâng cấp cải thiện tối ưu hỗ trợ " +
        "tài liệu văn bản bảng tính trình chiếu hình ảnh video âm thanh tệp tin thư mục lưu trữ " +
        "mật khẩu bảo mật riêng tư ngoại tuyến trực tuyến cài đặt giao diện màu sắc kích thước " +
        "xin chào tạm biệt chúc mừng sinh nhật ngủ ngon cuối tuần may mắn thành công sức khỏe " +
        "nếu thì vì nên tuy mặc dù ngoài ra bên cạnh đó hơn nữa ví dụ chẳng hạn tóm lại " +
        "thực tế hiện tại trước đây sau này gần đây lập tức ngay bây giờ thỉnh thoảng thường xuyên " +
        "trả lời câu hỏi vấn đề giải pháp ý tưởng đề xuất nhận xét đánh giá phản hồi góp ý " +
        // High-frequency English vocabulary
        "the and that have for not with you this but from they would there their what about which when make " +
        "like time just know take people into year your good some could them other than then look only come over " +
        "think also back after work first well even want because thanks please hello sorry great today tomorrow " +
        "meeting project update report email file folder download upload install build release version theme " +
        "android keyboard custom settings light dark fast clean privacy offline message send check review"
    ).split(" ").distinct()

    // Lightweight offline next-word (bigram) suggestions for natural Vietnamese & English flow
    private val nextWordMap: Map<String, List<String>> = mapOf(
        "cảm" to listOf("ơn", "giác", "thấy"),
        "xin" to listOf("chào", "lỗi", "phép"),
        "chào" to listOf("bạn", "anh", "chị"),
        "hôm" to listOf("nay", "qua", "kia"),
        "ngày" to listOf("mai", "hôm", "mới"),
        "cuối" to listOf("tuần", "cùng", "tháng"),
        "thời" to listOf("gian", "tiết", "điểm"),
        "công" to listOf("việc", "ty", "nghệ"),
        "báo" to listOf("cáo", "tin", "chí"),
        "kế" to listOf("toán", "hoạch", "tiếp"),
        "tài" to listOf("chính", "liệu", "khoản"),
        "kiểm" to listOf("tra", "toán", "soát"),
        "dữ" to listOf("liệu", "kiện", "dội"),
        "hệ" to listOf("thống", "quả", "số"),
        "ứng" to listOf("dụng", "viên", "phó"),
        "bàn" to listOf("phím", "bạc", "giao"),
        "điện" to listOf("thoại", "tử", "lực"),
        "máy" to listOf("tính", "ảnh", "chủ"),
        "giao" to listOf("diện", "hàng", "tiếp"),
        "cài" to listOf("đặt", "lại", "thêm"),
        "cập" to listOf("nhật", "bến", "kê"),
        "hoàn" to listOf("thành", "toàn", "chỉnh"),
        "chuẩn" to listOf("bị", "mực", "xác"),
        "không" to listOf("có", "phải", "biết"),
        "được" to listOf("rồi", "không", "chưa"),
        "chúng" to listOf("ta", "tôi", "mình"),
        "mình" to listOf("đang", "sẽ", "đã"),
        "bạn" to listOf("ơi", "có", "đang"),
        "đang" to listOf("làm", "đi", "chờ"),
        "sắp" to listOf("xếp", "tới", "xong"),
        "nhắn" to listOf("tin", "lại", "cho"),
        "gửi" to listOf("bạn", "lại", "file"),
        "thank" to listOf("you", "god", "goodness"),
        "good" to listOf("morning", "night", "luck"),
        "see" to listOf("you", "ya", "soon"),
        "let" to listOf("me", "us", "know")
    )

    private val userWords = LinkedHashMap<String, Int>()

    init {
        loadUserWords()
    }

    private fun loadUserWords() {
        val raw = prefs.getUserWordsRaw()
        if (raw.isBlank()) return
        raw.split("|").forEach { entry ->
            val parts = entry.split(":")
            if (parts.size == 2) {
                userWords[parts[0]] = parts[1].toIntOrNull() ?: 1
            }
        }
    }

    fun learnWord(word: String) {
        val clean = word.trim()
        if (clean.length < 2 || clean.length > 24) return
        if (!clean.any { it.isLetter() }) return
        val lower = clean.lowercase()
        userWords[lower] = (userWords[lower] ?: 0) + 1
        if (userWords.size > 400) {
            val lowest = userWords.minByOrNull { it.value }?.key
            if (lowest != null) userWords.remove(lowest)
        }
        val serialized = userWords.entries.joinToString("|") { "${it.key}:${it.value}" }
        prefs.saveUserWordsRaw(serialized)
    }

    fun suggestNext(previousWord: String, limit: Int = 3): List<String> {
        val key = previousWord.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        return nextWordMap[key]?.take(limit) ?: emptyList()
    }

    fun suggest(prefix: String, limit: Int = 3): List<String> {
        if (prefix.isBlank()) return emptyList()
        val lower = prefix.lowercase()
        val isCapitalized = prefix.firstOrNull()?.isUpperCase() == true
        val matches = LinkedHashSet<String>()

        userWords.entries
            .filter { it.key.startsWith(lower) && it.key != lower }
            .sortedByDescending { it.value }
            .take(limit)
            .forEach { matches.add(applyCase(it.key, isCapitalized)) }

        if (matches.size < limit) {
            for (word in baseWords) {
                if (word.startsWith(lower) && word != lower) {
                    matches.add(applyCase(word, isCapitalized))
                    if (matches.size >= limit) break
                }
            }
        }
        return matches.take(limit)
    }

    private fun applyCase(word: String, capitalize: Boolean): String {
        if (!capitalize || word.isEmpty()) return word
        return word.replaceFirstChar { it.uppercaseChar() }
    }
}
