package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.network.RojDns
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class V23Test {
    @Test fun spacing(){
        for(width in listOf(276f,316f,336f,356f,396f,476f,836f)){
            val side=headerSide(width)
            assertTrue(width-2*side>=88f)
            if(width>=324f) assertTrue(side>=118f)
        }
    }

    @Test fun alternateAddress(){
        val all=listOf("a","b","c")
        assertEquals(listOf("b","c","a"),RojDns.rotate(all,1))
        assertEquals(all,RojDns.rotate(all,3))
        assertEquals(all.toSet(),RojDns.rotate(all,Int.MIN_VALUE).toSet())
        assertEquals(listOf("one"),RojDns.rotate(listOf("one"),99))
    }
}