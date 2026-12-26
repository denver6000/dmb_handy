package com.dmballesteros.dmbhandy.ui.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelNoteTest {
    @Test
    fun `the form names the model and says what won't work`() {
        assertEquals("Model: A1 mini", modelNote("030"))
        assertEquals("Model: X1C. Its camera isn't supported yet.", modelNote("00M"))
        assertEquals("Model: P2S. It isn't supported yet, so it won't connect.", modelNote("22E"))
        assertNull(modelNote("99Z"))
    }
}
