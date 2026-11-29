package kim.der.relaycn.rwforlwjglc.runtime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.IOException
import java.io.InputStream
import java.io.UncheckedIOException

class AudioCloseTest {
    class Tracked : InputStream() {
        var closed = false
        var fail = false
        override fun read(): Int = -1
        override fun close() {
            closed = true
            if (fail) {
                throw IOException("close failed")
            }
        }
    }
    class Fixture {
        val source = Tracked()
        val bufferInputStream = Tracked()
        val bufferOutputStream = Tracked()
    }

    @Test
    fun closesAllOwnedResources() {
        val stream = Fixture()
        RuntimeFixes.closeAudioStreams(stream)
        assertTrue(stream.source.closed)
        assertTrue(stream.bufferInputStream.closed)
        assertTrue(stream.bufferOutputStream.closed)
    }

    @Test
    fun failureStillClosesRemainingResources() {
        val stream = Fixture()
        stream.bufferOutputStream.fail = true
        stream.source.fail = true
        val failure = assertThrows(UncheckedIOException::class.java) { RuntimeFixes.closeAudioStreams(stream) }
        assertEquals("close failed", failure.cause!!.message)
        assertEquals(1, failure.cause!!.suppressed.size)
        assertTrue(stream.source.closed)
        assertTrue(stream.bufferInputStream.closed)
    }
}
