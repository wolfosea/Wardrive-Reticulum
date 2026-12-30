package net.reticulum.wardrive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class MiniJsonTest {
    @Test
    fun parsesNestedValuesAndEscapes() {
        val v = MiniJson.parse("""{"a":[1,-2.5e1,true,false,null,"x\nA\"y"],"b":{"c":{}}}""") as Map<*, *>
        val a = v["a"] as List<*>
        assertEquals(1.0, a[0]); assertEquals(-25.0, a[1]); assertEquals(true, a[2]); assertEquals(false, a[3])
        assertNull(a[4]); assertEquals("x\nA\"y", a[5])
        assertEquals(emptyMap<String, Any?>(), (v["b"] as Map<*, *>)["c"])
    }

    @Test
    fun rejectsMalformedInput() {
        for (bad in listOf("", "{", "[1,", "{\"a\" 1}", "tru", "\"abc", "[1] x", "{'a':1}")) {
            try { MiniJson.parse(bad); fail("accepted: $bad") } catch (_: MiniJson.ParseException) { }
        }
    }
}
