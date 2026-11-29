package com.liteboard.ime

import android.net.Uri

data class ClipItem(
    val text: String = "",
    val imageUri: Uri? = null,
    val mimeType: String = "text/plain",
    val pinned: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val isImage: Boolean get() = imageUri != null && mimeType.startsWith("image/")
    val key: String get() = if (isImage) imageUri.toString() else text
}

class ClipboardStore(private val maxItems: Int = 25) {
    private val items = mutableListOf<ClipItem>()

    fun addTextClip(rawText: String?): ClipItem? {
        val text = rawText?.trim() ?: return null
        if (text.isEmpty()) return null
        val existingIdx = items.indexOfFirst { !it.isImage && it.text == text }
        if (existingIdx >= 0) {
            val existing = items.removeAt(existingIdx).copy(timestampMs = System.currentTimeMillis())
            items.add(0, existing)
            return existing
        }
        val item = ClipItem(text = text, pinned = false, timestampMs = System.currentTimeMillis())
        items.add(0, item)
        trimUnpinned()
        return item
    }

    fun addImageClip(uri: Uri, mimeType: String): ClipItem {
        val uriStr = uri.toString()
        val existingIdx = items.indexOfFirst { it.isImage && it.imageUri.toString() == uriStr }
        if (existingIdx >= 0) {
            val existing = items.removeAt(existingIdx).copy(timestampMs = System.currentTimeMillis())
            items.add(0, existing)
            return existing
        }
        val item = ClipItem(
            text = "Ảnh vừa sao chép",
            imageUri = uri,
            mimeType = mimeType,
            pinned = false,
            timestampMs = System.currentTimeMillis()
        )
        items.add(0, item)
        trimUnpinned()
        return item
    }

    fun togglePin(key: String) {
        val idx = items.indexOfFirst { it.key == key }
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
