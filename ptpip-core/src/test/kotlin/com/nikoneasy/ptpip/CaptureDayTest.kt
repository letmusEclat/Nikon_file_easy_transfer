package com.nikoneasy.ptpip

import java.time.LocalDate
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class CaptureDayTest {
    private val target = LocalDate.of(2026, 12, 22)

    @Test fun narrowSliceAndBoundProbeCount() = runBlocking {
        val visited = mutableSetOf<Int>()
        val window = locateDay(6024, target) { index ->
            assertTrue(index in 0 until 6024)
            assertTrue(visited.add(index))
            when {
                index < 3456 -> target.plusDays(4)
                index < 3480 -> target
                else -> target.minusDays(10)
            }
        }
        println("Day lookup: ${visited.size} probes for 6024 ordered entries")
        assertEquals(DaySlice(3456, 3480, DayNavigation(target.minusDays(10), target.plusDays(4))), window)
        assertTrue(visited.size <= 35)
    }

    @Test fun missingDaySkipsGapsAndHandlesBothEnds() = runBlocking {
        val dates = listOf(target.plusDays(5), target.plusDays(5), target.minusDays(3))
        assertEquals(DaySlice(2, 2, DayNavigation(dates.last(), dates.first())), locateDay(3, target, dates::get))
        assertEquals(DaySlice(0, 0, DayNavigation(dates.first(), null)), locateDay(3, target.plusDays(6), dates::get))
        assertEquals(DaySlice(3, 3, DayNavigation(null, dates.last())), locateDay(3, target.minusDays(4), dates::get))
        assertEquals(DaySlice(0, 0, DayNavigation()), locateDay(0, target) { error("Empty index") })
    }

    @Test fun sameDayCoversWholeRange() = runBlocking {
        assertEquals(DaySlice(0, 6024, DayNavigation()), locateDay(6024, target) { target })
    }

    @Test fun missingDatesAndUnsortedSamplesDisableShortcut() = runBlocking {
        assertNull(locateDay(64, target) { null })
        assertNull(locateDay(64, target) { target.plusDays(it.toLong()) })
    }

    @Test fun resetAndStepBackTwiceWithoutLoadingGalleryPages() = runBlocking {
        val index = mapOf(1u to (1u..2879u).toList())
        val cache = mutableMapOf<UInt, CameraObject>()
        suspend fun preview(day: LocalDate?): Catalog {
            val catalog = Catalog(day)
            catalog.refresh(index)
            catalog.prepare(fetch = { id ->
                cache.getOrPut(id) {
                    val date = when {
                        id <= 2450u -> "20261128"
                        id <= 2820u -> "20261212"
                        else -> "20261219"
                    }
                    CameraObject(id, 1u, 0, 1, "x.jpg", date + "T121500", ObjectKind.JPEG)
                }
            })
            assertTrue(catalog.items.isEmpty())
            assertEquals(0, catalog.scanned)
            return catalog
        }
        val latest = preview(GalleryFilter().day).latestDay
        assertEquals(LocalDate.of(2026, 12, 19), latest)
        val first = preview(latest).navigation
        assertNull(first.newer)
        assertEquals(LocalDate.of(2026, 12, 12), first.older)
        val second = preview(first.older).navigation
        assertEquals(latest, second.newer)
        assertEquals(LocalDate.of(2026, 11, 28), second.older)
        assertNull(preview(second.older).navigation.older)
        assertTrue(cache.size < 75)
    }

    @Test fun newestDayIgnoresRowOrderAndClearsAfterRefresh() = runBlocking {
        val catalog = Catalog()
        catalog.refresh(mapOf(1u to listOf(1u, 2u, 3u)))
        catalog.prepare(fetch = { id ->
            val date = listOf("", "20261001", "20261219", "20261115")[id.toInt()]
            CameraObject(id, 1u, 0, 1, "x.jpg", date + "T141000", ObjectKind.JPEG)
        })
        assertEquals(LocalDate.of(2026, 12, 19), catalog.latestDay)
        catalog.refresh(emptyMap())
        assertNull(catalog.latestDay)
    }

    @Test fun cameraDayUsesLocalCalendarDate() {
        fun day(stamp: String) = CameraObject(1u, 1u, 0, 1, "x.mov", stamp, ObjectKind.VIDEO).captureDay
        assertEquals(target, day("20261222T235959"))
        assertEquals(LocalDate.of(2024, 2, 29), day("20240229T000000"))
        assertNull(day("20260229T000000"))
        assertNull(day("00000000"))
        assertNull(day(""))
    }

    @Test fun sparseFilterStopsAndResumesAtNextCandidate() = runBlocking {
        val catalog = Catalog()
        catalog.refresh(mapOf(1u to (1u..123u).toList()))
        val examined = mutableListOf<UInt>()
        suspend fun advance() = catalog.page(
            fetch = { CameraObject(it, 1u, 0, 1, "x.mov", "20261222T150000", ObjectKind.VIDEO) },
            matches = { examined.add(it.handle); it.handle == 2u }
        ) {}
        advance()
        assertEquals(60, catalog.scanned)
        assertTrue(catalog.blockLimited)
        assertTrue(catalog.items.isEmpty())
        advance()
        assertEquals(120, catalog.scanned)
        assertTrue(catalog.blockLimited)
        advance()
        assertEquals((123u downTo 1u).toList(), examined)
        assertEquals(2u, catalog.items.single().handle)
        assertFalse(catalog.blockLimited)
    }

    @Test fun ascendingIndexRestrictsRatingChecksToSelectedDay() = runBlocking {
        val catalog = Catalog(target)
        catalog.refresh(mapOf(1u to (1u..6000u).toList()))
        val reads = mutableSetOf<UInt>()
        val rated = mutableListOf<UInt>()
        catalog.page(
            fetch = {
                assertTrue(reads.add(it))
                val date = when {
                    it < 3000u -> "20261019"
                    it < 3004u -> "20261222"
                    else -> "20261224"
                }
                CameraObject(it, 1u, 0, 1, "x.jpg", date + "T135629", ObjectKind.JPEG)
            },
            matches = { rated.add(it.handle) }
        ) {}
        assertEquals((3003u downTo 3000u).toList(), rated)
        assertEquals(4, catalog.total)
        assertEquals(DayNavigation(LocalDate.of(2026, 10, 19), target.plusDays(2)), catalog.navigation)
        assertTrue(reads.size < 45)
    }

    @Test fun bulkVisitHonoursDayAndDoesNotStopAfterFirstPage() = runBlocking {
        val catalog = Catalog(target)
        catalog.refresh(mapOf(1u to (1u..180u).toList()))
        val visited = mutableListOf<UInt>()
        val reads = mutableSetOf<UInt>()
        catalog.visit({ handle ->
            assertTrue(reads.add(handle))
            val date = when {
                handle < 50u -> "20261221"
                handle <= 149u -> "20261222"
                else -> "20261223"
            }
            CameraObject(handle, 1u, 0, 120, "N.jpg", date + "T123000", ObjectKind.JPEG)
        }) { visited.add(it.handle) }
        assertEquals((149u downTo 50u).toList(), visited)
        assertTrue(catalog.items.isEmpty())
        assertEquals(0, catalog.scanned)
    }
}
