package com.robcloud.bloodpressure.ui.notes

import com.robcloud.bloodpressure.data.DEFAULT_NOTE_TIME
import com.robcloud.bloodpressure.data.Note
import com.robcloud.bloodpressure.data.NoteType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class EditNoteTest {
    private val day = LocalDate.of(2026, 1, 10)
    private val eight = LocalTime.of(8, 0)
    private val now = Instant.parse("2026-01-10T09:00:00Z")

    private fun note(type: NoteType, time: LocalTime, details: String = "") =
        Note(date = day, noteType = type, details = details, time = time)

    @Test
    fun `a dose turned into another type loses its time`() {
        val edited = note(NoteType.MEDICATION_TAKEN, eight).edited(day, NoteType.OTHER, " headache ", eight)
        assertEquals(DEFAULT_NOTE_TIME, edited.time)
        assertEquals("headache", edited.details)
    }

    @Test
    fun `a dose keeps the picked time, and any other note the time it had`() {
        assertEquals(eight, note(NoteType.OTHER, DEFAULT_NOTE_TIME).edited(day, NoteType.MEDICATION_TAKEN, "", eight).time)
        assertEquals(eight, note(NoteType.OTHER, eight).edited(day, NoteType.OTHER, "x", LocalTime.NOON).time)
    }

    @Test
    fun `a dose can't be in the future`() {
        assertNotNull(validateNote(note(NoteType.MEDICATION_TAKEN, LocalTime.of(20, 0)), ZoneOffset.UTC, now))
        assertNull(validateNote(note(NoteType.MEDICATION_TAKEN, eight), ZoneOffset.UTC, now))
    }

    @Test
    fun `other notes need details`() {
        assertNotNull(validateNote(note(NoteType.OTHER, DEFAULT_NOTE_TIME), ZoneOffset.UTC, now))
        assertNull(validateNote(note(NoteType.OTHER, DEFAULT_NOTE_TIME, "x"), ZoneOffset.UTC, now))
    }
}
