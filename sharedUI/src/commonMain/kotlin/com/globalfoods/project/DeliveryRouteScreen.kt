package com.globalfoods.project

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.globalfoods.project.sharedlogic.network.orders.FAILED_DELIVERY_REASON_REQUIRED
import com.globalfoods.project.sharedlogic.network.orders.OrderObservations
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import com.globalfoods.project.sharedlogic.network.orders.failedDeliveryReason
import com.globalfoods.project.sharedlogic.network.orders.failedDeliveryReasons
import com.globalfoods.project.sharedlogic.network.orders.isPickup
import com.globalfoods.project.sharedlogic.network.orders.isReadyForDelivery
import com.globalfoods.project.sharedlogic.network.orders.orderStatus
import com.globalfoods.project.sharedlogic.network.orders.visibleToDriver
import com.globalfoods.project.sharedlogic.network.core.sessionUserId
import kotlinx.coroutines.launch

/*
 * Interfaz del repartidor (CU-10, RF-REP-01 y RF-REP-02):
 *  - "Por tomar": pedidos Surtidos a domicilio. Se eligen uno o varios e inicia el reparto.
 *  - "En reparto": se entrega y cobra (Registrar entrega) o se reporta que no se entregó, con motivo;
 *    en ese caso el pedido regresa a Surtido.
 * Cada repartidor ve los Surtidos sin repartidor o asignados a él, y solo sus pedidos En reparto (CU-12).
 */

internal enum class RouteView(val label: String) {
    ToTake("Por tomar"),
    OnRoute("En reparto")
}

/** Pedidos de cada pestaña, del más antiguo al más reciente (se entregan en orden de llegada). */
internal fun routeOrders(orders: List<Order>, view: RouteView, driverUserId: Int? = sessionUserId): List<Order> = orders.filter { order ->
    val response = order.response ?: return@filter false
    response.visibleToDriver(driverUserId) && when (view) {
        RouteView.ToTake -> response.isReadyForDelivery
        RouteView.OnRoute -> response.orderStatus == OrderStatus.InDelivery
    }
}.sortedWith(compareBy<Order> { it.response?.date ?: 0 }.thenBy { it.id })

/** Cuántos pedidos mandó la API y cuántos hay de cada estado, para explicar una lista vacía. */
internal fun routeSummary(orders: List<Order>): String {
    if (orders.isEmpty()) return "La API no devolvió pedidos."
    val byStatus = orders.groupingBy { it.response?.orderStatus?.label ?: "Otro" }.eachCount()
    val supplied = orders.mapNotNull { it.response }.filter { it.orderStatus == OrderStatus.Supplied }
    val pickup = supplied.count { it.isPickup }
    return buildString {
        append("Pedidos recibidos: ${orders.size} (")
        append(byStatus.entries.joinToString(", ") { "${it.key}: ${it.value}" })
        append(").")
        if (pickup > 0) append(" $pickup Surtido(s) son de recolección en congeladora.")
    }
}

/** Mensaje después de iniciar el reparto: cuántos se tomaron y cuáles ya no estaban disponibles. */
internal fun startDeliveryMessage(taken: Int, failures: List<String>): String = buildString {
    if (taken > 0) append(if (taken == 1) "1 pedido salió a reparto." else "$taken pedidos salieron a reparto.")
    failures.forEach { if (isNotEmpty()) append("\n"); append(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeliveryRouteScreen(
    refreshKey: Int,
    onOrderSelected: (Order) -> Unit,
    onRegisterDelivery: (Order) -> Unit,
    onLogout: () -> Unit,
    notice: String? = null,
    onNoticeShown: () -> Unit = {}
) {
    val repository = remember { OrderRepository() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var orders by remember { mutableStateOf<List<Order>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var view by rememberSaveable { mutableStateOf(RouteView.ToTake) }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var working by remember { mutableStateOf(false) }
    var failing by remember { mutableStateOf<Order?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    LaunchedEffect(refreshKey, reloadKey) {
        loadError = null
        loadOrders(
            repository,
            onOrders = { loaded -> orders = loaded; selected = selected.filter { id -> loaded.any { it.id == id } }.toSet() },
            // RF-REP-01: no se muestra una lista parcial ni vacía cuando falla la consulta.
            onError = { detail ->
                orders = emptyList()
                loadError = "No fue posible cargar los pedidos. Intente nuevamente." + "\n" + detail
            }
        )
        loading = false
        refreshing = false
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            onNoticeShown()
            snackbar.showSnackbar(notice, duration = SnackbarDuration.Short)
        }
    }

    val toTake = remember(orders) { routeOrders(orders, RouteView.ToTake) }
    val onRoute = remember(orders) { routeOrders(orders, RouteView.OnRoute) }
    val visible = if (view == RouteView.ToTake) toTake else onRoute

    if (showSettings) {
        AppSettingsDialog(onDismissRequest = { showSettings = false }, onLogout = onLogout)
    }

    Scaffold(
        containerColor = Background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ScreenHeader(eyebrow = "REPARTO", title = "MIS ENTREGAS") {
                HeaderIconAction(Icons.Outlined.Refresh, "Actualizar pedidos", enabled = !loading && !working) { reloadKey++ }
                HeaderIconAction(Icons.Outlined.Settings, "Configuración") { showSettings = true }
            }
        },
        bottomBar = {
            if (view == RouteView.ToTake && selected.isNotEmpty()) {
                Button(
                    onClick = {
                        working = true
                        scope.launch {
                            val ids = selected.toList()
                            val results = repository.startDelivery(ids)
                            val failures = results.values.mapNotNull { it.exceptionOrNull()?.message }
                            selected = emptySet()
                            working = false
                            reloadKey++
                            snackbar.showSnackbar(startDeliveryMessage(ids.size - failures.size, failures), duration = SnackbarDuration.Long)
                        }
                    },
                    enabled = !working,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Navy, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp)
                ) {
                    Text(
                        if (working) "Iniciando…" else "Iniciar reparto (${selected.size})",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SegmentedTabs(
                    options = RouteView.entries,
                    selected = view,
                    label = { "${it.label} · ${if (it == RouteView.ToTake) toTake.size else onRoute.size}" },
                    onSelected = { view = it }
                )
            }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { refreshing = true; reloadKey++ },
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().widthIn(max = 520.dp).align(Alignment.TopCenter).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
                        loading -> item { Text("Cargando pedidos…", color = Gray, modifier = Modifier.padding(vertical = 24.dp)) }
                        loadError != null -> item {
                            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(loadError!!, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                                TextButton(onClick = { reloadKey++ }) { Text("Reintentar") }
                            }
                        }
                        visible.isEmpty() -> item {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 40.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    if (view == RouteView.ToTake) "No hay pedidos listos para reparto." else "No tienes pedidos en reparto.",
                                    color = Gray,
                                    textAlign = TextAlign.Center
                                )
                                // Ayuda a saber si la API no mandó pedidos o si ninguno cumple (Surtido y a domicilio).
                                Spacer(Modifier.height(8.dp))
                                Text(routeSummary(orders), color = Gray, fontSize = 12.sp, textAlign = TextAlign.Center)
                            }
                        }
                        else -> items(visible, key = { it.id }) { order ->
                            RouteOrderCard(
                                order = order,
                                selectable = view == RouteView.ToTake,
                                isSelected = order.id in selected,
                                enabled = !working,
                                onToggle = { selected = if (order.id in selected) selected - order.id else selected + order.id },
                                onOpen = { onOrderSelected(order) },
                                onDeliver = { onRegisterDelivery(order) },
                                onFailed = { failing = order }
                            )
                        }
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }

    failing?.let { order ->
        FailedDeliveryDialog(
            order = order,
            onDismiss = { failing = null },
            onConfirm = { reason ->
                failing = null
                working = true
                scope.launch {
                    val result = repository.reportFailedDelivery(order.id, reason)
                    working = false
                    reloadKey++
                    snackbar.showSnackbar(
                        result.fold(
                            onSuccess = { "Pedido ${order.number}: entrega no realizada. Regresó a Surtido." },
                            onFailure = { it.message ?: "El cambio no se guardó por falta de conexión. Intente nuevamente." }
                        ),
                        duration = SnackbarDuration.Long
                    )
                }
            }
        )
    }
}

@Composable
private fun RouteOrderCard(
    order: Order,
    selectable: Boolean,
    isSelected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onDeliver: () -> Unit,
    onFailed: () -> Unit
) {
    val response = order.response
    val delivery = remember(response?.notes) { OrderObservations.decode(response?.notes).delivery }
    val address = delivery?.address?.takeIf { it.isNotBlank() } ?: order.destination.ifBlank { "Sin dirección registrada" }
    val phone = response?.client?.phone?.takeIf { it.isNotBlank() }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selectable) Modifier.selectable(selected = isSelected, enabled = enabled, role = Role.Checkbox, onClick = onToggle)
                else Modifier.clickable(onClick = onOpen)
            ),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = if (isSelected) Color(0xFFE6F4F1) else Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectable) {
                    Checkbox(checked = isSelected, onCheckedChange = null, enabled = enabled)
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("${order.number} · ${order.client}", color = Navy, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(order.elapsed, color = Gray, fontSize = 12.sp)
                }
                Text(order.total, color = Navy, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            Text(address, color = Navy, fontSize = 13.sp)
            delivery?.references?.takeIf { it.isNotBlank() }?.let { Text("Ref: $it", color = Gray, fontSize = 12.sp) }
            phone?.let { Text("Tel. $it", color = Gray, fontSize = 12.sp) }
            Spacer(Modifier.height(6.dp))
            Text(
                order.products.joinToString(" · ") { "${it.name} ${formatOrderKg(it.quantity)} kg" },
                color = Gray,
                fontSize = 12.sp
            )
            if (!selectable) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onDeliver,
                        enabled = enabled,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Navy),
                        modifier = Modifier.weight(1f)
                    ) { Text("Entregar y cobrar") }
                    OutlinedButton(
                        onClick = onFailed,
                        enabled = enabled,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("No se entregó", color = Color(0xFFB91C1C)) }
                }
            } else {
                TextButton(onClick = onOpen, modifier = Modifier.align(Alignment.End)) { Text("Ver detalle") }
            }
        }
    }
}

@Composable
private fun FailedDeliveryDialog(order: Order, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var choice by remember(order.id) { mutableStateOf<String?>(null) }
    var other by remember(order.id) { mutableStateOf("") }
    var tried by remember(order.id) { mutableStateOf(false) }
    val reason = failedDeliveryReason(choice, other)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Entrega no realizada", color = Navy, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Pedido ${order.number}. El pedido regresará a Surtido.", color = Gray, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                failedDeliveryReasons.forEach { option ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = choice == option, role = Role.RadioButton) { choice = option }
                    ) {
                        RadioButton(selected = choice == option, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(option, color = Navy)
                    }
                }
                if (choice == "Otro") {
                    OutlinedTextField(
                        value = other,
                        onValueChange = { other = it.take(250) },
                        label = { Text("Describe el motivo") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (tried && reason == null) {
                    Spacer(Modifier.height(6.dp))
                    Text(FAILED_DELIVERY_REASON_REQUIRED, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { tried = true; reason?.let(onConfirm) },
                colors = ButtonDefaults.buttonColors(containerColor = Navy)
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Gray) } }
    )
}
