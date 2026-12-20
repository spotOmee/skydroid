package com.skydroid.agentloop

import com.skydroid.protocol.Action
import com.skydroid.protocol.Observation
import com.skydroid.protocol.ScreenElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AgentGuardsTest {
    @Test
    fun localCommandsIncludeAndroidBackAndStripFillers() {
        assertEquals(LocalCommand.Stop, LocalCommand.parse("Please stop stop!"))
        assertEquals(LocalCommand.Home, LocalCommand.parse("okay go home"))
        assertEquals(LocalCommand.Back, LocalCommand.parse("go back"))
        assertEquals(LocalCommand.ScrollDown, LocalCommand.parse("scroll down"))
        assertNull(LocalCommand.parse("stop the timer"))
    }

    @Test
    fun riskGateFlagsSendAndDeleteButNotKeysOrFields() {
        val sendBtn = ScreenElement(1, "Button", "Send", "com.app:id/sendButton", 800.0, 1800.0, 200.0, 100.0)
        val delKey = ScreenElement(2, "Key", "Delete", "", 800.0, 1500.0, 150.0, 150.0)
        val msgBox = ScreenElement(3, "TextField", "Message", "", 100.0, 1800.0, 600.0, 100.0, editable = true)
        val obs = Observation(null, 1080.0, 2400.0, listOf(sendBtn, delKey, msgBox), appBundleID = "com.example.chat")

        assertNotNull(RiskGate.riskOf(Action.Tap(1), obs))
        assertNull(RiskGate.riskOf(Action.Tap(2), obs))
        assertNull(RiskGate.riskOf(Action.Tap(3), obs))
        assertNotNull(RiskGate.riskOf(Action.Enter, obs))
    }

    @Test
    fun screenTrustTracksKeypadAndFocusCorrectly() {
        val key = ScreenElement(1, "Key", "5", "", 200.0, 1000.0, 150.0, 150.0)
        val field = ScreenElement(2, "TextField", "Search", "", 50.0, 200.0, 900.0, 100.0, editable = true)
        val btn = ScreenElement(3, "Button", "Open", "", 50.0, 500.0, 300.0, 100.0)
        val obs = Observation(null, 1080.0, 2400.0, listOf(key, field, btn))

        assertEquals(ScreenTrust.AS_OBSERVED, ScreenTrust.AS_OBSERVED.after(Action.Tap(1), obs))
        assertEquals(ScreenTrust.FOCUS_ONLY, ScreenTrust.AS_OBSERVED.after(Action.Tap(2), obs))
        assertEquals(ScreenTrust.UNKNOWN, ScreenTrust.AS_OBSERVED.after(Action.Tap(3), obs))
        assertEquals(ScreenTrust.UNKNOWN, ScreenTrust.AS_OBSERVED.after(Action.Back, obs))
    }

    @Test
    fun transcriptExtensionChecksWords() {
        assertEquals(true, Transcript.extends("open Google Translate", "open Google Trans"))
        assertEquals(true, Transcript.endsInside("open the calc", "Calculator"))
    }

    @Test
    fun postComposerRecognizesAndroidXPackage() {
        val compose = ScreenElement(1, "Button", "Compose post", "", 880.0, 2000.0, 140.0, 140.0, clickable = true)
        val obs = Observation(null, 1080.0, 2400.0, listOf(compose), appBundleID = "com.twitter.android")
        assertEquals(true, PostComposer.requested("open X and create a new post", obs))
        assertEquals(compose, PostComposer.button(obs))
    }
}
