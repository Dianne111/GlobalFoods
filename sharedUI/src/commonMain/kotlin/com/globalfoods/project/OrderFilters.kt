package com.globalfoods.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus

/** CU-14 A2/A3 y CU-23 A2: texto exacto cuando la fecha inicial es posterior a la final. */
internal const val DATE_RANGE_MESSAGE = "La fecha inicial debe ser anterior a la fecha final."

/** "dd/mm/aaaa" (lo que regresa el selector de fecha) → aaaammdd, como guarda la API la Fecha. */
internal fun dateTextToInt(text: String?): Int? {
    val parts = text?.split("/")?.takeIf { it.size == 3 } ?: return null
    val (day, month, year) = parts.map { it.toIntOrNull() ?: return null }
    return year * 10000 + month * 100 + day
}

/** Error del rango de fechas, o null si está bien o falta alguna de las dos. */
internal fun dateRangeError(from: String?, to: String?): String? {
    val start = dateTextToInt(from) ?: return null
    val end = dateTextToInt(to) ?: return null
    return DATE_RANGE_MESSAGE.takeIf { start > end }
}

/**
 * Filtra por estado (null = todos) y por fecha de registro entre [from] y [to], incluidas
 * (cualquiera puede faltar). Con un rango inválido no se filtra: la pantalla bloquea y avisa.
 */
internal fun filterOrders(orders: List<Order>, status: OrderStatus?, from: String?, to: String?): List<Order> {
    val start = dateTextToInt(from)
    val end = dateTextToInt(to)
    val validRange = start == null || end == null || start <= end
    return orders.filter { order ->
        val response = order.response
        val date = response?.date ?: 0
        (status == null || response?.status == status.code) &&
            (!validRange || ((start == null || date >= start) && (end == null || date <= end)))
    }
}

/** Botones "Desde" y "Hasta" con su selector de fecha, el error de rango y "Quitar fechas". */
@Composable
internal fun DateRangeFilter(
    from: String?,
    to: String?,
    onFromChange: (String?) -> Unit,
    onToChange: (String?) -> Unit
) {
    var picking by remember { mutableStateOf<String?>(null) }
    val error = dateRangeError(from, to)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { picking = "from" }, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                Text("Desde: ${from ?: "—"}", color = Navy, fontSize = 13.sp)
            }
            OutlinedButton(onClick = { picking = "to" }, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                Text("Hasta: ${to ?: "—"}", color = Navy, fontSize = 13.sp)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        if (from != null || to != null) {
            TextButton(onClick = { onFromChange(null); onToChange(null) }) { Text("Quitar fechas", fontSize = 13.sp) }
        }
    }
    picking?.let { which ->
        DateSelectionDialog(
            initialValue = (if (which == "from") from else to).orEmpty(),
            allowPastDates = true,
            headline = if (which == "from") "Fecha inicial" else "Fecha final",
            onDismissRequest = { picking = null },
            onConfirm = { value ->
                if (which == "from") onFromChange(value) else onToChange(value)
                picking = null
            }
        )
    }
}

/** Selector de estado del pedido (CU-23 A2): "Todos" o uno de los cinco estados. */
@Composable
internal fun StatusFilter(selected: OrderStatus?, onSelected: (OrderStatus?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Text("Estado: ${selected?.label ?: "Todos"}", color = Navy, fontSize = 13.sp)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Todos") }, onClick = { onSelected(null); expanded = false })
            OrderStatus.entries.forEach { status ->
                DropdownMenuItem(text = { Text(status.label) }, onClick = { onSelected(status); expanded = false })
            }
        }
    }
}
