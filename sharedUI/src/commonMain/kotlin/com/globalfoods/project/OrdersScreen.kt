package com.globalfoods.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.globalfoods.project.sharedlogic.network.orders.awaitsPaymentBy
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import com.globalfoods.project.sharedlogic.network.orders.orderStatus
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import com.globalfoods.project.sharedlogic.network.auth.UserRole
import kotlinx.coroutines.launch

/** Ordena del pedido más reciente al más antiguo (por fecha de creación y luego por número). */
internal fun sortOrders(orders: List<Order>): List<Order> =
    orders.sortedWith(compareByDescending<Order> { it.response?.date ?: 0 }.thenByDescending { it.id })

/** Agrupaciones de la pestaña Pedidos: lo que sigue en proceso, lo entregado y lo cancelado. */
internal enum class OrdersView(val label: String) {
    Active("Activos"),
    Delivered("Entregados"),
    Cancelled("Cancelados");

    fun includes(order: Order): Boolean = when (OrderStatus.fromCode(order.response?.status ?: 0)) {
        OrderStatus.Delivered -> this == Delivered
        OrderStatus.Cancelled -> this == Cancelled
        // Pendiente, Surtido, En reparto y cualquier código desconocido siguen a la vista como activos.
        else -> this == Active
    }
}

/** Busca por nombre del cliente o por número de pedido ("4" o "#4" encuentran el pedido #4). */
internal fun searchOrders(orders: List<Order>, query: String): List<Order> {
    val text = query.trim()
    if (text.isEmpty()) return orders
    val number = text.removePrefix("#").toIntOrNull()
    return orders.filter { order ->
        order.client.contains(text, ignoreCase = true) || (number != null && order.id == number)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrdersScreen(
    refreshKey: Int = 0,
    onOrderSelected: (Order) -> Unit,
    onTabSelected: (MainTab) -> Unit,
    /** Lo guarda App para conservar la posición al volver del detalle de un pedido. */
    listState: LazyListState = rememberLazyListState(),
    /** Últimos pedidos cargados: se muestran al volver mientras se actualizan. */
    cache: ListsCache = remember { ListsCache() },
    /** Abre la pantalla Registrar entrega del pedido. */
    onRegisterDelivery: (Order) -> Unit = {},
    /** Aviso pendiente (por ejemplo, "Pedido entregado exitosamente") que se muestra al llegar. */
    notice: String? = null,
    onNoticeShown: () -> Unit = {}
) {
    val orderRepository = remember { OrderRepository() }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var orders by remember { mutableStateOf(cache.orders.orEmpty()) }
    var isLoading by remember { mutableStateOf(cache.orders == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    // Se conservan al ir al detalle y regresar.
    var view by rememberSaveable { mutableStateOf(OrdersView.Active) }
    var query by rememberSaveable { mutableStateOf("") }
    // CU-23 (cliente): filtros por estado y por fechas en lugar de las pestañas.
    val isClient = sessionRol == UserRole.Client
    var statusFilter by remember { mutableStateOf<OrderStatus?>(null) }
    var period by rememberSaveable { mutableStateOf(OrderPeriod.All) }
    var fromFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var toFilter by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(notice) {
        if (notice != null) {
            onNoticeShown()
            snackbarHostState.showSnackbar(message = notice, duration = SnackbarDuration.Short)
        }
    }

    LaunchedEffect(refreshKey, reloadKey) {
        isLoading = true
        error = null
        loadOrders(
            orderRepository,
            onOrders = { loaded -> orders = sortOrders(loaded).also { cache.orders = it } },
            onError = {
                if (isClient) {
                    // CU-23 E1: sin información parcial ni guardada; solo el aviso y Reintentar.
                    orders = emptyList()
                    error = "No fue posible consultar sus pedidos. Intente nuevamente."
                } else error = it
            }
        )
        isLoading = false
    }

    val searched = remember(orders, query) { searchOrders(orders, query) }
    // Cliente: primero el periodo, luego la pestaña y, en Activos, el estado.
    val inPeriod = remember(searched, isClient, period, fromFilter, toFilter) {
        when {
            !isClient -> searched
            period == OrderPeriod.Custom -> filterOrders(searched, null, fromFilter, toFilter)
            else -> ordersInRange(searched, periodRange(period, currentPaymentDate()))
        }
    }
    val visible = remember(inPeriod, view, isClient, statusFilter) {
        val inView = inPeriod.filter(view::includes)
        if (isClient && statusFilter != null) inView.filter { it.response?.status == statusFilter!!.code } else inView
    }
    val clientFiltersOn = statusFilter != null || period != OrderPeriod.All
    val clearClientFilters = {
        statusFilter = null
        period = OrderPeriod.All
        fromFilter = null
        toFilter = null
    }

    Scaffold(
        containerColor = Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            ScreenHeader(eyebrow = "PANEL DE CONTROL", title = "PEDIDOS") {
                // Refresca las etapas del almacén y las entregas confirmadas desde el móvil.
                HeaderIconAction(Icons.Outlined.Refresh, "Actualizar pedidos", enabled = !isLoading) { reloadKey++ }
            }
        },
        bottomBar = { DashboardNavigation(MainTab.Pedidos, onTabSelected) }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            // Búsqueda y pestañas fijas; solo la lista se desplaza.
            PinnedTop(listState) {
                SearchField(query = query, onQueryChange = { query = it })
                if (isClient) {
                    ViewTabs(orders = inPeriod, selected = view, onSelected = { view = it; statusFilter = null })
                    if (view == OrdersView.Active) {
                        StatusChips(orders = inPeriod.filter(OrdersView.Active::includes), selected = statusFilter, onSelected = { statusFilter = it })
                    }
                    PeriodRow(period = period, filtersOn = clientFiltersOn, onPeriod = {
                        period = it
                        if (it != OrderPeriod.Custom) { fromFilter = null; toFilter = null }
                    }, onClear = clearClientFilters)
                    if (period == OrderPeriod.Custom) {
                        DateRangeFilter(from = fromFilter, to = toFilter, onFromChange = { fromFilter = it }, onToChange = { toFilter = it })
                    }
                    val summary = buildList {
                        add("Mostrando ${visible.size} ${if (visible.size == 1) "pedido" else "pedidos"}")
                        statusFilter?.let { add(it.label) }
                        if (period != OrderPeriod.All) add(period.label)
                    }.joinToString(" · ")
                    Text(summary, color = Gray, fontSize = 12.sp)
                } else {
                    ViewTabs(orders = searched, selected = view, onSelected = { view = it })
                }
            }
            // Deslizar hacia abajo vuelve a consultar los pedidos.
            PullToRefreshBox(
                isRefreshing = isLoading && orders.isNotEmpty(),
                onRefresh = { reloadKey++ },
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 520.dp)
                        .align(Alignment.TopCenter)
                        .padding(horizontal = DashboardHorizontalPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item { Spacer(Modifier.height(2.dp)) }
                    error?.let { message ->
                        item {
                            Column {
                                Text(message, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                                TextButton(onClick = { reloadKey++ }) { Text("Reintentar") }
                            }
                        }
                    }
                    when {
                        isLoading && orders.isEmpty() -> item {
                            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Green)
                            }
                        }
                        isClient && period == OrderPeriod.Custom && dateRangeError(fromFilter, toFilter) != null -> Unit
                        isClient && visible.isEmpty() && error == null && orders.isNotEmpty() && query.isBlank() && clientFiltersOn -> item {
                            Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("No hay pedidos con esos filtros.", color = Gray, fontSize = 13.sp, textAlign = TextAlign.Center)
                                TextButton(onClick = clearClientFilters) { Text("Limpiar filtros") }
                            }
                        }
                        visible.isEmpty() && error == null -> item {
                            Text(
                                when {
                                    // CU-23 A1: texto exacto para el cliente sin pedidos.
                                    orders.isEmpty() && isClient -> "Aún no tiene pedidos registrados."
                                    orders.isEmpty() -> "Todavía no hay pedidos registrados."
                                    query.isNotBlank() -> "No hay pedidos que coincidan con la búsqueda."
                                    isClient && clientFiltersOn -> "No hay pedidos con esos filtros."
                                    else -> "No hay pedidos ${view.label.lowercase()}."
                                },
                                color = Gray,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp)
                            )
                        }
                        else -> items(visible, key = { it.id }) { order ->
                            OrderCard(
                                order = order,
                                onClick = { onOrderSelected(order) },
                                onRegisterPayment = if (order.response?.awaitsPaymentBy(sessionRol) == true) {
                                    { onRegisterDelivery(order) }
                                } else null
                            )
                        }
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
internal fun SearchField(query: String, onQueryChange: (String) -> Unit, placeholder: String = "Buscar pedido") {
    val focusManager = LocalFocusManager.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(Color.White, RoundedCornerShape(12.dp))
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp)
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = Gray, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(placeholder, color = Gray, fontSize = 14.sp)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                // La tecla del teclado dice "Buscar" y lo cierra (la búsqueda ya se aplica al escribir).
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                textStyle = TextStyle(color = Navy, fontSize = 14.sp),
                cursorBrush = SolidColor(Navy),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "Limpiar búsqueda",
                tint = Gray,
                modifier = Modifier.size(20.dp).clickable { onQueryChange("") }
            )
        }
    }
}

@Composable
private fun ViewTabs(
    orders: List<Order>,
    selected: OrdersView,
    onSelected: (OrdersView) -> Unit
) {
    SegmentedTabs(
        options = OrdersView.entries,
        selected = selected,
        label = { view -> "${view.label} · ${orders.count(view::includes)}" },
        onSelected = onSelected
    )
}

/** Chips de estado de la pestaña Activos (cliente): Todos, Pendiente, Surtido y En reparto. */
@Composable
private fun StatusChips(orders: List<Order>, selected: OrderStatus?, onSelected: (OrderStatus?) -> Unit) {
    val scroll = rememberScrollState()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(scroll)
        ) {
            FilterChipPill("Todos · ${orders.size}", null, selected == null) { onSelected(null) }
            activeStatuses.forEach { status ->
                val count = orders.count { it.response?.status == status.code }
                FilterChipPill("${status.label} · $count", status.color, selected == status) { onSelected(status) }
            }
        }
        // Barra tenue que indica que hay más chips a la derecha.
        if (scroll.maxValue > 0) {
            Box(
                Modifier.fillMaxWidth().height(3.dp).drawBehind {
                    val total = size.width + scroll.maxValue
                    val thumb = size.width * size.width / total
                    val start = (size.width - thumb) * scroll.value / scroll.maxValue
                    drawRoundRect(Color(0x0A000000), cornerRadius = CornerRadius(size.height / 2))
                    drawRoundRect(
                        Color(0x1F000000),
                        topLeft = Offset(start, 0f),
                        size = Size(thumb, size.height),
                        cornerRadius = CornerRadius(size.height / 2)
                    )
                }
            )
        }
    }
}

@Composable
private fun FilterChipPill(text: String, dot: Color?, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(if (selected) Navy else Color.White, RoundedCornerShape(50))
            .border(1.dp, if (selected) Navy else Color(0xFFE2E8F0), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = if (selected) Color.White else Navy, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** Botón de periodo con atajos y el enlace Limpiar cuando hay algún filtro activo. */
@Composable
private fun PeriodRow(period: OrderPeriod, filtersOn: Boolean, onPeriod: (OrderPeriod) -> Unit, onClear: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(Color.White, RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(10.dp))
                    .clickable { open = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Outlined.DateRange, contentDescription = null, tint = Navy, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Periodo: ${period.label}", color = Navy, fontSize = 13.sp)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                OrderPeriod.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = { open = false; onPeriod(option) })
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (filtersOn) TextButton(onClick = onClear) { Text("Limpiar") }
    }
}

/** Pestañas del mismo ancho dentro de una barra gris; la seleccionada va en azul. */
@Composable
internal fun <T> SegmentedTabs(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelected: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
            .padding(4.dp)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .background(if (isSelected) Navy else Color.Transparent, RoundedCornerShape(9.dp))
                    .clickable { onSelected(option) }
            ) {
                Text(
                    label(option),
                    color = if (isSelected) Color.White else Navy,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}
