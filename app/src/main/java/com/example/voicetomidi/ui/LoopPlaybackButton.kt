package com.example.voicetomidi.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** Même commande et état sélectionné pour les prises et le projet complet. */
@Composable
fun LoopPlaybackButton(selected: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier,
                       enabled: Boolean = true) {
    val accent = MaterialTheme.colorScheme.primary
    FilterChip(
        selected = selected,
        onClick = onToggle,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            stateDescription = if (selected) "Activée : les 4 premières mesures se répètent" else "Désactivée"
        },
        label = { Text("Boucle · 4 mesures") },
        leadingIcon = {
            Canvas(Modifier.size(20.dp)) {
                val color = if (enabled) accent else accent.copy(alpha = .35f)
                drawArc(color, 205f, 275f, false, topLeft = Offset(size.width * .15f, size.height * .15f),
                    size = androidx.compose.ui.geometry.Size(size.width * .7f, size.height * .7f), style = Stroke(1.7.dp.toPx()))
                drawPath(Path().apply {
                    moveTo(size.width * .1f, size.height * .12f)
                    lineTo(size.width * .1f, size.height * .45f)
                    lineTo(size.width * .4f, size.height * .4f)
                    close()
                }, color)
            }
        },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = .16f),
            selectedLabelColor = accent, selectedLeadingIconColor = accent)
    )
}
