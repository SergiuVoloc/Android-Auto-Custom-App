package com.sergiuvoloc.carlauncher

import com.sergiuvoloc.carlauncher.photos.DriveClient
import com.sergiuvoloc.carlauncher.photos.DriveFolder
import com.sergiuvoloc.carlauncher.settings.ConfigImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParsingTest {
    private val id = "1AbCdEfGhIjKlMnOp_-x"

    @Test
    fun `folder links`() {
        assertEquals(DriveFolder(id, null), DriveFolder.parse(" https://drive.google.com/drive/folders/$id?usp=sharing "))
        assertEquals(DriveFolder(id, null), DriveFolder.parse("https://drive.google.com/drive/u/0/folders/$id"))
        assertEquals(DriveFolder(id, "0-abc"), DriveFolder.parse("https://drive.google.com/drive/folders/$id?resourcekey=0-abc"))
        assertEquals(DriveFolder(id, null), DriveFolder.parse("https://drive.google.com/open?id=$id"))
        assertEquals(DriveFolder(id, null), DriveFolder.parse(id))
        assertNull(DriveFolder.parse("https://photos.app.goo.gl/abc"))
        assertNull(DriveFolder.parse(""))
    }

    @Test
    fun `import file in any order`() {
        val link = "https://drive.google.com/drive/folders/$id"
        val key = "x".repeat(39)
        assertEquals(ConfigImport(link, key), ConfigImport.parse("$key\r\n\r\n$link\r\n"))
        assertEquals(ConfigImport(link, null), ConfigImport.parse("\uFEFF$link"))
        assertEquals(ConfigImport(null, null), ConfigImport.parse("hello"))
    }

    @Test
    fun `thumbnail resizing`() {
        assertEquals("https://lh3.example/abc=s2668", DriveClient.resize("https://lh3.example/abc=s220"))
        assertNull(DriveClient.resize("https://lh3.example/abc"))
    }
}
