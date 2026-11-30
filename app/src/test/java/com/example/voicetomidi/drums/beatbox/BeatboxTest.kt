package com.example.voicetomidi.drums.beatbox

import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.midi.MidiFileWriter
import java.io.ByteArrayInputStream
import javax.sound.midi.MidiSystem
import javax.sound.midi.ShortMessage
import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class BeatboxTest {
    private fun sound(kind: DrumInstrument, gain: Double = 1.0): ShortArray {
        val frequency = when (kind) { DrumInstrument.KICK -> 120; DrumInstrument.SNARE -> 1100;
            DrumInstrument.CLOSED_HAT -> 5200; DrumInstrument.OPEN_HAT -> 7500; DrumInstrument.CRASH -> 2500 }
        val duration = when (kind) { DrumInstrument.KICK -> 0.13; DrumInstrument.SNARE -> 0.16;
            DrumInstrument.CLOSED_HAT -> 0.065; DrumInstrument.OPEN_HAT -> 0.32; DrumInstrument.CRASH -> 0.48 }
        return ShortArray((duration * 44100).toInt()) { i ->
            val t = i / 44100.0
            (sin(2 * PI * frequency * t) * exp(-t * 8 / duration) * 22000 * gain).toInt().toShort()
        }
    }
    private fun sequence(sounds: List<ShortArray>): ShortArray {
        val gap = ShortArray(11025)
        return sounds.fold(gap) { result, sound -> result + sound + gap }
    }

    @Test fun `les attaques gardent leurs dates et le silence ne devient pas une percussion`() {
        val analyzer = BeatboxAnalyzer()
        assertTrue(analyzer.segments(ShortArray(44100)).isEmpty())
        val hum = ShortArray(44100) { (sin(2 * PI * 100 * it / 44100) * 400).toInt().toShort() }
        assertTrue(analyzer.segments(hum).isEmpty())
        val input = sequence(List(3) { sound(DrumInstrument.KICK) })
        val segments = analyzer.segments(input)
        assertEquals(3, segments.size)
        assertEquals(250.0, segments.first().startSample * 1000.0 / 44100, 25.0)
        assertTrue(segments.all { it.features.size == BeatboxFeatures.SIZE && it.features.all(Double::isFinite) })
    }

    @Test fun `un profil appris distingue les quatre classes et produit exactement les notes MIDI demandees`() {
        val analyzer = BeatboxAnalyzer()
        val training = BeatboxClassifier.detectableInstruments.flatMap { kind ->
            analyzer.segments(sequence(List(3) { sound(kind) })).map { BeatboxExample(kind, it.features) }
        }
        val classifier = BeatboxClassifier(training, emptyList())
        val detections = analyzer.analyze(sequence(BeatboxClassifier.detectableInstruments.map { sound(it, 0.65) }), classifier)
        assertEquals(BeatboxClassifier.detectableInstruments, detections.map { it.instrument })
        assertEquals(listOf("C1", "D1", "F#1", "A#1"), detections.map { it.instrument.midiName })
        val notes = detections.mapIndexed { index, event -> com.example.voicetomidi.drums.DrumHit(index.toLong(), event.instrument, event.startMs).note() }
        val track = MidiSystem.getSequence(ByteArrayInputStream(MidiFileWriter().writeDrums(notes))).tracks.single()
        val messages = (0 until track.size()).mapNotNull { track.get(it).message as? ShortMessage }.filter { it.command == ShortMessage.NOTE_ON }
        assertEquals(listOf(36, 38, 42, 46), messages.map { it.data1 })
        assertTrue(messages.all { it.channel == 9 })
    }

    @Test fun `le profil survit a la sauvegarde sans fichier audio personnel`() {
        val feature = BeatboxFeatures().extract(sound(DrumInstrument.SNARE))
        val examples = listOf(BeatboxExample(DrumInstrument.SNARE, feature))
        val restored = BeatboxProfile.decode(BeatboxProfile.encode(examples)).single()
        assertEquals(DrumInstrument.SNARE, restored.instrument)
        assertArrayEquals(feature, restored.features, 1e-10)
    }

    @Test fun `les changements de gain ne changent pas le timbre extrait`() {
        val dsp = BeatboxFeatures()
        val first = dsp.extract(sound(DrumInstrument.KICK))
        val quiet = dsp.extract(sound(DrumInstrument.KICK, 0.4))
        val difference = sqrt((0 until 26).sumOf { (first[it] - quiet[it]).pow(2) })
        val norm = sqrt((0 until 26).sumOf { first[it].pow(2) })
        // Le PCM 16 bits ajoute du bruit de quantification quand on diminue le gain.
        assertTrue(difference / norm < 0.08)
    }

    @Test fun `le modele generique embarque contient de vraies voix pour les quatre classes annotees`() {
        val defaults = BeatboxClassifier.defaultExamples
        assertTrue(defaults.size >= 500)
        assertEquals(setOf(DrumInstrument.KICK, DrumInstrument.SNARE, DrumInstrument.CLOSED_HAT, DrumInstrument.OPEN_HAT), defaults.map { it.instrument }.toSet())
        assertTrue(defaults.all { it.features.size == BeatboxFeatures.SIZE && it.features.all(Double::isFinite) })
    }
    private fun example(kind: DrumInstrument, value: Double) = BeatboxExample(kind, DoubleArray(BeatboxFeatures.SIZE) { value })

    @Test fun `un apprentissage partiel remplace les voix generiques de chaque classe deja apprise`() {
        val personal = List(10) { example(DrumInstrument.KICK, 4.0) } + List(10) { example(DrumInstrument.SNARE, 6.0) }
        val unrelatedVoices = List(1000) { example(DrumInstrument.SNARE, 4.0) } + listOf(example(DrumInstrument.KICK, 0.0))
        val classified = BeatboxClassifier(personal, unrelatedVoices).classify(personal.first().features)
        assertEquals(DrumInstrument.KICK, classified.instrument)
        assertTrue(classified.confidence > 0.65)
    }

    @Test fun `des sons appris identiques ne sont pas declares certains et leur conflit est signale`() {
        val personal = List(10) { example(DrumInstrument.SNARE, 1.0) } + List(10) { example(DrumInstrument.OPEN_HAT, 1.0) }
        val classifier = BeatboxClassifier(personal, emptyList())
        assertTrue(classifier.classify(personal.first().features).confidence < 0.65)
        assertTrue(classifier.confusingPairs.any { setOf(it.first, it.second) == setOf(DrumInstrument.SNARE, DrumInstrument.OPEN_HAT) })
    }

    @Test fun `un son eloigne du profil vocal reste a verifier malgre un voisin gagnant`() {
        val personal = DrumInstrument.entries.flatMap { kind -> List(10) { example(kind, kind.ordinal * 2.0) } }
        val classifier = BeatboxClassifier(personal, emptyList())
        assertTrue(classifier.classify(DoubleArray(BeatboxFeatures.SIZE) { 100.0 }).confidence < 0.65)
        assertTrue(classifier.confusingPairs.isEmpty())
    }

    @Test fun `le modele generique compare son concurrent meme hors des cinq voisins gagnants`() {
        val defaults = List(20) { example(DrumInstrument.SNARE, 1.0) } + listOf(example(DrumInstrument.CLOSED_HAT, 1.001))
        val prediction = BeatboxClassifier(defaults = defaults).classify(DoubleArray(BeatboxFeatures.SIZE) { 1.0001 })
        assertEquals(DrumInstrument.SNARE, prediction.instrument)
        assertTrue(prediction.confidence < 0.65)
    }

    @Test fun `la crash est exclue meme avec un ancien profil ou sans aucun modele`() {
        val crash = example(DrumInstrument.CRASH, 1.0)
        val snare = example(DrumInstrument.SNARE, 1.02)
        val oldProfile = List(10) { crash } + List(10) { snare }
        assertEquals(DrumInstrument.SNARE, BeatboxClassifier(oldProfile, emptyList()).classify(crash.features).instrument)
        assertEquals(DrumInstrument.SNARE, BeatboxClassifier(defaults = listOf(crash, snare)).classify(crash.features).instrument)
        assertTrue(BeatboxClassifier(oldProfile, emptyList()).confusingPairs.isEmpty())
        // Cet ensemble déclenchait l'ancienne heuristique de crash longue et large bande.
        val broadSound = DoubleArray(BeatboxFeatures.SIZE).apply {
            this[26] = ln(1 + 500.0 / 50) / 4; this[29] = 0.2; this[30] = 0.3
        }
        assertEquals(DrumInstrument.SNARE, BeatboxClassifier(defaults = emptyList()).classify(broadSound).instrument)
        assertFalse(DrumInstrument.CRASH in BeatboxClassifier.detectableInstruments)
    }

    /** Une attaque suivie d'un souffle irrégulier : les remontées de la queue ne sont pas des coups. */
    private fun noisySnare(): ShortArray {
        val random = Random(42)
        return ShortArray(12000) { i ->
            val t = i / 44100.0
            val burst = exp(-t * 45) * 0.8
            val tail = if (t in 0.025..0.24) 0.20 * exp(-t * 5) *
                (0.6 + 0.4 * sin(2 * PI * 15 * t)) else 0.0
            ((random.nextDouble() * 2 - 1) * (burst + tail) * 24000).toInt().toShort()
        }
    }

    @Test fun `une snare avec un souffle irregulier ne devient pas plusieurs frappes`() {
        val analyzer = BeatboxAnalyzer()
        assertEquals(1, analyzer.segments(sequence(listOf(noisySnare()))).size)
        val phrase = sequence(List(5) { noisySnare() })
        assertEquals(5, analyzer.segments(phrase).size)
    }

    @Test fun `deux hi hats rapproches restent distincts`() {
        val first = sound(DrumInstrument.CLOSED_HAT)
        val second = sound(DrumInstrument.CLOSED_HAT, 0.8)
        val offset = (0.100 * 44100).toInt()
        val pair = ShortArray(offset + second.size)
        first.copyInto(pair)
        second.copyInto(pair, offset)
        val hits = BeatboxAnalyzer().segments(ShortArray(11025) + pair + ShortArray(11025))
        assertEquals(2, hits.size)
        assertEquals(100.0, (hits[1].startSample - hits[0].startSample) * 1000.0 / 44100, 20.0)
    }

    @Test fun `deux snares a cent millisecondes ne sont pas fusionnees`() {
        val first = noisySnare().copyOf((0.080 * 44100).toInt())
        val second = noisySnare()
        val offset = (0.100 * 44100).toInt()
        val pair = ShortArray(offset + second.size)
        first.copyInto(pair); second.copyInto(pair, offset)
        val events = BeatboxAnalyzer().segments(ShortArray(11025) + pair + ShortArray(11025))
        assertEquals(2, events.size)
        assertEquals(100.0, (events[1].startSample - events[0].startSample) * 1000.0 / 44100, 20.0)
    }

    @Test fun `le mode guide accepte un timbre proche pour la percussion choisie mais refuse un son hors famille`() {
        val learned = BeatboxClassifier.detectableInstruments.flatMap { kind ->
            List(10) { example(kind, kind.ordinal * 2.0) }
        }
        val classifier = BeatboxClassifier(learned, emptyList())
        val input = example(DrumInstrument.KICK, 0.2).features
        assertEquals(DrumInstrument.KICK, classifier.classify(input).instrument)
        assertEquals(DrumInstrument.SNARE, classifier.classifyForInstrument(input, DrumInstrument.SNARE)!!.instrument)
        assertNull(classifier.classifyForInstrument(DoubleArray(BeatboxFeatures.SIZE) { 100.0 }, DrumInstrument.SNARE))
        assertTrue(BeatboxAnalyzer().analyze(ShortArray(44100), classifier, DrumInstrument.SNARE).isEmpty())
    }

    @Test fun `le seuil du micro ignore les frappes faibles et garde les frappes proches fortes`() {
        val quiet = sound(DrumInstrument.SNARE, 0.025)
        val loud = sound(DrumInstrument.SNARE, 0.8)
        val microphone = BeatboxAnalyzer(minimumRms = BeatboxAnalyzer.CLOSE_MIC_RMS)
        // Le même son faible reste importable, mais ne déclenche pas le micro.
        assertEquals(1, BeatboxAnalyzer().segments(sequence(listOf(quiet))).size)
        assertTrue(microphone.segments(sequence(listOf(quiet))).isEmpty())
        val mixed = sequence(listOf(quiet, loud, quiet))
        val detected = microphone.segments(mixed)
        assertEquals(1, detected.size)
        assertTrue(detected.single().peakRms >= BeatboxAnalyzer.CLOSE_MIC_RMS * 1.25)
    }

    @Test fun `le seuil du micro ne coupe pas la queue de la snare et ne cree pas de doublon`() {
        val pcm = sequence(listOf(noisySnare()))
        val microphone = BeatboxAnalyzer(minimumRms = BeatboxAnalyzer.CLOSE_MIC_RMS).segments(pcm).single()
        val imported = BeatboxAnalyzer().segments(pcm).single()
        assertEquals(imported.endSample, microphone.endSample)
    }

    @Test fun `une frappe faible de micro ecouteurs passe avec le nouveau seuil`() {
        val input = sequence(listOf(sound(DrumInstrument.SNARE, 0.04)))
        assertTrue(BeatboxAnalyzer(minimumRms = 0.03).segments(input).isEmpty())
        assertEquals(1, BeatboxAnalyzer(minimumRms = BeatboxAnalyzer.CLOSE_MIC_RMS).segments(input).size)
    }

}
