package com.xm.zidonghua.recording.ui

import android.app.Application
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.xm.zidonghua.core.domain.model.action.SystemAction.Type as SystemActionType
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RecordingNavigationKeysTests {
    private val keys = RecordingNavigationKeys()
    private val actions = mutableListOf<SystemActionType>()
    private fun event(action: Int, code: Int = KeyEvent.KEYCODE_BACK, repeat: Int = 0, device: Int = 1, flags: Int = 0) =
        KeyEvent(100, 200, action, code, repeat, 0, device, 0, flags, InputDevice.SOURCE_KEYBOARD)
    private fun send(event: KeyEvent, canRecord: Boolean = true) = keys.onKeyEvent(event,canRecord,actions::add)

    @Test fun `both halves pass through and physical navigation records once after key up`() {
        for ((code,type) in listOf(KeyEvent.KEYCODE_BACK to SystemActionType.BACK,KeyEvent.KEYCODE_HOME to SystemActionType.HOME,KeyEvent.KEYCODE_APP_SWITCH to SystemActionType.RECENT_APPS)) {
            actions.clear()
            assertFalse(send(event(KeyEvent.ACTION_DOWN,code)))
            assertTrue(actions.isEmpty())
            assertFalse(send(event(KeyEvent.ACTION_UP,code)))
            assertEquals(listOf(type),actions)
        }
    }

    @Test fun `global action virtual keys do not record their own replay`() {
        assertFalse(send(event(KeyEvent.ACTION_DOWN,device=KeyCharacterMap.VIRTUAL_KEYBOARD)))
        assertFalse(send(event(KeyEvent.ACTION_UP,device=KeyCharacterMap.VIRTUAL_KEYBOARD)))
        assertTrue(actions.isEmpty())
    }

    @Test fun `repeating a held key records only one action`() {
        send(event(KeyEvent.ACTION_DOWN))
        send(event(KeyEvent.ACTION_DOWN,repeat=1))
        send(event(KeyEvent.ACTION_DOWN,repeat=2))
        send(event(KeyEvent.ACTION_UP))
        send(event(KeyEvent.ACTION_UP))
        assertEquals(listOf(SystemActionType.BACK),actions)
    }

    @Test fun `canceled key up never adds a step and still passes through`() {
        assertFalse(send(event(KeyEvent.ACTION_DOWN)))
        assertFalse(send(event(KeyEvent.ACTION_UP,flags=KeyEvent.FLAG_CANCELED)))
        assertTrue(actions.isEmpty())
    }

    @Test fun `capture pause between key down and up drops recording without splitting delivery`() {
        assertFalse(send(event(KeyEvent.ACTION_DOWN)))
        keys.reset()
        assertFalse(send(event(KeyEvent.ACTION_UP)))
        assertTrue(actions.isEmpty())
    }

    @Test fun `keys during replay or inactive capture cannot add steps`() {
        assertFalse(send(event(KeyEvent.ACTION_DOWN),false))
        assertFalse(send(event(KeyEvent.ACTION_UP),true))
        send(event(KeyEvent.ACTION_DOWN))
        assertFalse(send(event(KeyEvent.ACTION_UP),false))
        assertTrue(actions.isEmpty())
    }

    @Test fun `unrelated keys and unmatched key up stay untouched`() {
        assertFalse(send(event(KeyEvent.ACTION_UP)))
        assertFalse(send(event(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP)))
        assertFalse(send(event(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_VOLUME_UP)))
        assertTrue(actions.isEmpty())
    }
}
