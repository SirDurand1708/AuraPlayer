package com.amurayada.music.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandsFreeViewModelTest {

    @Test
    fun `setManualMode toggles hands free state`() {
        val vm = HandsFreeViewModel()
        assertFalse(vm.isHandsFreeMode.value)

        vm.setManualMode(true)
        assertTrue(vm.isHandsFreeMode.value)

        vm.setManualMode(false)
        assertFalse(vm.isHandsFreeMode.value)
    }
}
