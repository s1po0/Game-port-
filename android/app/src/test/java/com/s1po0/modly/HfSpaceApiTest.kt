package com.s1po0.modly

import com.s1po0.modly.net.HfSpaceApi
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class HfSpaceApiTest {

    @Test
    fun buildJoinDataSkipsStateInputs() {
        val named = listOf("\"FILE\"", "30", "5")
        val types = mapOf(10 to "image", 11 to "state", 12 to "slider", 13 to "state", 14 to "number")
        val json = HfSpaceApi.buildJoinData(named, listOf(10, 11, 12, 13, 14), types)
        assertEquals("[\"FILE\",null,\"30\",null,\"5\"]", json)
    }

    @Test
    fun buildJoinDataRejectsShapeMismatch() {
        try {
            HfSpaceApi.buildJoinData(listOf("\"FILE\""), listOf(10, 12), mapOf(10 to "image", 12 to "slider"))
            fail("expected CloudException")
        } catch (e: HfSpaceApi.CloudException) {
            assertEquals(HfSpaceApi.CloudException.Kind.SERVER, e.kind)
        }
    }

    @Test
    fun trimNumberFormatsIntegersWithoutDecimal() {
        assertEquals("5", HfSpaceApi.trimNumber(5.0))
        assertEquals("8000", HfSpaceApi.trimNumber(8000.0))
        assertEquals("5.5", HfSpaceApi.trimNumber(5.5))
    }
}
