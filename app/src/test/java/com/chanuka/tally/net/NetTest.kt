package com.chanuka.tally.net

import com.chanuka.tally.data.net.Net
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class NetTest {
    @Test fun lookupFailureGetsPlainWords() {
        val msg = Net.friendly(UnknownHostException("Unable to resolve host \"gmail.googleapis.com\""), "Gmail")
        assertTrue(msg.startsWith("Tally couldn't reach Gmail"))
        assertTrue(msg.contains("Private DNS"))
        assertTrue(!msg.contains("googleapis"))
    }
}
