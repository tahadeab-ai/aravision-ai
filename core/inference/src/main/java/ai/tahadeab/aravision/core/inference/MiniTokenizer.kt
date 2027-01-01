package ai.tahadeab.aravision.core.inference

import android.icu.text.BreakIterator
import android.util.Base64
import android.util.JsonReader
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

/** Fixed MiniLM Unigram vocabulary and precompiled normalizer. Construct off the UI thread. */
class MiniTokenizer(file: File) {
    private val pieces = arrayOfNulls<String>(250002)
    private val scores = DoubleArray(pieces.size)
    private val table = IntArray(524288) { -1 }
    private var longest = 0
    private lateinit var mapping: ByteBuffer
    private val special = Regex("<s>|</s>|<unk>|<pad>|<mask>")
    private val whitespace = Regex("[\\p{Z}\\t-\\r\\u0085]+")

    init {
        require(file.length() == 9081518L)
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                hash.update(buffer, 0, n)
            }
        }
        require(hash.digest().joinToString("") { "%02x".format(Locale.ROOT, it) } ==
            "2c3387be76557bd40970cec13153b3bbf80407865484b209e655e5e4729076b8")
        JsonReader(file.bufferedReader()).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "normalizer", "model" -> {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "precompiled_charsmap" -> mapping = ByteBuffer.wrap(
                                    Base64.decode(reader.nextString(), Base64.DEFAULT)
                                ).order(ByteOrder.LITTLE_ENDIAN)
                                "vocab" -> loadVocabulary(reader)
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }
        check(::mapping.isInitialized && pieces[3] == "<unk>" && pieces.last() == "<mask>")
    }

    private fun slot(hash: Int) = (hash xor (hash ushr 16)) and (table.size - 1)

    private fun loadVocabulary(reader: JsonReader) {
        reader.beginArray()
        var id = 0
        while (reader.hasNext()) {
            reader.beginArray()
            val token = reader.nextString()
            pieces[id] = token
            scores[id] = reader.nextDouble()
            reader.endArray()
            longest = maxOf(longest, token.length)
            var index = slot(token.hashCode())
            while (table[index] >= 0) index = (index + 1) and (table.size - 1)
            table[index] = id++
        }
        reader.endArray()
        require(id == pieces.size)
    }

    // SentencePiece stores a little-endian double-array trie followed by NUL-terminated UTF-8.
    private fun mapped(bytes: ByteArray): String? {
        fun unit(index: Int) = mapping.getInt(4 + index * 4)
        fun offset(value: Int) = (value ushr 10) shl ((value and 512) ushr 6)
        var node = offset(unit(0))
        for (byte in bytes) {
            val key = byte.toInt() and 255
            if (key == 0) return null
            node = node xor key
            val value = unit(node)
            if (value < 0 || (value and 255) != key) return null
            node = node xor offset(value)
            if ((value and 256) != 0) {
                val first = 4 + mapping.getInt(0) + (unit(node) and Int.MAX_VALUE)
                var end = first
                while (mapping.get(end).toInt() != 0) end++
                return String(mapping.array(), first, end - first, Charsets.UTF_8)
            }
        }
        return null
    }

    private fun normalize(input: String): String = buildString {
        val boundaries = BreakIterator.getCharacterInstance(Locale.ROOT)
        boundaries.setText(input)
        var start = boundaries.first()
        while (start < input.length) {
            val end = boundaries.next()
            val bytes = input.substring(start, end).toByteArray()
            val whole = if (bytes.size < 6) mapped(bytes) else null
            if (whole != null) append(whole)
            else {
                var i = start
                while (i < end) {
                    val next = i + Character.charCount(input.codePointAt(i))
                    val character = input.substring(i, next)
                    append(mapped(character.toByteArray()) ?: character)
                    i = next
                }
            }
            start = end
        }
    }

    // Viterbi over UTF-16 offsets. Unknown edges cover one whole code point.
    private fun segment(word: String, output: MutableList<Long>) {
        val cost = DoubleArray(word.length + 1) { Double.NEGATIVE_INFINITY }
        val parent = IntArray(cost.size)
        val ids = IntArray(cost.size)
        cost[0] = 0.0
        var i = 0
        while (i < word.length) {
            val next = i + Character.charCount(word.codePointAt(i))
            var single = false
            var hash = 0
            for (end in i + 1..minOf(word.length, i + longest)) {
                hash = 31 * hash + word[end - 1].code
                var index = slot(hash)
                while (table[index] >= 0) {
                    val id = table[index]
                    val piece = checkNotNull(pieces[id])
                    if (piece.length == end - i && word.startsWith(piece, i)) {
                        if (end == next) single = true
                        val candidate = cost[i] + scores[id]
                        if (candidate > cost[end]) {
                            cost[end] = candidate
                            parent[end] = i
                            ids[end] = id
                        }
                        break
                    }
                    index = (index + 1) and (table.size - 1)
                }
            }
            if (!single && cost[i] - 30.3647518157959 > cost[next]) {
                cost[next] = cost[i] - 30.3647518157959
                parent[next] = i
                ids[next] = 3
            }
            i = next
        }
        val reversed = ArrayList<Int>()
        i = word.length
        while (i > 0) {
            if (ids[i] != 3 || reversed.lastOrNull() != 3) reversed.add(ids[i])
            i = parent[i]
        }
        for (id in reversed.asReversed()) {
            if (output.size == 127) break
            output.add(id.toLong())
        }
    }

    fun encode(text: String): LongArray {
        require(text.length <= 32768)
        val output = arrayListOf(0L)
        fun ordinary(part: String) {
            if (part.isEmpty() || output.size >= 127) return
            for (word in normalize(part).split(whitespace)) {
                if (word.isNotEmpty()) segment(if (word.startsWith('▁')) word else "▁" + word, output)
                if (output.size >= 127) return
            }
        }
        var offset = 0
        for (match in special.findAll(text)) {
            ordinary(text.substring(offset, match.range.first))
            if (output.size >= 127) break
            output.add(when (match.value) {
                "<s>" -> 0L
                "<pad>" -> 1L
                "</s>" -> 2L
                "<unk>" -> 3L
                else -> 250001L
            })
            offset = match.range.last + 1
        }
        ordinary(text.substring(offset))
        output.add(2L)
        return output.toLongArray()
    }
}
