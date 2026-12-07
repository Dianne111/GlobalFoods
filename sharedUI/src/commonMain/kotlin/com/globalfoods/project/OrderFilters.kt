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

/** Periodo del filtro de Mis pedidos (CU-23 A2): opciones rápidas o un rango personalizado. */
internal enum class OrderPeriod(val label: String) {
    All("Todo"),
    Last7Days("Últimos 7 días"),
    ThisMonth("Este mes"),
    LastMonth("Mes pasado"),
    Custom("Personalizado")
}

private fun daysFromCivilDate(date: Int): Long {
    var y = date / 10000
    val m = date / 100 % 100
    val d = date % 100
    y -= if (m <= 2) 1 else 0
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097L + doe - 719468
}

private fun civilDateFromDays(days: Long): Int {
    val z = days + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = mp + (if (mp < 10) 3 else -9)
    val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
    return (y * 10000 + m * 100 + d).toInt()
}

/** Rango aaaammdd (inicio, fin) de un periodo rápido respecto a [today]; null en Todo y Personalizado. */
internal fun periodRange(period: OrderPeriod, today: Int): Pair<Int, Int>? = when (period) {
    OrderPeriod.All, OrderPeriod.Custom -> null
    OrderPeriod.Last7Days -> civilDateFromDays(daysFromCivilDate(today) - 6) to today
    OrderPeriod.ThisMonth -> (today / 100 * 100 + 1) to (today / 100 * 100 + 31)
    OrderPeriod.LastMonth -> {
        val year = today / 10000
        val month = today / 100 % 100
        val (y, m) = if (month == 1) (year - 1) to 12 else year to (month - 1)
        (y * 10000 + m * 100 + 1) to (y * 10000 + m * 100 + 31)
    }
}

/** Pedidos registrados dentro de [range] (incluido); sin rango, todos. */
internal fun ordersInRange(orders: List<Order>, range: Pair<Int, Int>?): List<Order> =
    if (range == null) orders else orders.filter { (it.response?.date ?: 0) in range.first..range.second }

/** Chips de estado dentro de "Activos" (CU-23 A2): Todos o uno de los estados en proceso. */
internal val activeStatuses = listOf(OrderStatus.Pending, OrderStatus.Supplied, OrderStatus.InDelivery)
