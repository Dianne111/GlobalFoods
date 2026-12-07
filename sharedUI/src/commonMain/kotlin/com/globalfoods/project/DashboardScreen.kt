package com.globalfoods.project

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import globalfoods.sharedui.generated.resources.Res
import globalfoods.sharedui.generated.resources.global_foods_logo
import org.jetbrains.compose.resources.painterResource

// Imports de red
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import com.globalfoods.project.sharedlogic.network.orders.orderStatus
import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.core.sessionIdCliente
import com.globalfoods.project.sharedlogic.network.core.sessionNombreUsuario
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import com.globalfoods.project.sharedlogic.network.dashboard.DashboardRepository
import com.globalfoods.project.sharedlogic.network.dashboard.ArticuloInventario
import com.globalfoods.project.sharedlogic.network.orders.Client
import com.globalfoods.project.sharedlogic.network.orders.OrderObservations
import com.globalfoods.project.sharedlogic.network.clients.ClientRepository
import com.globalfoods.project.sharedlogic.network.orders.Branch
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.paymentMethodLabel
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.cortes.CorteRepository
import com.globalfoods.project.sharedlogic.network.cortes.OrdenCorte

internal val Navy = Color(0xFF143D58)
internal val Background = Color(0xFFF1F8FA)
internal val Green = Color(0xFF0DB982)
internal val Gray = Color(0xFF64748B)
private val CardShape = RoundedCornerShape(12.dp)
internal val DashboardHorizontalPadding = 16.dp
internal val DashboardHeaderHeight = 123.dp
private val InventoryHeaderColor = Color(0xFFF8FAFC)
private val InventoryHeaders = listOf("TALLA", "PRECIO", "MASTER", "STOCK")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    refreshKey: Int = 0,
    onOrderSelected: (Order) -> Unit = {},
    onNewOrder: () -> Unit = {},
    onLogout: () -> Unit = {},
    onTabSelected: (MainTab) -> Unit = {},
    /** Lo guarda App para conservar la posición al volver del detalle de un pedido. */
    listState: LazyListState = rememberLazyListState(),
    /** Últimos datos cargados: se muestran al volver mientras se actualizan. */
    cache: ListsCache = remember { ListsCache() }
) {

    val dashboardRepository = remember { DashboardRepository() }
    val orderRepository = remember { OrderRepository() }
    val corteRepository = remember { CorteRepository() }
    val scope = rememberCoroutineScope()

    var inventarioList by remember { mutableStateOf(cache.inventory.orEmpty()) }
    var isLoadingInventario by remember { mutableStateOf(cache.inventory == null) }
    var errorMensaje by remember { mutableStateOf<String?>(null) }
    var orderItems by remember { mutableStateOf(cache.dashboardOrders.orEmpty()) }
    var orderError by remember { mutableStateOf<String?>(null) }
    var ordersReloadKey by remember { mutableStateOf(0) }
    // Deslizar hacia abajo vuelve a consultar el inventario y los pedidos.
    var pullKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }

    // Estados para el módulo de cortes
    var cortePendiente by remember { mutableStateOf<OrdenCorte?>(null) }
    var mostrarAvisoCorte by remember { mutableStateOf(false) }
    var mostrarInputCodigo by remember { mutableStateOf(false) }
    var codigoIngresado by remember { mutableStateOf("") }
    var errorCodigo by remember { mutableStateOf<String?>(null) }
    var isValidadorCorte by remember { mutableStateOf(false) }

    LaunchedEffect(refreshKey, pullKey) {
        if (!sessionRol.canSeeInventory) return@LaunchedEffect
        val resultado = dashboardRepository.obtenerInventario()
        isLoadingInventario = false

        resultado.fold(
            onSuccess = { datos -> inventarioList = datos; cache.inventory = datos },
            onFailure = { error -> errorMensaje = error.message }
        )
    }

    LaunchedEffect(refreshKey, ordersReloadKey, pullKey) {
        orderError = null
        loadOrders(
            orderRepository,
            onOrders = { orderItems = it; cache.dashboardOrders = it },
            onError = { orderError = it }
        )
        refreshing = false
    }

    // Consultar si hay orden de corte pendiente si el usuario es Empleado
    LaunchedEffect(refreshKey, pullKey) {
        if (sessionRol == UserRole.Seller) {
            corteRepository.getCortePendiente().onSuccess { orden ->
                cortePendiente = orden
                if (orden != null && orden.estatus == "Pendiente") {
                    mostrarAvisoCorte = true
                }
            }
        }
    }

    Scaffold(
        containerColor = Background,
        topBar = { DashboardHeader(onLogout) },
        bottomBar = { DashboardNavigation(MainTab.Inicio, onTabSelected) }
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
        ) {
            // --- BANNER PERSISTENTE SUPERIOR PARA CORTE PENDIENTE ---
            cortePendiente?.let { corte ->
                if (!mostrarAvisoCorte && !mostrarInputCodigo) {
                    Surface(
                        color = Color(0xFFFEF3C7),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = Color(0xFFD97706),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Tienes un corte pendiente",
                                color = Color(0xFF92400E),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { mostrarInputCodigo = true },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF006699)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Agregar código", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // El botón queda fijo arriba; el inventario y los pedidos se desplazan debajo.
            // CU-05: solo la asesora registra pedidos desde aquí (el administrador supervisa).
            if (sessionRol.canCreateOrders) {
                PinnedTop(listState) {
                    NewOrderButton(onClick = onNewOrder)
                }
            }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { refreshing = true; pullKey++ },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 520.dp)
                        .align(Alignment.TopCenter)
                        .padding(horizontal = DashboardHorizontalPadding),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    item {
                        Spacer(Modifier.height(7.dp))
                        // CU-04: el inventario lo consultan la asesora y el administrador.
                        if (sessionRol.canSeeInventory) {
                        SectionLabel("INVENTARIO")
                        Spacer(Modifier.height(8.dp))

                        if (isLoadingInventario) {
                            Box(modifier = Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Green)
                            }
                        } else if (errorMensaje != null) {
                            Text(text = errorMensaje!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                        } else {
                            InventoryTable(inventarioList)
                        }

                        Spacer(Modifier.height(18.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionLabel("PEDIDOS ACTUALES")
                            Spacer(Modifier.weight(1f))
                            // Los estados vienen de la API; este botón vuelve a consultarlos.
                            TextButton(onClick = { ordersReloadKey++ }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Actualizar", fontSize = 12.sp)
                            }
                        }
                    }

                    orderError?.let { message ->
                        item {
                            Column {
                                Text(message, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                                TextButton(onClick = { ordersReloadKey++ }) { Text("Reintentar") }
                            }
                        }
                    }

                    // Inicio muestra solo los pedidos en proceso (Pendiente, Surtido y En reparto);
                    // los entregados y cancelados se consultan en la pestaña Pedidos.
                    items(orderItems.filter { it.response?.orderStatus?.isInProcess == true }) { order ->
                        OrderCard(order, onClick = { onOrderSelected(order) })
                        Spacer(Modifier.height(10.dp))
                    }

                    item {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "GLOBAL FOODS MÉXICO © 2026",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            color = Navy.copy(alpha = .65f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            textAlign = TextAlign.Center
                        )
                    }

                }
            }

        }
    }

    // ==========================================
    // --- DIÁLOGOS FLOTANTES DE CORTE ---
    // ==========================================

    if (mostrarAvisoCorte && cortePendiente != null) {
        AlertDialog(
            onDismissRequest = {},
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier.size(48.dp).background(Color(0xFFFEF3C7), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null, tint = Color(0xFFD97706))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Tienes un corte pendiente por pagar", fontWeight = FontWeight.Bold, color = Navy, textAlign = TextAlign.Center)
                }
            },
            text = {
                Text(
                    "El administrador solicitó un corte. Ingresa el código para realizarlo.",
                    textAlign = TextAlign.Center,
                    color = Gray
                )
            },
            confirmButton = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            mostrarAvisoCorte = false
                            mostrarInputCodigo = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Navy),
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Agregar código", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { mostrarAvisoCorte = false },
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Realizar más tarde", color = Gray)
                    }
                }
            }
        )
    }

    if (mostrarInputCodigo && cortePendiente != null) {
        AlertDialog(
            onDismissRequest = {},
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier.size(48.dp).background(Color(0xFFE0F2FE), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.VpnKey, contentDescription = null, tint = Color(0xFF0284C7))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Ingresa el código del corte", fontWeight = FontWeight.Bold, color = Navy, textAlign = TextAlign.Center)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Escribe el código que te proporcionó el administrador.", fontSize = 12.sp, color = Gray, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = codigoIngresado,
                        onValueChange = {
                            if (it.length <= 4) codigoIngresado = it.filter(Char::isDigit)
                            errorCodigo = null
                        },
                        label = { Text("Código del corte") },
                        placeholder = { Text("Ingresa el código") },
                        singleLine = true,
                        isError = errorCodigo != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    if (errorCodigo != null) {
                        Text(
                            text = errorCodigo!!,
                            color = Color(0xFFB91C1C),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val id = cortePendiente?.id ?: return@Button
                            isValidadorCorte = true
                            scope.launch {
                                corteRepository.confirmarCorte(id, codigoIngresado).fold(
                                    onSuccess = {
                                        isValidadorCorte = false
                                        mostrarInputCodigo = false
                                        cortePendiente = null
                                        codigoIngresado = ""
                                    },
                                    onFailure = { err ->
                                        isValidadorCorte = false
                                        errorCodigo = err.message ?: "Código incorrecto. Verifica e intenta de nuevo."
                                    }
                                )
                            }
                        },
                        enabled = codigoIngresado.length == 4 && !isValidadorCorte,
                        colors = ButtonDefaults.buttonColors(containerColor = Navy),
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isValidadorCorte) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                        } else {
                            Text("Validar código", fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            mostrarInputCodigo = false
                            codigoIngresado = ""
                            errorCodigo = null
                        },
                        enabled = !isValidadorCorte,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancelar", color = Gray)
                    }
                }
            }
        )
    }
}

/**
 * Consulta los pedidos y los entrega primero tal como llegan; si a alguno le falta el nombre del cliente,
 * consulta el catálogo de clientes y los vuelve a entregar ya completos.
 */
internal suspend fun loadOrders(
    orderRepository: OrderRepository,
    onOrders: (List<Order>) -> Unit,
    onError: (String) -> Unit
) {
    orderRepository.getOrders().fold(
        onSuccess = { all ->
            val response = visibleToCurrentUser(all)
            // Un cliente no puede (ni debe) consultar el catálogo de clientes: sus pedidos llevan su propio nombre.
            val ownClient = ownClientForSession()
            if (ownClient != null) {
                val clients = mapOf(ownClient.id to ownClient)
                onOrders(response.map { toOrder(it, clients) })
                // Sus sucursales dan el nombre del destino a los pedidos que solo traen IdSucursal.
                orderRepository.getBranches(ownClient.id).onSuccess { branches ->
                    val names = branches.associate { it.id to it.name }
                    onOrders(response.map { toOrder(it, clients, names) })
                }
                return@fold
            }
            onOrders(response.map { toOrder(it) })
            // Nombres, teléfonos y sucursales de los clientes. Si el rol no puede consultarlos (repartidor),
            // la API los rechaza y los pedidos se quedan con lo que traen; no es un error de la pantalla.
            val needsClients = response.any {
                it.clientId != null && it.client?.name.isNullOrBlank() &&
                        OrderObservations.decode(it.notes).delivery?.clientName.isNullOrBlank()
            }
            var clientsById = emptyMap<Int, Client>()
            if (needsClients) {
                orderRepository.getClients().fold(
                    onSuccess = { clients ->
                        clientsById = clients.associateBy { it.id }
                        onOrders(response.map { toOrder(it, clientsById) })
                    },
                    // Los pedidos ya se mostraron: sin los nombres solo se ve "Nombre no disponible".
                    onFailure = { }
                )
                // /clientes/activos no trae a los clientes dados de baja ni a los que aún no tienen
                // sucursal activa; sus pedidos se completan con la lista completa (GET /api/clientes).
                val missing = response.mapNotNull { it.clientId }.filter { id -> clientsById[id] == null }.toSet()
                if (missing.isNotEmpty() && sessionRol.canSeeClients) {
                    ClientRepository().getClients().onSuccess { all ->
                        clientsById = clientsById + all.filter { it.id in missing }
                            .associate { it.id to Client(id = it.id, name = it.name, phonePascal = it.phone) }
                        onOrders(response.map { toOrder(it, clientsById) })
                    }
                }
            }
            // El formato web no siempre trae el nombre ni la dirección de la sucursal en Observaciones.
            val branchesById = mutableMapOf<Int, Branch>()
            val clientsWithBranches = response.filter {
                val delivery = OrderObservations.decode(it.notes).delivery
                (it.branchId ?: 0) > 0 && (delivery?.branchName.isNullOrBlank() || delivery?.address.isNullOrBlank())
            }.mapNotNull { it.clientId ?: it.client?.id }.distinct()
            for (clientId in clientsWithBranches) {
                orderRepository.getBranches(clientId).onSuccess { branches ->
                    branchesById.putAll(branches.associateBy { it.id })
                }
            }
            onOrders(response.map { toOrder(it, clientsById, branchesById.mapValues { it.value.name }, branchesById) })
        },
        onFailure = { onError(it.message ?: "No se pudieron cargar los pedidos.") }
    )
}

/** Para el rol Cliente, su propio cliente armado con los datos de la sesión; null para los demás roles. */
internal fun ownClientForSession(
    role: UserRole = sessionRol,
    clientId: Int? = sessionIdCliente,
    userName: String? = sessionNombreUsuario
): Client? =
    if (role == UserRole.Client && clientId != null) Client(id = clientId, name = userName.orEmpty()) else null

/**
 * Un Cliente solo ve sus pedidos. Esto es solo para la pantalla: la protección real debe hacerla
 * la API filtrando por el IdCliente del token. Sin IdCliente en la sesión no se muestra ninguno.
 */
internal fun visibleToCurrentUser(
    orders: List<OrderResponse>,
    role: UserRole = sessionRol,
    clientId: Int? = sessionIdCliente
): List<OrderResponse> =
    if (role != UserRole.Client) orders
    else orders.filter { clientId != null && (it.clientId ?: it.client?.id) == clientId }

/** Convierte la fecha de la API (yyyyMMdd) a dd/MM/yyyy. */
/** CU-23: así se muestra un pedido sin sucursal (IdSucursal null o 0). */
internal const val PICKUP_DESTINATION = "Recolección en congeladora"

internal fun formatOrderDate(date: Int?): String? {
    val digits = date?.toString()?.takeIf { it.length == 8 && it.all(Char::isDigit) } ?: return null
    return "${digits.substring(6, 8)}/${digits.substring(4, 6)}/${digits.substring(0, 4)}"
}

internal fun toOrder(
    response: OrderResponse,
    clientsById: Map<Int, Client> = emptyMap(),
    branchNames: Map<Int, String> = emptyMap(),
    /** Sucursales conocidas por Id, para la dirección y las referencias de la entrega. */
    branchesById: Map<Int, Branch> = emptyMap()
): Order {
    val client = response.client?.takeIf { it.name.isNotBlank() }
        ?: response.clientId?.let { clientsById[it] }
        ?: response.client
    val delivery = OrderObservations.decode(response.notes).delivery
    val clientName = delivery?.clientName?.takeIf { it.isNotBlank() }
        ?: client?.name?.takeIf { it.isNotBlank() }
        ?: response.clientName?.takeIf { it.isNotBlank() }
        ?: "Nombre no disponible"
    val branch = response.branchId?.let { id ->
        branchesById[id] ?: client?.branches?.firstOrNull { it.id == id }
    }
    return Order(
        number = "#${response.id}",
        client = clientName,
        total = formatMoney(response.total),
        items = "${response.lines.size} Items",
        status = statusLabel(response.status),
        statusColor = statusColor(response.status),
        elapsed = formatOrderDate(response.deliveryDate)?.let { "Entrega $it" }
            ?: formatOrderDate(response.date)?.let { "Registrado $it" } ?: "Sin fecha",
        accent = statusColor(response.status),
        totalKg = "${response.totalKg} kg",
        products = response.lines.map { OrderProduct(it.size, it.price, it.quantity, it.subtotal) },
        id = response.id,
        response = response.copy(client = client),
        // Dirección, referencias y teléfono de la entrega (RF-REP-01).
        address = delivery?.address?.takeIf { it.isNotBlank() }
            ?: response.deliveryAddress?.takeIf { it.isNotBlank() }
            ?: branch?.address.orEmpty(),
        references = delivery?.references?.takeIf { it.isNotBlank() }
            ?: response.deliveryReferences?.takeIf { it.isNotBlank() }.orEmpty(),
        phone = delivery?.phone?.takeIf { it.isNotBlank() }
            ?: client?.phone?.takeIf { it.isNotBlank() }
            ?: response.clientPhone?.takeIf { it.isNotBlank() }
            ?: branch?.phone.orEmpty(),
        // CU-23: nombre de la sucursal o "Recolección en congeladora".
        destination = when {
            delivery?.method == "Recolección" -> PICKUP_DESTINATION
            !delivery?.branchName.isNullOrBlank() -> delivery?.branchName.orEmpty()
            !response.branchName.isNullOrBlank() -> response.branchName.orEmpty()
            (response.branchId ?: 0) <= 0 -> PICKUP_DESTINATION
            else -> response.branchId?.let { id -> branchNames[id] ?: branch?.name }.orEmpty()
        }
    )
}

@Composable
private fun InventoryTable(articulos: List<ArticuloInventario>) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Color.White)
            .heightIn(max = 240.dp)
    ) {
        // ENCABEZADO FIJO
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp) // Un poco más de altura para el encabezado
                .background(InventoryHeaderColor),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InventoryHeaders.forEach { TableCell(it, isHeader = true) }
        }

        // CUERPO CON SCROLL Y BARRA LATERAL
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .simpleVerticalScrollbar(scrollState) // <-- Barra de scroll activada
        ) {
            if (articulos.isEmpty()) {
                Text(
                    "No hay inventario disponible",
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    color = Gray,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            } else {
                articulos.forEach { articulo ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 40.dp) // Altura mínima elástica para textos largos
                            .background(Color.White)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            articulo.talla,
                            "$${articulo.precio}",
                            articulo.master.toString(),
                            articulo.cantidadKg.toString()
                        ).forEach { TableCell(it, isHeader = false) }
                    }
                    HorizontalDivider(color = Color(0xFFF1F8FA), thickness = 1.dp)
                }
            }
        }
    }
}

@Composable
private fun DashboardHeader(onLogout: () -> Unit) {
    var showSettings by remember { mutableStateOf(false) }

    if (showSettings) {
        AppSettingsDialog(
            onDismissRequest = { showSettings = false },
            onLogout = onLogout
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(DashboardHeaderHeight)
            .background(Navy)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)
            .statusBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(Res.drawable.global_foods_logo),
                contentDescription = "Global Foods México",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(width = 100.dp, height = 50.dp)
            )
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { showSettings = true },
                modifier = Modifier.size(32.dp).background(Color.White.copy(alpha = .12f), RoundedCornerShape(50))
            ) {
                Icon(Icons.Outlined.Settings, "Configuración", tint = Color.White, modifier = Modifier.size(19.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("PANEL DE CONTROL", color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .5.sp)
        Text("DASHBOARD DE VENTAS", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun NewOrderButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().height(40.dp).clip(CardShape).background(Green)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("+  Nuevo Pedido", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SectionLabel(label: String) {
    Text(label, color = Navy, fontSize = 12.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun RowScope.TableCell(value: String, isHeader: Boolean) {
    Text(
        text = value,
        modifier = Modifier.weight(1f).padding(horizontal = 4.dp), // Margen para evitar choques
        textAlign = TextAlign.Center,
        color = if (isHeader) Color(0xFF475569) else Color(0xFF374151),
        fontSize = if (isHeader) 9.sp else 12.sp,
        fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Medium,
        lineHeight = 14.sp // Mejora la lectura si el texto baja a dos líneas
    )
}

enum class MainTab(val label: String) {
    Inicio("INICIO"),
    Pedidos("PEDIDOS"),
    Clientes("CLIENTES"),
    Sucursales("SUCURSALES")
}

/** Pestañas que ve cada rol. El cliente administra sus sucursales en lugar del catálogo de clientes. */
internal fun tabsFor(role: UserRole): List<MainTab> = when (role) {
    UserRole.Administrator, UserRole.Seller -> listOf(MainTab.Inicio, MainTab.Pedidos, MainTab.Clientes)
    // El repartidor trabaja en una sola pantalla de reparto, sin barra inferior.
    UserRole.DeliveryDriver -> emptyList()
    UserRole.Client -> listOf(MainTab.Inicio, MainTab.Pedidos, MainTab.Sucursales)
}

private val MainTab.icon
    get() = when (this) {
        MainTab.Inicio -> Icons.Outlined.Home
        MainTab.Pedidos -> Icons.Outlined.ReceiptLong
        MainTab.Clientes -> Icons.Outlined.People
        MainTab.Sucursales -> Icons.Outlined.Storefront
    }

@Composable
internal fun DashboardNavigation(
    selected: MainTab = MainTab.Inicio,
    onTabSelected: (MainTab) -> Unit = {}
) {
    NavigationBar(
        modifier = Modifier.navigationBarsPadding().height(66.dp),
        containerColor = Color.White,
        tonalElevation = 0.dp
    ) {
        tabsFor(sessionRol).forEach { tab ->
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onTabSelected(tab) },
                icon = { Icon(tab.icon, tab.label, modifier = Modifier.size(19.dp)) },
                label = { Text(tab.label, fontSize = 8.sp) }
            )
        }
    }
}

@Composable
internal fun OrderCard(order: Order, onClick: () -> Unit, onRegisterPayment: (() -> Unit)? = null) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        // La altura la define el contenido (antes era fija y se cortaba el tercer renglón).
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(order.accent))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(order.number, color = Navy, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(order.status, color = order.statusColor, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(order.statusColor.copy(alpha = .12f), RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 4.dp))
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // El cliente ya sabe que los pedidos son suyos: se le muestra a dónde van.
                    val (label, value) = if (sessionRol == UserRole.Client) {
                        "Entrega en: " to order.destination.ifBlank { "Sucursal no indicada" }
                    } else {
                        "Cliente: " to order.client
                    }
                    Text(label, color = Gray, fontSize = 10.sp)
                    Text(value, color = Navy, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("Total: ${order.total}  ›", color = Navy, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(order.items, color = Gray, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.LocalShipping, null, tint = Gray, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(order.elapsed, color = Gray, fontSize = 10.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text("Pago: ${paymentMethodLabel(order.response?.paymentMethod)}", color = Navy, fontSize = 12.sp)
                if (onRegisterPayment != null) {
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onRegisterPayment,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Navy, contentColor = Color.White)
                    ) {
                        Text(
                            if (order.response?.orderStatus == OrderStatus.Delivered) "Registrar pago" else "Registrar entrega",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

// MODELOS
data class OrderProduct(
    val name: String,
    val price: Double,
    val quantity: Double,
    val subtotal: Double
)

data class Order(
    val number: String,
    val client: String,
    val total: String,
    val items: String,
    val status: String,
    val statusColor: Color,
    val elapsed: String,
    val accent: Color,
    val totalKg: String = "0 kg",
    val products: List<OrderProduct> = emptyList(),
    val id: Int = 0,
    val response: OrderResponse? = null,
    /** A dónde va el pedido: nombre de la sucursal o "Recolección en congeladora". */
    val destination: String = "",
    /** Dirección, referencias y teléfono de la entrega (vacíos si no se conocen). */
    val address: String = "",
    val references: String = "",
    val phone: String = ""
)

val orders = listOf(
    Order(
        number = "#12345",
        client = "Victoria Ontiveros",
        total = "$560.00",
        items = "2 Items",
        status = "PENDIENTE",
        statusColor = Color(0xFFFFA800),
        elapsed = "hace 5 min",
        accent = Color(0xFFFFA000),
        totalKg = "15.5 kg",
        products = listOf(
            OrderProduct("Camarón Talla 41/50", 280.0, 2.0, 560.0)
        )
    ),
    Order(
        number = "#12346",
        client = "Restaurante Mar y Tierra",
        total = "$1,450.00",
        items = "5 Items",
        status = "EN PREPARACIÓN",
        statusColor = Color(0xFF367CF4),
        elapsed = "hace 20 min",
        accent = Color(0xFF367CF4),
        totalKg = "32.0 kg",
        products = listOf(
            OrderProduct("Pulpo Cocido", 450.0, 2.0, 900.0),
            OrderProduct("Filete de Pescado", 183.33, 3.0, 550.0)
        )
    ),
    Order(
        number = "#12347",
        client = "Mariscos El Faro",
        total = "$980.00",
        items = "3 Items",
        status = "EN REPARTO",
        statusColor = Color(0xFF7026DF),
        elapsed = "hace 1 hora",
        accent = Color(0xFF7026DF),
        totalKg = "24.5 kg",
        products = listOf(
            OrderProduct("Callo de Hacha", 980.0, 1.0, 980.0)
        )
    )
)

// FUNCIÓN EXTENSORA PARA DIBUJAR LA BARRA DE SCROLL
fun Modifier.simpleVerticalScrollbar(
    state: ScrollState,
    width: Dp = 6.dp,
    paddingRight: Dp = 4.dp, // La despegamos del borde derecho
    thumbColor: Color = Color(0xFF94A3B8)
): Modifier = drawWithContent {
    drawContent()

    if (state.maxValue > 0) {
        val thumbHeight = 40.dp.toPx()
        val trackHeight = this.size.height
        val scrollableArea = trackHeight - thumbHeight
        val scrollFraction = state.value.toFloat() / state.maxValue.toFloat()
        val scrollbarY = scrollableArea * scrollFraction

        drawRoundRect(
            color = thumbColor,
            topLeft = Offset(this.size.width - width.toPx() - paddingRight.toPx(), scrollbarY),
            size = Size(width.toPx(), thumbHeight),
            cornerRadius = CornerRadius(width.toPx() / 2, width.toPx() / 2)
        )
    }
}