package kim.der.relaycn.rwforlwjglc.compat

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.lwjgl.glfw.GLFW.GLFW_KEY_A
import org.lwjgl.glfw.GLFW.GLFW_KEY_I
import org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL
import org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT
import org.lwjgl.glfw.GLFW.GLFW_KEY_N
import org.lwjgl.glfw.GLFW.GLFW_PRESS
import org.lwjgl.glfw.GLFW.GLFW_RELEASE

class KeyboardTest {
    @BeforeEach
    @AfterEach
    fun clear() {
        Keyboard.setComposing(false)
        Keyboard.releaseAll()
        while (Keyboard.next()) { /* 清空上轮输入事件。 */ }
    }

    @Test
    fun pairsPrintableTextWithPhysicalKeyAndPreservesRelease() {
        Keyboard.acceptKey(GLFW_KEY_A, GLFW_PRESS)
        Keyboard.acceptCodepoint('a'.code)
        Keyboard.acceptKey(GLFW_KEY_A, GLFW_RELEASE)
        Keyboard.finishPoll()
        assertTrue(Keyboard.next())
        assertEquals(30, Keyboard.getEventKey())
        assertEquals('a', Keyboard.getEventCharacter())
        assertTrue(Keyboard.getEventKeyState())
        assertTrue(Keyboard.next())
        assertEquals(30, Keyboard.getEventKey())
        assertFalse(Keyboard.getEventKeyState())
        assertFalse(Keyboard.next())
        assertFalse(Keyboard.isKeyDown(30))
    }

    @Test
    fun chineseCommitIsNotConvertedIntoHotkeys() {
        Keyboard.setComposing(true)
        Keyboard.acceptKey(GLFW_KEY_N, GLFW_PRESS)
        Keyboard.acceptKey(GLFW_KEY_I, GLFW_PRESS)
        Keyboard.acceptCodepoint('你'.code)
        Keyboard.finishPoll()
        assertTrue(Keyboard.next())
        assertEquals(0, Keyboard.getEventKey())
        assertEquals('你', Keyboard.getEventCharacter())
        assertTrue(Keyboard.next())
        assertFalse(Keyboard.getEventKeyState())
        assertFalse(Keyboard.next())
    }

    @Test
    fun losingFocusReleasesHeldModifiers() {
        Keyboard.acceptKey(GLFW_KEY_LEFT_CONTROL, GLFW_PRESS)
        Keyboard.finishPoll()
        assertTrue(Keyboard.isKeyDown(29))
        Keyboard.releaseAll()
        assertFalse(Keyboard.isKeyDown(29))
        assertTrue(Keyboard.next())
        assertTrue(Keyboard.getEventKeyState())
        assertTrue(Keyboard.next())
        assertFalse(Keyboard.getEventKeyState())
    }

    @Test
    fun compositionDoesNotSwallowReleaseOfPreviouslyHeldModifier() {
        Keyboard.acceptKey(GLFW_KEY_LEFT_SHIFT, GLFW_PRESS)
        Keyboard.finishPoll()
        Keyboard.setComposing(true)
        Keyboard.acceptKey(GLFW_KEY_LEFT_SHIFT, GLFW_RELEASE)
        Keyboard.finishPoll()
        assertFalse(Keyboard.isKeyDown(42))
        assertTrue(Keyboard.next())
        assertTrue(Keyboard.next())
        assertEquals(42, Keyboard.getEventKey())
        assertFalse(Keyboard.getEventKeyState())
        assertFalse(Keyboard.next())
    }
}
