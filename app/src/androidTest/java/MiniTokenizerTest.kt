package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.inference.MiniTokenizer
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class MiniTokenizerTest {
    // Reference IDs from the pinned tokenizer.json via Hugging Face Tokenizers.
    @Test fun referenceVectors() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val tokenizer = MiniTokenizer(File(ctx.noBackupFilesDir, "mini/tokenizer.json"))
        fun verify(input: String, vararg ids: Long) = assertArrayEquals(ids, tokenizer.encode(input))
        verify("", 0, 2)
        verify("simple English receipt", 0, 8781, 14941, 27747, 3442, 18, 2)
        verify("أهلاً وسهلاً", 0, 46287, 258, 703, 65, 70281, 258, 703, 2)
        verify("رقم الفاتورة INV-42 بتاريخ ٢٠٢٦/٠١/٠٥", 0, 20121, 6350, 396, 47222, 5881, 856, 124596, 130879, 86606, 52909, 78861, 86835, 64, 52909, 68452, 64, 52909, 67347, 2)
        verify("المبلغ الإجمالي: ١٥٠٫٥٠ ريال", 0, 906, 61539, 6094, 117045, 179, 12, 47741, 67347, 52909, 73055, 67347, 52909, 87156, 2)
        verify("NFKC ﬁ Ａ ﻻ أ é", 0, 541, 86371, 441, 809, 62, 1327, 1333, 393, 2)
        verify("Invoice\tTotal\nUSD 49.50", 0, 360, 965, 2980, 33867, 19052, 7218, 5, 2525, 2)
        verify("رقم\u200fالفاتورة \u200eABC-123", 0, 20121, 6350, 396, 47222, 47457, 9, 48636, 2)
        verify("😀🧪 ledger", 0, 21119, 3, 12441, 1505, 2)
        verify("hello<mask>hi", 0, 33600, 31, 250001, 1274, 2)
        val truncated = tokenizer.encode("hello " + "المبلغ ".repeat(160))
        assertArrayEquals(longArrayOf(0, 33600, 31) + LongArray(124) { if (it % 2 == 0) 906L else 61539L } + 2L, truncated)
    }
}
