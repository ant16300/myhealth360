package ru.health360.app.ai

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrOrientationTest {
    @Test fun allExifOrientationsPreservePixelPlacement() {
        val source = Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888)
        val a = Color.RED; val b = Color.GREEN; val c = Color.BLUE
        val d = Color.YELLOW; val e = Color.CYAN; val f = Color.MAGENTA
        source.setPixels(intArrayOf(a,b,c,d,e,f),0,3,0,0,3,2)
        val expected = listOf(
            intArrayOf(a,b,c,d,e,f),
            intArrayOf(c,b,a,f,e,d),
            intArrayOf(f,e,d,c,b,a),
            intArrayOf(d,e,f,a,b,c),
            intArrayOf(a,d,b,e,c,f),
            intArrayOf(d,a,e,b,f,c),
            intArrayOf(f,c,e,b,d,a),
            intArrayOf(c,f,b,e,a,d)
        )
        try {
            expected.forEachIndexed { index, pixels ->
                val result = OcrOrientation.correct(source,index+1)
                try {
                    assertEquals(if(index>=4)2 else 3,result.width)
                    assertEquals(if(index>=4)3 else 2,result.height)
                    val actual = IntArray(6)
                    result.getPixels(actual,0,result.width,0,0,result.width,result.height)
                    assertArrayEquals("EXIF orientation ${index+1}",pixels,actual)
                } finally { if(result !== source) result.recycle() }
            }
        } finally { source.recycle() }
    }
}
