package com.sergiuvoloc.carlauncher

import com.sergiuvoloc.carlauncher.settings.ConfigImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParsingTest {
    @Test
    fun `finds the client ID in an imported file`() {
        val id = "12345678-90ab-cdef-1234-567890abcdef"
        assertEquals(id, ConfigImport.clientId("\uFEFFClient ID: $id\r\n"))
        assertNull(ConfigImport.clientId("hello"))
    }
}
