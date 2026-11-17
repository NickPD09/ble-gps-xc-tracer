package at.htlybbs.blegps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import at.htlybbs.blegps.airspace.AirspaceAlert
import at.htlybbs.blegps.airspace.AirspaceCategory
import at.htlybbs.blegps.airspace.AlertLevel
import at.htlybbs.blegps.navigation.Instructions

private val InsideRed = Color(0xFFC62828)
private val NearOrange = Color(0xFFEF6C00)
private val InfoGreen = Color(0xFF2E7D32)

fun alertTitle(a: AirspaceAlert): String = when (a.level) {
    AlertLevel.INSIDE -> "IM LUFTRAUM: ${a.airspace.name}"
    AlertLevel.NEAR -> "Luftraum in ${Instructions.distance(a.distanceM)}: ${a.airspace.name}"
}

fun alertDetail(a: AirspaceAlert): String = buildString {
    append(a.airspace.category.label)
    append(" · ")
    append(a.airspace.limitsText)
    if (!a.altitudeKnown) append(" · gilt unabhängig von der Höhe")
}

/**
 * Unübersehbare Luftraumwarnung: rot im Luftraum, orange in der Nähe, grün nur Hinweis (Schutzgebiet).
 * [compact] für die Leiste über den anderen Bereichen.
 */
@Composable
fun AirspaceBanner(alerts: List<AirspaceAlert>, compact: Boolean = false, modifier: Modifier = Modifier) {
    val top = alerts.firstOrNull() ?: return
    val color = when {
        top.airspace.category == AirspaceCategory.PROTECTED && !top.airspace.category.alarm -> InfoGreen
        top.level == AlertLevel.INSIDE -> InsideRed
        else -> NearOrange
    }
    Surface(
        modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive },
        shape = if (compact) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp),
        color = color,
        contentColor = Color.White,
        shadowElevation = if (compact) 0.dp else 8.dp,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(if (compact) 28.dp else 40.dp).background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(if (compact) 18.dp else 26.dp))
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    alertTitle(top),
                    style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                )
                if (!compact) Text(alertDetail(top), style = MaterialTheme.typography.bodySmall)
                if (alerts.size > 1) {
                    Text(
                        "+ ${alerts.size - 1} weitere: " + alerts.drop(1).take(3).joinToString { it.airspace.name },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
