package com.example.voicetomidi.project

import org.junit.Assert.assertEquals
import org.junit.Test

class BackingTakeTest {
    @Test fun `le demarrage retarde du micro est ajoute a la position du projet`() {
        val take = BackingTake(1, 120, 4000, 1000000)
        assertEquals(4200L, take.offsetMs(-200))
        assertEquals(4500L, take.offsetMs(-200) + 300)
    }
    @Test fun `la position du projet reste le repli pour une source sans horloge materielle`() {
        assertEquals(2500L, BackingTake(1, 90, 2500, 1000000).offsetMs(null))
    }
}
