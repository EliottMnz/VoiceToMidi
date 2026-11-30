package com.example.voicetomidi.benchmark

import com.example.voicetomidi.drums.DrumInstrument
import com.example.voicetomidi.drums.DrumSampleBank
import com.example.voicetomidi.drums.beatbox.*
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Diagnostic facultatif des prises d'apprentissage : n'affiche et n'exporte aucun audio personnel. */
class BeatboxPersonalRecordingBenchmark {
    @Test fun inspecteLesPrisesLocales() {
        val path = System.getenv("BEATBOX_PERSONAL_FOLDER")
        assumeTrue("Prises personnelles non fournies", !path.isNullOrBlank())
        val folder = File(path!!)
        val classifier = BeatboxClassifier(BeatboxProfile.decode(File(folder, "beatbox_profile.json").readText()))
        val analyzer = BeatboxAnalyzer()
        val report = buildString {
            BeatboxClassifier.detectableInstruments.forEach { instrument ->
                val file = File(folder, "beatbox_${instrument.name}.wav")
                if (file.exists()) {
                    val pcm = DrumSampleBank.decode(file.readBytes())
                    val events = analyzer.analyze(pcm, classifier)
                    appendLine("${instrument.name} : ${pcm.size * 1000L / 44100} ms, ${events.size} attaques, classes ${events.groupingBy { it.instrument }.eachCount()}")
                    appendLine(events.joinToString(" ; ") { "${it.startMs}:${it.instrument}:${String.format(java.util.Locale.ROOT, "%.2f", it.confidence)}" })
                }
            }
        }
        println(report)
        System.getenv("BEATBOX_PERSONAL_REPORT")?.let { File(it).writeText(report) }
    }
}
