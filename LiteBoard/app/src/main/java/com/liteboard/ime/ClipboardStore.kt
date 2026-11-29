package com.liteboard.ime

data class ClipItem(
    val text: String,
    val pinned: Boolean = false
)

class ClipboardStore(private val maxItems: Int = 25) {
    private val items = mutableListOf<ClipItem>()

    fun addClip(rawText: String?) {
        val text = rawText?.trim() ?: return
        if (text.isEmpty()) return
        val existingIdx = items.indexOfFirst { it.text == text }
        if (existingIdx >= 0) {
            val existing = items.removeAt(existingIdx)
            items.add(0, existing)
            return
        }
        items.add(0, ClipItem(text = text, pinned = false))
        trimUnpinned()
    }

    fun togglePin(text: String) {
        val idx = items.indexOfFirst { it.text == text }
        if (idx >= 0) {
            val current = items[idx]
            items[idx] = current.copy(pinned = !current.pinned)
        }
    }

    fun clearUnpinned() {
        items.removeAll { !it.pinned }
    }

    fun getAll(): List<ClipItem> =
        items.sortedByDescending { it.pinned }

    private fun trimUnpinned() {
        while (items.size > maxItems) {
            val lastUnpinned = items.indexOfLast { !it.pinned }
            if (lastUnpinned >= 0) items.removeAt(lastUnpinned) else break
        }
    }
}
