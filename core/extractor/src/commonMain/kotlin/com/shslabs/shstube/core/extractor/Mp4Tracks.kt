package com.shslabs.shstube.core.extractor

/** Read a complete moov/trak/mdia/hdlr table from a prefix. A partial table is inconclusive. */
internal fun mp4HasAudio(head: ByteArray): Boolean? {
    val bytes = java.nio.ByteBuffer.wrap(head)
    val handlers = mutableListOf<String>()
    fun scan(start: Int, end: Int, depth: Int): Boolean {
        var at = start
        while (at <= end - 8) {
            val size = bytes.getInt(at)
            if (size !in 8..(end - at)) return false
            val type = String(head, at + 4, 4, Charsets.US_ASCII)
            if (type == when (depth) { 0 -> "moov"; 1 -> "trak"; 2 -> "mdia"; else -> "hdlr" }) {
                if (depth == 3) {
                    if (size < 20) return false
                    handlers += String(head, at + 16, 4, Charsets.US_ASCII)
                    return true
                }
                val count = handlers.size
                if (!scan(at + 8, at + size, depth + 1) || handlers.size == count) return false
                if (depth == 0) return true
            }
            at += size
        }
        return at == end
    }
    if (!scan(0, head.size, 0) || "vide" !in handlers) return null
    return "soun" in handlers
}
