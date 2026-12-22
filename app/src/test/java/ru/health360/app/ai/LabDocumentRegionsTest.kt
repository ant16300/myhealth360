package ru.health360.app.ai

import org.junit.Assert.*
import org.junit.Test

class LabDocumentRegionsTest {
    private val w = 360
    private val h = 300
    private fun image() = IntArray(w*h) { 55 }
    private fun rect(p: IntArray, x: Int, y: Int, a: Int, b: Int, color: Int) {
        for (yy in y until y+b) for (xx in x until x+a) p[yy*w+xx] = color
    }
    private fun sheet(p: IntArray, x: Int, y: Int, a: Int, b: Int, ink: Boolean = true) {
        rect(p,x,y,a,b,240)
        if(ink) for (yy in y+b/6 until y+b*5/6 step 14) rect(p,x+a/7,yy,a*5/7,2,40)
    }

    @Test fun separatedSheetsAreFlagged() {
        assertTrue(LabDocumentRegions.multiple(image().also { sheet(it,20,20,135,250); sheet(it,190,20,140,250) },w,h))
        assertTrue(LabDocumentRegions.multiple(image().also { sheet(it,45,10,270,120); sheet(it,45,160,270,125) },w,h))
    }

    @Test fun singleSheetAndUnmarkedBrightObjectsAreNotInventedAsDocuments() {
        assertFalse(LabDocumentRegions.multiple(image().also { sheet(it,40,20,270,260) },w,h))
        assertFalse(LabDocumentRegions.multiple(image().also { sheet(it,20,20,135,250); sheet(it,190,20,140,250,false) },w,h))
        assertFalse(LabDocumentRegions.multiple(image().also { sheet(it,0,0,360,300) },w,h))
        assertFalse(LabDocumentRegions.multiple(image().also { sheet(it,20,20,240,250); sheet(it,285,30,40,40) },w,h))
        assertFalse(LabDocumentRegions.multiple(image().also { sheet(it,40,20,270,260); rect(it,40,140,270,2,40) },w,h))
        assertFalse("Printed dark header band is not a second document", LabDocumentRegions.multiple(image().also { sheet(it,40,20,270,260); rect(it,40,140,270,20,10) },w,h))
    }
}
