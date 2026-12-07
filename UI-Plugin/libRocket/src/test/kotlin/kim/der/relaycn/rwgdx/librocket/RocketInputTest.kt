package kim.der.relaycn.rwgdx.librocket

import com.badlogic.gdx.Input
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RocketInputTest {
    @Test fun translatesInputInsteadOfPassingGdxCodesToRocket() {
        assertEquals(12, RocketInput.key(Input.Keys.A))
        assertEquals(37, RocketInput.key(Input.Keys.Z))
        assertEquals(2, RocketInput.key(Input.Keys.NUM_0))
        assertEquals(72, RocketInput.key(Input.Keys.ENTER))
        assertEquals(81, RocketInput.key(Input.Keys.ESCAPE))
        assertEquals(91, RocketInput.key(Input.Keys.FORWARD_DEL))
        assertEquals(1, RocketInput.button(Input.Buttons.RIGHT))
        assertNull(RocketInput.key(-1))
        assertNull(RocketInput.button(-1))
    }
}
