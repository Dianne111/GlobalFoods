package com.globalfoods.project

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.globalfoods.project.sharedlogic.network.orders.awaitsPaymentBy
import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.orders.Branch
import com.globalfoods.project.sharedlogic.network.orders.Client
import com.globalfoods.project.sharedlogic.network.orders.OrderObservations
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.paymentMethodLabel
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import com.globalfoods.project.sharedlogic.network.orders.orderStatus
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import com.globalfoods.project.sharedlogic.network.orders.CANCEL_DESCRIPTION_REQUIRED
import com.globalfoods.project.sharedlogic.network.orders.CANCEL_REASON_REQUIRED
import com.globalfoods.project.sharedlogic.network.orders.MAX_CANCEL_DESCRIPTION
import com.globalfoods.project.sharedlogic.network.orders.cancellationReason
import com.globalfoods.project.sharedlogic.network.orders.cancellationReasonError
import com.globalfoods.project.sharedlogic.network.orders.cancellationReasons
import kotlinx.coroutines.launch

/** RF-PED-03: advertencia, sin bloquear, al cancelar un pedido Surtido. */
internal const val SUPPLIED_CANCEL_WARNING = "Almacén ya surtió este pedido."

/** RF-PED-03: confirmación antes de cancelar. [number] es el folio, p. ej. "#22". */
internal fun cancelConfirmationText(number: String): String =
    "¿Está seguro de que desea cancelar el pedido $number? Esta acción no se puede deshacer."

/** RF-PED-03: mensaje al cancelar. */
internal fun cancelledMessage(number: String): String = "Pedido $number cancelado."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderDetailScreen(
    order: Order,
    onNavigateBack: () -> Unit,
    /** El pedido se canceló (Estatus 5); se queda en el detalle y se refrescan las listas. */
    onCancelled: () -> Unit,
    onEdit: (OrderResponse) -> Unit = {},
    /** Abre Registrar entrega con la información más reciente del pedido. */
    onRegisterDelivery: (Order) -> Unit = {}
) {
    val repository = remember { OrderRepository() }
    val openAddress = rememberAddressLauncher()
    val openAssistant = rememberTelegramAssistantLauncher()
    var assistantError by remember(order.id) { mutableStateOf<String?>(null) }
    var mapError by remember(order.id) { mutableStateOf<String?>(null) }
    var showCancelDialog by remember { mutableStateOf(false) }
    // Motivo de la cancelación (RF-PED-03); se reinicia cada vez que se abre el diálogo.
    var cancelChoice by remember(showCancelDialog) { mutableStateOf<String?>(null) }
    var cancelDescription by remember(showCancelDialog) { mutableStateOf("") }
    var cancelTried by remember(showCancelDialog) { mutableStateOf(false) }
    var isCancelling by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    /** "Pedido #22 cancelado." al terminar la cancelación. */
    var cancelledNotice by remember { mutableStateOf<String?>(null) }
    var response by remember(order.id) { mutableStateOf(order.response) }
    var linkedClient by remember(order.id) { mutableStateOf<Client?>(null) }
    var linkedBranch by remember(order.id) { mutableStateOf<Branch?>(null) }
    var isLoading by remember(order.id) { mutableStateOf(false) }
    var loadError by remember(order.id) { mutableStateOf<String?>(null) }
    var reloadKey by remember(order.id) { mutableStateOf(0) }

    LaunchedEffect(order.id, reloadKey) {
        if (order.id <= 0) return@LaunchedEffect
        isLoading = true
        loadError = null
        val detailResult = repository.getOrder(order.id)
        val detail = detailResult.getOrNull() ?: response
        if (detailResult.isFailure) {
            loadError = "No se pudo actualizar la información del pedido."
        }
        if (detail == null) {
            isLoading = false
            return@LaunchedEffect
        }
        response = detail
        val delivery = OrderObservations.decode(detail.notes).delivery
        val clientId = detail.clientId ?: detail.client?.id
        val ownClient = ownClientForSession()
        val embeddedClient = detail.client?.takeIf { it.id == clientId && it.name.isNotBlank() }
            ?: order.response?.client?.takeIf { it.id == clientId && it.name.isNotBlank() }
            ?: ownClient?.takeIf { it.id == clientId }
        linkedClient = embeddedClient
        linkedBranch = null
        // Un cliente no consulta el catálogo de clientes; usa los datos de su sesión.
        if (ownClient == null && clientId != null &&
            (delivery?.clientName.isNullOrBlank() || delivery?.phone.isNullOrBlank()) &&
            (embeddedClient?.name.isNullOrBlank() || embeddedClient.phone.isBlank())
        ) {
            val clientsResult = repository.getClients()
            val client = clientsResult.getOrNull()?.firstOrNull { it.id == clientId }
            linkedClient = client ?: embeddedClient
            if (clientsResult.isFailure) {
                loadError = "No se pudieron cargar los datos del cliente."
            }
        }
        val branchId = detail.branchId
        if (branchId != null && (delivery?.address.isNullOrBlank() || delivery?.branchName.isNullOrBlank())) {
            val branch = linkedClient?.branches?.firstOrNull { it.id == branchId && it.clientId == clientId }
            linkedBranch = branch
            if (clientId != null && (branch?.address.isNullOrBlank() || branch?.name.isNullOrBlank())) {
                val branchesResult = repository.getBranches(clientId)
                linkedBranch = branchesResult.getOrNull()?.firstOrNull {
                    it.id == branchId && it.clientId == clientId
                } ?: branch
                if (branchesResult.isFailure) {
                    loadError = "No se pudieron cargar los datos de la sucursal."
                }
            }
        }
        isLoading = false
    }

    val summary = remember(order, response) { response?.let { toOrder(it) } ?: order }
    val observations = remember(response?.notes) { OrderObservations.decode(response?.notes) }
    val delivery = observations.delivery
    val clientName = delivery?.clientName?.takeIf { it.isNotBlank() }
        ?: linkedClient?.name?.takeIf { it.isNotBlank() }
        ?: summary.client
    val phone = delivery?.phone?.takeIf { it.isNotBlank() }
        ?: linkedClient?.phone?.takeIf { it.isNotBlank() } ?: linkedBranch?.phone
    val branchName = delivery?.branchName?.takeIf { it.isNotBlank() } ?: linkedBranch?.name
    val address = delivery?.address?.takeIf { it.isNotBlank() } ?: linkedBranch?.address
    val isPickup = delivery?.method == "Recolección"
    val deliveryMethod = when {
        isPickup -> "Recolección"
        response?.branchId != null -> "Entrega a sucursal"
        delivery?.method == "Dirección" -> "Envío a domicilio"
        else -> null
    }
    Scaffold(
        containerColor = Color(0xFFF1F8FA),
        topBar = {
            ScreenHeader(
                eyebrow = "DETALLE DEL PEDIDO",
                title = "Pedido ${order.number}",
                onBack = onNavigateBack
            ) {
                // Consulta el estado y las fechas guardadas en la API.
                HeaderIconAction(Icons.Outlined.Refresh, "Actualizar estado", enabled = !isLoading) { reloadKey++ }
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (isLoading) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Green) }
            }
            loadError?.let { message ->
                item {
                    Column {
                        Text(message, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                        TextButton(onClick = { reloadKey++ }, enabled = !isLoading) {
                            Text("Reintentar")
                        }
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = "Cliente:", color = Color(0xFF64748B), fontSize = 14.sp)
                            Text(
                                text = summary.status,
                                color = summary.statusColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .background(summary.statusColor.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        Text(text = clientName, color = Navy, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
                        OrderStatusProgress(response?.orderStatus)
                        Spacer(Modifier.height(14.dp))
                        val clientType = delivery?.clientType?.takeIf { it.isNotBlank() }
                            ?: if ((response?.clientId ?: response?.client?.id ?: 0) > 0) "Cliente registrado" else null
                        clientType?.let { Text(it, color = Gray, fontSize = 13.sp) }
                        Spacer(Modifier.height(8.dp))
                        OrderDetailField("Celular", phone)
                        Spacer(modifier = Modifier.height(16.dp))
                        HorizontalDivider(color = Color(0xFFF1F8FA))
                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(text = "Peso Total:", color = Color(0xFF64748B), fontSize = 12.sp)
                                Text(text = summary.totalKg, color = Color(0xFF143D58), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(text = "Monto Total:", color = Color(0xFF64748B), fontSize = 12.sp)
                                Text(text = summary.total, color = Color(0xFF0DB982), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (showCancelDialog) {
                    AlertDialog(
                        onDismissRequest = { if (!isCancelling) showCancelDialog = false },
                        title = { Text("Cancelar pedido") },
                        text = {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            ) {
                                if (response?.orderStatus == OrderStatus.Supplied) {
                                    // RF-PED-03: advierte sin bloquear.
                                    Text(SUPPLIED_CANCEL_WARNING, color = Color(0xFFB45309), fontWeight = FontWeight.SemiBold)
                                }
                                // RF-PED-03: motivo obligatorio; descripción obligatoria si es "Otro".
                                Text("Motivo de la cancelación", color = Navy, fontWeight = FontWeight.SemiBold)
                                Column(Modifier.selectableGroup()) {
                                    cancellationReasons.forEach { option ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .selectable(
                                                    selected = cancelChoice == option,
                                                    enabled = !isCancelling,
                                                    role = Role.RadioButton
                                                ) { cancelChoice = option }
                                                .padding(vertical = 2.dp)
                                        ) {
                                            RadioButton(selected = cancelChoice == option, onClick = null, enabled = !isCancelling)
                                            Spacer(Modifier.width(8.dp))
                                            Text(option)
                                        }
                                    }
                                }
                                val reasonError = cancellationReasonError(cancelChoice, cancelDescription)
                                if (cancelTried && reasonError == CANCEL_REASON_REQUIRED) {
                                    Text(reasonError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                                }
                                OutlinedTextField(
                                    value = cancelDescription,
                                    onValueChange = { cancelDescription = it.take(MAX_CANCEL_DESCRIPTION) },
                                    label = { Text(if (cancelChoice == "Otro") "Descripción" else "Descripción (opcional)") },
                                    isError = cancelTried && reasonError == CANCEL_DESCRIPTION_REQUIRED,
                                    supportingText = {
                                        Text(
                                            if (cancelTried && reasonError == CANCEL_DESCRIPTION_REQUIRED) reasonError
                                            else "${cancelDescription.length}/$MAX_CANCEL_DESCRIPTION"
                                        )
                                    },
                                    enabled = !isCancelling,
                                    minLines = 2,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(cancelConfirmationText(order.number))
                            }
                        },
                        confirmButton = {
                            TextButton(
                                enabled = !isCancelling && response != null,
                                onClick = {
                                    val current = response ?: return@TextButton
                                    cancelTried = true
                                    val reason = cancellationReason(cancelChoice, cancelDescription) ?: return@TextButton
                                    isCancelling = true
                                    scope.launch {
                                        repository.cancelOrder(current, reason).fold(
                                            onSuccess = { updated ->
                                                response = updated ?: current.copy(status = OrderStatus.Cancelled.code)
                                                showCancelDialog = false
                                                cancelledNotice = cancelledMessage(order.number)
                                                reloadKey++
                                                onCancelled()
                                            },
                                            onFailure = { showCancelDialog = false; error = it.message }
                                        )
                                        isCancelling = false
                                    }
                                }
                            ) { Text("Cancelar pedido", color = Color(0xFFB91C1C)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCancelDialog = false }, enabled = !isCancelling) { Text("Volver") }
                        }
                    )
                }
                error?.let {
                    AlertDialog(onDismissRequest = { error = null }, title = { Text("No se pudo cancelar") }, text = { Text(it) }, confirmButton = {
                        TextButton(onClick = { error = null }) { Text("Aceptar") }
                    })
                }
                cancelledNotice?.let {
                    AlertDialog(onDismissRequest = { cancelledNotice = null }, text = { Text(it) }, confirmButton = {
                        TextButton(onClick = { cancelledNotice = null }) { Text("Aceptar") }
                    })
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("ENTREGA Y OBSERVACIONES", color = Navy, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        OrderDetailField("Fecha de creación", formatOrderDate(response?.date))
                        OrderDetailField("Fecha de entrega", formatOrderDate(response?.deliveryDate), "Pendiente de entrega")
                        OrderDetailField("Método de pago", paymentMethodLabel(response?.paymentMethod))
                        response?.paymentReference?.takeIf { it.isNotBlank() }?.let {
                            OrderDetailField("Referencia de pago", it)
                        }
                        OrderDetailField("Método de entrega", deliveryMethod)
                        if (isPickup) {
                            OrderAddressField(PickupLocation.description, label = "Punto de recolección") {
                                mapError = null
                                if (!openAddress(PickupLocation.coordinates)) {
                                    mapError = "No se pudo abrir el punto de recolección. Revisa las aplicaciones de mapas o el navegador."
                                }
                            }
                        } else {
                            if (response?.branchId != null || !branchName.isNullOrBlank()) {
                                OrderDetailField("Sucursal", branchName)
                            }
                            OrderAddressField(address) { destination ->
                                mapError = null
                                if (!openAddress(destination)) {
                                    mapError = "No se pudo abrir la dirección. Revisa las aplicaciones de mapas o el navegador."
                                }
                            }
                        }
                        mapError?.let { message ->
                            Text(message, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                        }
                        delivery?.references?.takeIf { it.isNotBlank() }?.let {
                            OrderDetailField("Referencias", it)
                        }
                        OrderDetailField("Observaciones", observations.notes, "Sin observaciones")
                        if (sessionRol == UserRole.Client) {
                            OutlinedButton(
                                onClick = {
                                    assistantError = null
                                    if (!openAssistant()) assistantError = TelegramAssistant.openError
                                },
                                enabled = !isCancelling && (response?.id ?: order.id) > 0,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Navy)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Consultar estado en Telegram", fontWeight = FontWeight.Bold)
                            }
                            assistantError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "PRODUCTOS (${summary.products.size})",
                    color = Color(0xFF143D58),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            items(summary.products) { product ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = product.name, color = Color(0xFF143D58), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(6.dp))
                            Row {
                                Text(
                                    text = "Cant: ${product.quantity.toString().trimEnd('0').trimEnd('.')}",
                                    color = Color(0xFF64748B),
                                    fontSize = 12.sp
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Text(text = "Precio: $${product.price}", color = Color(0xFF64748B), fontSize = 12.sp)
                            }
                        }

                        Text(
                            text = "$${product.subtotal}",
                            color = Color(0xFF143D58),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // CU-12: historial del pedido (eventos que devuelve GET /api/pedidos/{id}).
            item { OrderHistorySection(response?.events.orEmpty(), loading = isLoading) }

            // Administrador: corrige asesor y repartidor de un pedido Entregado (sección 2.4).
            response?.takeIf { sessionRol.canAssignOrders && it.orderStatus == OrderStatus.Delivered }?.let { current ->
                item { OrderAssignmentSection(current, onAssigned = { response = it }) }
            }

            // Quien puede cobrar este pedido según su estado (CU-11): registra la entrega y el pago.
            if (response?.awaitsPaymentBy(sessionRol) == true) item {
                Button(
                    onClick = { onRegisterDelivery(summary.copy(client = clientName)) },
                    enabled = !isLoading && !isCancelling,
                    colors = ButtonDefaults.buttonColors(containerColor = Navy),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(
                        if (response?.orderStatus == OrderStatus.Delivered) "Registrar pago" else "Registrar entrega",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // El cliente solo consulta: no ve Editar ni Cancelar.
            if (sessionRol.canEditOrders || sessionRol.canCancelOrders) item {
                val editable = response?.takeIf { it.orderStatus?.isEditable == true }
                if (sessionRol.canEditOrders) {
                    if (editable != null) {
                        Button(
                            onClick = { onEdit(editable) },
                            enabled = !isLoading && !isCancelling,
                            colors = ButtonDefaults.buttonColors(containerColor = Navy),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text("Editar pedido", fontWeight = FontWeight.Bold) }
                    } else if (response != null) {
                        Text(
                            "Solo se pueden editar pedidos en estado PENDIENTE.",
                            color = Gray,
                            fontSize = 12.sp
                        )
                    }
                }
                val status = response?.orderStatus
                if (sessionRol.canCancelOrders && status != null) {
                    if (status.isCancellable) {
                        TextButton(
                            onClick = { showCancelDialog = true },
                            enabled = !isLoading && !isCancelling,
                            colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFB91C1C))
                        ) { Text("Cancelar pedido") }
                    } else if (status != OrderStatus.Cancelled) {
                        // RF-PED-03: En reparto o Entregado ya no se cancela; se explica en lugar del botón.
                        Text(
                            status.cancelBlockedMessage,
                            color = Gray,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderAddressField(address: String?, label: String = "Dirección de entrega", onOpenAddress: (String) -> Unit) {
    val destination = address?.trim().orEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(
                enabled = destination.isNotEmpty(),
                onClickLabel = "Abrir dirección en mapas",
                role = Role.Button,
                onClick = { onOpenAddress(destination) }
            )
            .padding(vertical = 4.dp)
    ) {
        Text(label, color = Gray, fontSize = 12.sp)
        if (destination.isEmpty()) {
            Text("Sin dato registrado", color = Navy, fontSize = 14.sp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = Color(0xFF168BC1))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(destination, color = Color(0xFF168BC1), fontSize = 14.sp)
                    Text("Abrir en mapas", color = Gray, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun OrderDetailField(label: String, value: String?, fallback: String = "Sin dato registrado") {
    Column {
        Text(label, color = Gray, fontSize = 12.sp)
        Text(value?.takeIf { it.isNotBlank() } ?: fallback, color = Navy, fontSize = 14.sp)
    }
}

