package com.tccue.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class RulesTest {
    private val t0 = Instant.fromEpochSeconds(0)

    private fun endsAfter(tcMinute: Int?, lastCueDone: Boolean = false, task: Boolean = false): Int {
        val end = ListeningRule.endsAt(t0, tcMinute?.let { t0 + it.minutes }, lastCueDone, task)
        return (end - t0).toInt(DurationUnit.MINUTES)
    }

    @Test
    fun mithoerenEndetVonSelbst() {
        assertEquals(120, endsAfter(null), "Kein Timecode")
        assertEquals(120, endsAfter(null, lastCueDone = true), "Server steht noch auf letztem Cue")
        assertEquals(105, endsAfter(60), "Pause nach 60 min")
        assertEquals(95, endsAfter(90, lastCueDone = true), "Letzter Cue durch")
        assertEquals(135, endsAfter(90, lastCueDone = true, task = true), "Aufgabe offen")
        assertEquals(136, endsAfter(91), "Timecode springt zurück")
        assertEquals(240, endsAfter(239), "Obergrenze")
        assertEquals(240, endsAfter(300, lastCueDone = true), "Obergrenze nach 5 h Timecode")
    }

    @Test
    fun positionsPasswortGibtNurDieEigenePositionFrei() {
        val access = Access(Access.Level.POSITION, "ton")
        assertTrue(access.limit(Viewer()).blocked)
        assertTrue(access.limit(Viewer("licht", "FOH")).blocked)
        assertEquals(Viewer("ton", "FOH"), access.limit(Viewer("ton", "FOH")))
        assertEquals(Viewer("ton"), Access(Access.Level.MEISTER, "ton").limit(Viewer("licht")))
        assertEquals(Viewer("licht"), Access(Access.Level.ADMIN).limit(Viewer("licht")))
    }

    @Test
    fun filterWieInDerWebApp() {
        val radio = Viewer("ton", "Radioraum")
        assertTrue(radio.sees(null, null))
        assertTrue(radio.sees("", null))
        assertTrue(radio.sees("ton", emptyList()))
        assertTrue(radio.sees("ton", listOf("Radioraum", "FOH")))
        assertFalse(radio.sees("ton", listOf("FOH")))
        assertFalse(radio.sees("licht", null))
        assertFalse(Viewer(blocked = true).sees(null, null))
    }

    @Test
    fun aktuellerUndNaechsterCue() {
        val cues = listOf(Cue("b", "00:00:20:00"), Cue("a", "00:00:10:00"))
        fun around(tc: String) = Viewer.around(tc, cues).let { it.first?.id to it.second?.id }
        assertEquals(null to "a", around(Timecode.NONE))
        assertEquals("a" to "b", around("00:00:19:29"), "30 fps: Frame 29 ist noch nicht die nächste Sekunde")
        assertEquals("b" to null, around("00:00:20:00"))
    }

    @Test
    fun aufgabenNachUhrzeitUndCue() {
        fun list(id: String, trigger: ChecklistTrigger) = Checklist(id, id, trigger, listOf(ChecklistItem("i", "i")))
        val show = Show(
            "s", "s", cues = listOf(Cue("1", "00:00:10:00"), Cue("2", "00:00:20:00")),
            checklists = listOf(
                list("vor", ChecklistTrigger("before-first-cue")),
                list("nach", ChecklistTrigger("after-cue", cueId = "2")),
                list("zeit", ChecklistTrigger("time", time = "18:30")),
            ),
        )
        fun due(cue: Cue?, time: String) =
            ChecklistSchedule.dueIds(show, cue, Instant.parse("2026-12-25T$time:00Z"), TimeZone.UTC)
        assertEquals(setOf("vor"), due(null, "18:29"))
        assertEquals(setOf("vor", "zeit"), due(show.cues[0], "18:30"))
        assertEquals(setOf("nach"), due(show.cues[1], "09:00"))
    }

    @Test
    fun serverAdressen() {
        for (input in listOf("10.0.0.5:3000", " http://10.0.0.5:3000/ ", "ws://10.0.0.5:3000/x")) {
            assertEquals("http://10.0.0.5:3000/api", ServerAddress(input).http("/api"))
            assertEquals("ws://10.0.0.5:3000/", ServerAddress(input).webSocket)
        }
        assertFalse(ServerAddress("  ").isValid)
        assertFalse(ServerAddress("kein server").isValid)
    }

    @Test
    fun gespeicherteAnmeldungBleibtLesbar() {
        val store = MemoryStore()
        store.set(Keys.ACCESS, """{"level":"meister","gewerk":"ton"}""")
        assertEquals(Access(Access.Level.MEISTER, "ton"), Access.stored(store))
        Access.store(null, store)
        assertNull(Access.stored(store))
    }

    /** Der Server ersetzt beim Speichern alles: Haken, Gewerk und Position müssen mit. */
    @Test
    fun checklisteWirdVollstaendigGespeichert() {
        val list = Checklist(
            "l", "L", ChecklistTrigger("time", time = "18:00"),
            listOf(ChecklistItem("a", "A"), ChecklistItem("b", "B", true)), "ton", listOf("FOH"),
        )
        val text = json.encodeToString(list)
        assertEquals(list, json.decodeFromString(text))
        assertTrue("\"checked\":false" in text)
        assertFalse("null" in text)
    }

    @Test
    fun stammdatenVomServer() {
        val old = MasterData()
        assertEquals(old, old.updatedFrom("""{"gewerkPositions":{}}"""), "Älterer Server")
        assertEquals(old, old.updatedFrom("""{"gewerke":[],"listening":{"pause":0}}"""), "Unbrauchbares")
        assertEquals(old, old.updatedFrom("kein json"))

        val new = old.updatedFrom(
            """{"gewerke":[{"id":"ton","label":"Audio","glyph":"x","color":"#fff","positions":["FOH"]}],
               "listening":{"afterLastCue":60,"pause":120,"waiting":180,"maximum":240}}""",
        )
        assertEquals(listOf(Gewerk("ton", "Audio", listOf("FOH"))), new.gewerke)
        assertEquals(new, new.updatedFrom("{}"), "Gemerktes bleibt")
        MasterData.use(new)
        try {
            assertEquals("Audio · FOH", Viewer("ton", "FOH").label)
            assertEquals("Audio · Meister", Access(Access.Level.MEISTER, "ton").label)
            assertEquals(3, endsAfter(1), "Pause")
            assertEquals(2, endsAfter(1, lastCueDone = true), "Letzter Cue durch")
        } finally {
            MasterData.use(old)
        }
    }

    @Test
    fun zeitenAlsText() {
        assertEquals("5 Minuten", durationLabel(300.0))
        assertEquals("1 Minute", durationLabel(20.0))
        assertEquals("4 Stunden", durationLabel(14_400.0))
        assertEquals("90 Minuten", durationLabel(5_400.0))
    }
}
