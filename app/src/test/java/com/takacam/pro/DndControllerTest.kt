package com.takacam.pro

import com.takacam.pro.data.DndController
import com.takacam.pro.data.DndPlatformAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DndControllerTest {

    private class FakeDndPlatformAdapter(
        var granted: Boolean = true,
        var currentFilter: Int = DndController.FILTER_ALL
    ) : DndPlatformAdapter {
        val appliedFilters = mutableListOf<Int>()

        override fun isPolicyAccessGranted(): Boolean = granted

        override fun getCurrentInterruptionFilter(): Int = currentFilter

        override fun setInterruptionFilter(filter: Int) {
            currentFilter = filter
            appliedFilters.add(filter)
        }
    }

    @Test
    fun enableSilence_savesPreviousFilterAndRestoresOnExit() {
        val adapter = FakeDndPlatformAdapter(
            granted = true,
            currentFilter = DndController.FILTER_PRIORITY
        )
        val controller = DndController(adapter)

        val enabled = controller.enableSilenceIfAllowed(autoBlockEnabled = true)
        assertTrue(enabled)
        assertTrue(controller.isDndActive.value)
        assertEquals(DndController.FILTER_PRIORITY, controller.savedPreviousFilter)
        assertEquals(DndController.FILTER_NONE, adapter.currentFilter)
        assertEquals(listOf(DndController.FILTER_NONE), adapter.appliedFilters)

        val restored = controller.restorePreviousFilter()
        assertTrue(restored)
        assertFalse(controller.isDndActive.value)
        assertNull(controller.savedPreviousFilter)
        assertEquals(DndController.FILTER_PRIORITY, adapter.currentFilter)
        assertEquals(
            listOf(DndController.FILTER_NONE, DndController.FILTER_PRIORITY),
            adapter.appliedFilters
        )

        // Repeated restore is a clean no-op
        assertFalse(controller.restorePreviousFilter())
        assertEquals(2, adapter.appliedFilters.size)
    }

    @Test
    fun doubleEnable_neverOverwritesOriginalPreviousFilter() {
        val adapter = FakeDndPlatformAdapter(
            granted = true,
            currentFilter = DndController.FILTER_ALL
        )
        val controller = DndController(adapter)

        assertTrue(controller.enableSilenceIfAllowed(autoBlockEnabled = true))
        assertEquals(DndController.FILTER_ALL, controller.savedPreviousFilter)
        assertEquals(DndController.FILTER_NONE, adapter.currentFilter)

        // Second enable call while already active MUST NOT overwrite FILTER_ALL with FILTER_NONE
        assertTrue(controller.enableSilenceIfAllowed(autoBlockEnabled = true))
        assertEquals(DndController.FILTER_ALL, controller.savedPreviousFilter)
        assertEquals(listOf(DndController.FILTER_NONE), adapter.appliedFilters)

        // Exiting restores original FILTER_ALL, never stuck on FILTER_NONE
        assertTrue(controller.restorePreviousFilter())
        assertEquals(DndController.FILTER_ALL, adapter.currentFilter)
    }

    @Test
    fun ungrantedOrDisabled_isStrictNoOp() {
        val ungrantedAdapter = FakeDndPlatformAdapter(
            granted = false,
            currentFilter = DndController.FILTER_ALL
        )
        val ungrantedController = DndController(ungrantedAdapter)
        assertFalse(ungrantedController.enableSilenceIfAllowed(autoBlockEnabled = true))
        assertFalse(ungrantedController.isDndActive.value)
        assertTrue(ungrantedAdapter.appliedFilters.isEmpty())
        assertFalse(ungrantedController.restorePreviousFilter())

        val disabledAdapter = FakeDndPlatformAdapter(
            granted = true,
            currentFilter = DndController.FILTER_ALARMS
        )
        val disabledController = DndController(disabledAdapter)
        assertFalse(disabledController.enableSilenceIfAllowed(autoBlockEnabled = false))
        assertFalse(disabledController.isDndActive.value)
        assertTrue(disabledAdapter.appliedFilters.isEmpty())
        assertEquals(DndController.FILTER_ALARMS, disabledAdapter.currentFilter)
    }

    @Test
    fun subsequentForegroundSession_capturesUpdatedSystemFilter() {
        val adapter = FakeDndPlatformAdapter(
            granted = true,
            currentFilter = DndController.FILTER_ALL
        )
        val controller = DndController(adapter)

        // Session 1
        assertTrue(controller.enableSilenceIfAllowed(true))
        assertTrue(controller.restorePreviousFilter())
        assertEquals(DndController.FILTER_ALL, adapter.currentFilter)

        // User changes system filter while outside app, then reopens Taka Cam
        adapter.currentFilter = DndController.FILTER_ALARMS
        assertTrue(controller.enableSilenceIfAllowed(true))
        assertEquals(DndController.FILTER_ALARMS, controller.savedPreviousFilter)
        assertEquals(DndController.FILTER_NONE, adapter.currentFilter)

        assertTrue(controller.restorePreviousFilter())
        assertEquals(DndController.FILTER_ALARMS, adapter.currentFilter)
    }
}
