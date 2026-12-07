package com.globalfoods.project

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.globalfoods.project.sharedlogic.network.orders.OrderEvent
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import com.globalfoods.project.sharedlogic.network.orders.chronological
import com.globalfoods.project.sharedlogic.network.orders.eventChange
import com.globalfoods.project.sharedlogic.network.orders.originLabel
import com.globalfoods.project.sharedlogic.network.orders.profileLabel

/** Fecha y hora del evento en la hora del teléfono, por ejemplo "06 dic 2026, 01:43 p.m.". */
internal expect fun formatEventDateTime(iso: String): String

/**
 * Historial del pedido (CU-12, RF-HIS-01): cada evento con su acción, el estado resultante, quién lo hizo
 * (usuario, perfil y origen), el cambio y la observación o motivo, en orden cronológico. Igual que la web.
 */
@Composable
internal fun OrderHistorySection(events: List<OrderEvent>, loading: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.History, contentDescription = null, tint = Navy, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Historial del pedido", color = Navy, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            val ordered = chronological(events)
            when {
                ordered.isEmpty() && loading -> Text("Cargando historial…", color = Gray, fontSize = 13.sp)
                ordered.isEmpty() -> Text("Este pedido todavía no tiene eventos registrados.", color = Gray, fontSize = 13.sp)
                else -> ordered.forEachIndexed { index, event ->
                    HistoryEntry(event, isLast = index == ordered.lastIndex)
                }
            }
        }
    }
}

@Composable
private fun HistoryEntry(event: OrderEvent, isLast: Boolean) {
    val status = event.resultingStatus?.let(OrderStatus::fromCode)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // Punto y línea de la línea de tiempo.
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(16.dp).fillMaxHeight()) {
            Spacer(Modifier.height(5.dp))
            Box(Modifier.size(10.dp).background(Navy, CircleShape))
            if (!isLast) Box(Modifier.width(2.dp).weight(1f).background(Color(0xFFE2E8F0)))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(bottom = if (isLast) 0.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(event.action.ifBlank { "Evento" }, color = Navy, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                status?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        it.label.uppercase(),
                        color = it.color,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(it.color.copy(alpha = .12f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(formatEventDateTime(event.dateTime), color = Gray, fontSize = 12.sp)
            val who = listOfNotNull(
                event.userName.takeIf { it.isNotBlank() }?.let { name ->
                    profileLabel(event.profile).takeIf { it.isNotBlank() }?.let { "$name ($it)" } ?: name
                },
                originLabel(event.origin).takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (who.isNotBlank()) Text(who, color = Gray, fontSize = 12.sp)
            eventChange(event)?.let { Text(it, color = Navy, fontSize = 13.sp) }
            event.reason?.takeIf { it.isNotBlank() }?.let {
                Text(
                    "Observación / motivo: $it",
                    color = Navy,
                    fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().background(Background, RoundedCornerShape(8.dp)).padding(10.dp)
                )
            }
        }
    }
}
