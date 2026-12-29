package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RojV17QaTest {
    @Test fun repair() {
        for (base in listOf(0xff100203.toInt(),0xffdddded.toInt())) {
            val clean = IntArray(180*92) { base + (it/180/4)*65536 }
            val data = clean.copyOf()
            for (x in 20..159) for (y in 20..71) data[y*180+x] = if (x%9 < 6) -1 else 0xff000089.toInt()
            assertTrue(RojSurfaceRepair.reconstruct(data,180,92,20))
            assertTrue(clean.indices.all { kotlin.math.abs((clean[it] shr 16 and 255)-(data[it] shr 16 and 255)) <= 1 && (data[it] and 65535)==(base and 65535) })
        }
    }
    @Test fun rescueGlyphButKeepFrame() {
        val pixels=IntArray(300*100) { -1 }
        for (i in 0..99) pixels[300*i+7]=0xff000000.toInt()
        for (y in 30..60) for (x in 33..55) pixels[300*y+x]=0xff111111.toInt()
        val expanded=RojSurfaceRepair.extend(pixels,300,100,intArrayOf(68,32,244,76))
        assertArrayEquals(intArrayOf(33,30,244,76),expanded)
    }
    @Test fun refuseArt() {
        val a = IntArray(6000) { if (it%100 < 22) -1 else 0xff000000.toInt() }
        val copy = a.copyOf()
        assertFalse(RojSurfaceRepair.reconstruct(a,100,60,12))
        assertArrayEquals(copy,a)
        assertEquals("work",RojTranslatorConfig().panelVisibility)
    }
}
