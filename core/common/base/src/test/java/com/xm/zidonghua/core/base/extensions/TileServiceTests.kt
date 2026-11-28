package com.xm.zidonghua.core.base.extensions

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.*
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TileServiceTests {
    private lateinit var tile: TileService
    private val pendingIntents = mutableListOf<PendingIntent>()

    @Before fun setup() {
        tile = spy(Robolectric.buildService(TileService::class.java).create().get())
        if (Build.VERSION.SDK_INT >= 34) {
            doNothing().`when`(tile).startActivityAndCollapse(any(PendingIntent::class.java))
        } else {
            @Suppress("DEPRECATION")
            doNothing().`when`(tile).startActivityAndCollapse(any(Intent::class.java))
        }
    }

    @After fun cleanup() {
        pendingIntents.forEach(PendingIntent::cancel)
    }

    private fun launchedPendingIntent(times: Int): PendingIntent {
        val captor = ArgumentCaptor.forClass(PendingIntent::class.java)
        verify(tile, times(times)).startActivityAndCollapse(captor.capture())
        return captor.value.also { pendingIntents += it }
    }

    private fun launchIntent(id: Long, smart: Boolean) = Intent(tile, Activity::class.java)
        .putExtra("scenarioId", id)
        .putExtra("isSmart", smart)

    @Test fun `reusing the tile launcher updates the selected scene id`() {
        tile.startActivityAndCollapseCompat(launchIntent(8, false))
        val first = launchedPendingIntent(1)
        tile.startActivityAndCollapseCompat(launchIntent(9, false))
        assertEquals(first, launchedPendingIntent(2))
        assertEquals(9L, shadowOf(first).savedIntent.getLongExtra("scenarioId", -1))
        assertFalse(shadowOf(first).savedIntent.getBooleanExtra("isSmart", true))
        assertTrue(first.isImmutable)
    }

    @Test fun `switching from simple to smart updates both launcher parameters`() {
        tile.startActivityAndCollapseCompat(launchIntent(8, false))
        val first = launchedPendingIntent(1)
        tile.startActivityAndCollapseCompat(launchIntent(13, true))
        assertEquals(first, launchedPendingIntent(2))
        assertEquals(13L, shadowOf(first).savedIntent.getLongExtra("scenarioId", -1))
        assertTrue(shadowOf(first).savedIntent.getBooleanExtra("isSmart", false))
        assertTrue(first.isImmutable)
    }

    @Test
    @Config(sdk = [33])
    fun `older Android forwards the selected scene intent directly`() {
        val intent = launchIntent(13, true)
        tile.startActivityAndCollapseCompat(intent)
        @Suppress("DEPRECATION")
        verify(tile).startActivityAndCollapse(intent)
    }
}
