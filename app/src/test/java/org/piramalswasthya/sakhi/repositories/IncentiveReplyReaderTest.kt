package org.piramalswasthya.sakhi.repositories

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException

class IncentiveReplyReaderTest {

    private data class Row(val id: Long, val name: String?)

    private fun read(json: String) = readIncentiveReply(json.reader(), Row::class.java)

    @Test
    fun `reads rows and ignores fields the app does not use`() {
        val reply = read(
            """{"data":[{"id":1,"name":"A","documents":[{"doc":"AAAA"}]},{"id":2}],"status":"OK","statusCode":200,"errorMessage":"Success"}"""
        )
        assertEquals(200, reply.statusCode)
        assertEquals("Success", reply.errorMessage)
        assertEquals(listOf(Row(1, "A"), Row(2, null)), reply.data)
    }

    @Test
    fun `reads a list sent as a string`() {
        assertEquals(listOf(Row(1, null)), read("""{"statusCode":200,"data":"[{\"id\":1}]"}""").data)
    }

    @Test
    fun `an error reply has no rows`() {
        val reply = read("""{"statusCode":5000,"errorMessage":null,"data":{"a":1}}""")
        assertEquals(5000, reply.statusCode)
        assertNull(reply.errorMessage)
        assertTrue(reply.data.isEmpty())
    }

    @Test
    fun `an empty reply or one without a status is an error`() {
        assertThrows(EOFException::class.java) { read("") }
        assertThrows(IllegalStateException::class.java) { read("""{"data":[]}""") }
        assertThrows(IllegalStateException::class.java) { read("""{"statusCode":200}""") }
        assertThrows(IllegalStateException::class.java) { read("""{"statusCode":200,"data":"oops"}""") }
    }
}
