package com.example.voicetomidi.project

/** Repère du projet entendu au départ d'une prise, indépendant des délais de démarrage du micro. */
data class BackingTake(val projectId: Long, val bpm: Int, val positionMs: Long, val nanoTime: Long) {
    /** Position de l'échantillon audio zéro dans le projet ; la position micro peut être négative avant son démarrage. */
    fun offsetMs(microphonePositionAtAnchor: Long?): Long = positionMs - (microphonePositionAtAnchor ?: 0L)
}
