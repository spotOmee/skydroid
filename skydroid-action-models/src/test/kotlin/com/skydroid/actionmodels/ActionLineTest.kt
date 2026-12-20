package com.skydroid.actionmodels

import com.skydroid.protocol.Action
import com.skydroid.protocol.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionLineTest {
    @Test
    fun parsesCommonActions() {
        assertEquals(Action.Tap(12), ActionLine.parse("tap 12"))
        assertEquals(Action.Tap(7), ActionLine.parse("- **tap(7)** (the 7 key)"))
        assertEquals(Action.TapPoint(376.0, 870.0), ActionLine.parse("tap_xy(376, 870)"))
        assertEquals(Action.Type("hello \"world\""), ActionLine.parse("""type "hello \"world\"""""))
        assertEquals(Action.Enter, ActionLine.parse("enter"))
        assertEquals(Action.Back, ActionLine.parse("back"))
        assertEquals(Action.Home, ActionLine.parse("home"))
        assertEquals(Action.Swipe(SwipeDirection.UP), ActionLine.parse("swipe up"))
        assertEquals(Action.Open("Calculator"), ActionLine.parse("""open "Calculator""""))
        assertEquals(Action.Done("All set"), ActionLine.parse("""done "All set""""))
        assertNull(ActionLine.parse("Type the number into the box"))
    }

    @Test
    fun streamingParserSplitsRunTogetherActions() {
        val parser = ActionLineParser()
        assertEquals(
            listOf(Action.Tap(38), Action.TapPoint(376.0, 905.0)),
            parser.feed("tap 38tap_xy 376 905\n"),
        )
        assertEquals(
            listOf(Action.Tap(1), Action.Tap(2), Action.Back),
            parser.feed("tap 1, tap 2; back\n"),
        )
    }

    @Test
    fun normalizedCoordinatesConvertCleanly() {
        val screen = ModelCoordinates.NORMALIZED_1000.toScreen(Action.TapPoint(500.0, 250.0), 1080.0, 2400.0)
        assertEquals(Action.TapPoint(540.0, 600.0), screen)
    }
}
