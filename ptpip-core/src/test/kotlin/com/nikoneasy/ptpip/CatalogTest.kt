package com.nikoneasy.ptpip

import java.net.SocketException
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class CatalogTest {
    @Test fun resumeWithoutRepeatingCompletedReads() = runBlocking {
        val catalog = Catalog()
        val snapshot = mapOf(1u to (1u..6030u).toList())
        catalog.refresh(snapshot)
        val calls = mutableListOf<UInt>()
        var fail = true
        suspend fun read(id: UInt): CameraObject {
            calls.add(id)
            if (fail && id == 13u) throw SocketException("Connection reset")
            val date = if (id == 6030u) "20260101T000000" else "20261201T000000"
            return CameraObject(id, 1u, 0, 100, "test.jpg", date, ObjectKind.JPEG)
        }
        val sizes = mutableListOf<Int>()
        assertFailsWith<SocketException> { catalog.page(::read) { sizes.add(it.size) } }
        assertEquals((1..12).toList(), sizes)
        assertFalse(catalog.refresh(snapshot))
        fail = false
        catalog.page(::read) { sizes.add(it.size) }
        assertEquals((1..30).toList(), sizes)
        assertEquals(listOf(1u, 6030u) + (2u..13u).toList() + (13u..30u).toList(), calls)
        catalog.page(::read) {}
        assertEquals(60, catalog.items.size)
        assertTrue(catalog.refresh(mapOf(1u to listOf(55u))))
        assertTrue(catalog.items.isEmpty())
        catalog.page(::read) {}
        assertEquals(55u, catalog.items.single().handle)
    }
}
