package com.example.einkreader

import com.example.kokorobench.FakeKokoroEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KokoroVoiceTest {

    @Test
    fun catalogMatchesOfficial103Speakers() {
        val voices = KokoroVoiceCatalog.voices
        assertEquals(103, voices.size)
        assertEquals((0..102).toList(), voices.map { it.sid }.sorted())
        assertEquals(103, voices.map { it.voiceName }.toSet().size)
        assertTrue(voices.all { it.voiceName.startsWith(KokoroVoiceCatalog.PREFIX) })

        assertEquals("af_maple", KokoroVoiceCatalog.bySid(0)?.id)
        assertEquals("af_sol", KokoroVoiceCatalog.bySid(1)?.id)
        assertEquals("bf_vale", KokoroVoiceCatalog.bySid(2)?.id)
        assertEquals("zf_001", KokoroVoiceCatalog.bySid(3)?.id)
        assertEquals("zm_009", KokoroVoiceCatalog.bySid(58)?.id)
        assertEquals("zm_100", KokoroVoiceCatalog.bySid(102)?.id)
    }

    @Test
    fun narratorAndDialogueDefaultsAreDistinctChineseVoices() {
        val narrator = KokoroVoiceCatalog.bySid(KokoroVoiceCatalog.DEFAULT_NARRATOR_SID)
        val dialogue = KokoroVoiceCatalog.bySid(KokoroVoiceCatalog.DEFAULT_DIALOGUE_SID)
        assertNotNull(narrator)
        assertNotNull(dialogue)
        assertEquals("zf_001", narrator!!.id)
        assertEquals("zm_009", dialogue!!.id)
        assertEquals(Gender.FEMALE, narrator.gender)
        assertEquals(Gender.MALE, dialogue.gender)
    }

    @Test
    fun pickerOrderPlacesChineseBeforeEnglishAndLabelsAreReadable() {
        val picker = KokoroVoiceCatalog.pickerOrder
        assertEquals(103, picker.size)
        assertEquals("zf_001", picker.first().id)
        assertEquals("bf_vale", picker.last().id)
        assertTrue(KokoroVoiceCatalog.displayLabel("kokoro:zf_001")!!.contains("zf_001"))
    }

    @Test
    fun readerRulesAllowManualKokoroVoicesAndDoNotRouteThemToEdge() {
        val v = CharacterVoice(
            name = "郭靖",
            gender = Gender.MALE,
            age = Age.YOUNG,
            voiceName = "kokoro:zm_009",
            locked = true,
        )
        assertFalse(ReaderRules.isReservedNarratorVoice("kokoro:zf_001"))
        assertFalse(ReaderRules.isReservedNarratorVoice("kokoro:zm_009"))
        assertEquals("kokoro:zm_009", ReaderRules.sanitizeCharacterVoice(v).voiceName)
        assertFalse(ReaderRules.previewUsesEdge(v.voiceName, assignedEngine = "Edge", edgeVoiceNames = EdgeTtsClient.voices))
    }

    @Test
    fun fakeEngineExplicitlyMarksItselfFake() {
        val fake = FakeKokoroEngine()
        assertTrue(fake.isFake)
        assertEquals(24_000, fake.sampleRate)
    }
}
