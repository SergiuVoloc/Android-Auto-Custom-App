package com.sergiuvoloc.carlauncher

import com.sergiuvoloc.carlauncher.photos.CropMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    @Test
    fun `every shape fills the screen`() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 1000 to 1000, 8000 to 1000, 300 to 200)) {
            val crop = CropMath.cover(w, h, 2000, 1200)
            assertTrue("$w x $h", crop.dx <= 0.01f && crop.dy <= 0.01f)
            assertTrue("$w x $h", crop.dx + w * crop.scale >= 1999.9f)
            assertTrue("$w x $h", crop.dy + h * crop.scale >= 1199.9f)
        }
    }

    @Test
    fun `landscape is centred and portrait keeps more of the top`() {
        assertEquals(-150f, CropMath.cover(2000, 1500, 2000, 1200).dy, 0.01f)
        val portrait = CropMath.cover(3000, 4000, 2000, 1200)
        val hiddenTop = -portrait.dy
        val hiddenBottom = 4000 * portrait.scale - 1200 - hiddenTop
        assertTrue(hiddenTop < hiddenBottom)
    }
}
