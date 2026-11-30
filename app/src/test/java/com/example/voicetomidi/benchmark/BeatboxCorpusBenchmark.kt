package com.example.voicetomidi.benchmark

import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.DrumSampleBank
import com.example.voicetomidi.drums.beatbox.*
import java.io.File
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.abs

/** Mesure indépendante des samples instrumentaux de l'app : AVP personnel, locuteurs TEST jamais dans le modèle. */
class BeatboxCorpusBenchmark {
    private data class Reference(val time: Long, val instrument: DrumInstrument)
    private data class Recording(val participant: Int, val references: List<Reference>, val segments: List<BeatboxSegment>)

    @Test fun construitEtMesureLeModele() {
        val path = System.getenv("BEATBOX_CORPUS")
        assumeTrue("Corpus AVP optionnel non fourni", !path.isNullOrEmpty())
        val corpus = File(path!!)
        val analyzer = BeatboxAnalyzer()
        val labels = mapOf("kd" to DrumInstrument.KICK, "sd" to DrumInstrument.SNARE,
            "hhc" to DrumInstrument.CLOSED_HAT, "hho" to DrumInstrument.OPEN_HAT)
        val recordings = corpus.walkTopDown().filter { it.extension == "wav" && !it.name.contains("Improvisation") }.sortedBy { it.path }.map { wav ->
            val participant = requireNotNull(wav.parentFile).name.substringAfter("Participant_").toInt()
            val references = File(wav.path.removeSuffix(".wav") + ".csv").readLines().filter { it.isNotBlank() }.map { line ->
                val columns = line.split(','); Reference((columns[0].toDouble() * 1000).toLong(), labels.getValue(columns[1]))
            }
            val samples = DrumSampleBank.decode(wav.readBytes())
            Recording(participant, references, analyzer.segments(samples))
        }.toList()
        System.getenv("BEATBOX_FEATURES_OUTPUT")?.let { path ->
            File(path).writeText(buildString {
                recordings.forEach { recording -> recording.references.forEach { reference ->
                    recording.segments.minByOrNull { abs(it.startSample * 1000L / 44100 - reference.time) }
                        ?.takeIf { abs(it.startSample * 1000L / 44100 - reference.time) <= 50 }
                        ?.let { segment -> appendLine("${recording.participant},${reference.instrument.name}," +
                            segment.features.joinToString(",") { String.format(Locale.ROOT, "%.9f", it) }) }
                } }
            })
        }
        val train = recordings.filter { it.participant % 4 != 0 }
        val test = recordings.filter { it.participant % 4 == 0 }
        val examples = train.flatMap { recording ->
            recording.references.mapNotNull { reference -> recording.segments.minByOrNull { abs(it.startSample * 1000L / 44100 - reference.time) }
                ?.takeIf { abs(it.startSample * 1000L / 44100 - reference.time) <= 50 }
                ?.let { BeatboxExample(reference.instrument, it.features) } }.take(12)
        }
        check(examples.map { it.instrument }.toSet().size == 4) { "Corpus incomplet" }
        val model = BeatboxClassifier(defaults = examples)
        val output = System.getenv("BEATBOX_MODEL_OUTPUT")
        if (!output.isNullOrEmpty()) File(output).apply { parentFile?.mkdirs() }.writeText(buildString {
            appendLine("# AVP-LVT / AVP Personal; Delgado Luezas; CC BY 4.0; https://doi.org/10.5281/zenodo.5578744")
            appendLine("# TEST exclus : participants dont id % 4 == 0 ; pas de crash vocale dans ce corpus")
            examples.forEach { example -> appendLine(example.instrument.name + "," + example.features.joinToString(",") { String.format(Locale.ROOT, "%.7f", it) }) }
        })
        val confusion = mutableMapOf<String, Int>()
        var references = 0; var detected = 0; var matched = 0; var correct = 0
        test.forEach { recording ->
            references += recording.references.size; detected += recording.segments.size
            val used = mutableSetOf<Int>()
            recording.segments.forEach { segment ->
                val time = segment.startSample * 1000L / 44100
                val refIndex = recording.references.indices.filter { it !in used }.minByOrNull { abs(recording.references[it].time - time) }
                if (refIndex != null && abs(recording.references[refIndex].time - time) <= 50) {
                    used += refIndex; matched++
                    val expected = recording.references[refIndex].instrument
                    val predicted = model.classify(segment.features).instrument
                    if (expected == predicted) correct++
                    val key = "$expected -> $predicted"; confusion[key] = (confusion[key] ?: 0) + 1
                }
            }
        }
        var personalCorrect = 0; var personalTotal = 0
        var oldCorrect = 0; var tenCorrect = 0; var tenOldCorrect = 0; var tenTotal = 0
        var confident = 0; var confidentCorrect = 0
        test.groupBy { it.participant }.forEach { (_, files) ->
            val paired = files.flatMap { recording -> recording.references.mapNotNull { reference ->
                recording.segments.minByOrNull { abs(it.startSample * 1000L / 44100 - reference.time) }
                    ?.takeIf { abs(it.startSample * 1000L / 44100 - reference.time) <= 50 }
                    ?.let { BeatboxExample(reference.instrument, it.features) }
            } }.groupBy { it.instrument }
            val calibration = paired.values.flatMap { it.take(3) }
            val remaining = paired.values.flatMap { it.drop(3) }
            val personalized = BeatboxClassifier(calibration, emptyList())
            val previous = LegacyBeatboxClassifier(calibration, emptyList())
            val tenCalibration = paired.values.flatMap { it.take(10) }
            val tenModel = BeatboxClassifier(tenCalibration, emptyList())
            val tenOld = LegacyBeatboxClassifier(tenCalibration, emptyList())
            paired.values.flatMap { it.drop(10) }.forEach { example ->
                tenTotal++
                val prediction = tenModel.classify(example.features)
                if (prediction.instrument == example.instrument) tenCorrect++
                if (tenOld.classify(example.features).instrument == example.instrument) tenOldCorrect++
                if (prediction.confidence >= 0.65) {
                    confident++
                    if (prediction.instrument == example.instrument) confidentCorrect++
                }
            }
            remaining.forEach { example ->
                personalTotal++
                if (previous.classify(example.features).instrument == example.instrument) oldCorrect++
                if (personalized.classify(example.features).instrument == example.instrument) personalCorrect++
            }
        }
        val report = buildString {
            appendLine("AVP personnel ; ${train.map { it.participant }.toSet().size} locuteurs TRAIN / ${test.map { it.participant }.toSet().size} TEST")
            appendLine("Exemples dans le modèle : ${examples.size}")
            appendLine("Références TEST : $references ; détections : $detected ; attaques appariées à 50 ms : $matched")
            appendLine("F1 attaques : ${2.0 * matched / (references + detected)}")
            appendLine("Exactitude de classe sur attaques appariées : ${correct.toDouble() / matched}")
            appendLine("F1 classe + attaque : ${2.0 * correct / (references + detected)}")
            appendLine("Après 3 exemples personnels par classe (4 classes, attaques appariées restantes) : $personalCorrect / $personalTotal = ${personalCorrect.toDouble() / personalTotal}")
            appendLine("Ancien classement / 3 exemples : $oldCorrect / $personalTotal = ${oldCorrect.toDouble() / personalTotal}")
            appendLine("Après 10 exemples personnels : $tenCorrect / $tenTotal = ${tenCorrect.toDouble() / tenTotal}")
            appendLine("Ancien classement / 10 exemples : $tenOldCorrect / $tenTotal = ${tenOldCorrect.toDouble() / tenTotal}")
            appendLine("Parmi les propositions non signalées à vérifier : $confidentCorrect / $confident ; couverture $confident / $tenTotal")
            appendLine("Cette calibration utilise le début des mêmes fichiers de répétitions ; ce n'est pas une mesure sur une autre séance.")
            appendLine("Aucune mesure de crash : absente du corpus. Voix de l'utilisateur non mesurée.")
            confusion.toSortedMap().forEach { (key, count) -> appendLine("$key : $count") }
        }
        println(report)
        System.getenv("BEATBOX_REPORT")?.let { File(it).writeText(report) }
    }
}
