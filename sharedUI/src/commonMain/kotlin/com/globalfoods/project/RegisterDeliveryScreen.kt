package com.globalfoods.project

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.globalfoods.project.sharedlogic.network.orders.DeliveryPayment
import com.globalfoods.project.sharedlogic.network.orders.DeliveryRegistration
import com.globalfoods.project.sharedlogic.network.orders.OrderObservations
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import com.globalfoods.project.sharedlogic.network.orders.amountInput
import com.globalfoods.project.sharedlogic.network.orders.orderStatus
import com.globalfoods.project.sharedlogic.network.orders.parseAmount
import com.globalfoods.project.sharedlogic.network.orders.paymentReferenceError
import com.globalfoods.project.sharedlogic.network.orders.checkDeliveryPayment
import com.globalfoods.project.sharedlogic.network.orders.remainingForCard
import com.globalfoods.project.sharedlogic.network.orders.sanitizeAmountInput
import androidx.compose.runtime.LaunchedEffect
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import com.globalfoods.project.sharedlogic.network.orders.SELLER_REQUIRED_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.StaffMember
import com.globalfoods.project.sharedlogic.network.orders.paymentSellerId
import com.globalfoods.project.sharedlogic.network.core.sessionUserId
import com.globalfoods.project.sharedlogic.network.orders.mustChooseSeller
import androidx.compose.runtime.collectAsState
import com.globalfoods.project.sharedlogic.network.core.NetworkStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Registrar entrega (vendedor/administrador), según la maqueta de la etapa 2. Por ahora es solo la
 * entrega completa: se cobra el total en efectivo, con tarjeta o en ambos (pago mixto), con la foto
 * del comprobante. Se sube la foto, se guarda el pago en PagoPedidosApp y el pedido queda Entregado
 * (ver DeliveryRegistration). La entrega parcial se agrega cuando la API defina cómo guardarla.
 */

private val DangerRed = Color(0xFFB91C1C)

@Composable
internal fun RegisterDeliveryScreen(
    order: Order,
    onBack: () -> Unit,
    onDelivered: (OrderResponse) -> Unit
) {
    val response = order.response
    val total = response?.total ?: 0.0
    val repository = remember { OrderRepository() }
    val online by NetworkStatus.online.collectAsState()
    // Recuerda si ya se subió la foto y se guardó el pago, para no duplicarlos al reintentar.
    val registration = remember(order.id) { DeliveryRegistration(repository, order.id) }
    var paymentLocked by remember(order.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Se propone cobrar todo en efectivo; al cambiarlo, el resto pasa solo a tarjeta.
    var cash by remember(order.id) { mutableStateOf(amountInput(total)) }
    var card by remember(order.id) { mutableStateOf(amountInput(0.0)) }
    var triedToSave by remember(order.id) { mutableStateOf(false) }
    var saving by remember(order.id) { mutableStateOf(false) }
    var saveError by remember(order.id) { mutableStateOf<String?>(null) }
    // Foto del comprobante en JPEG (opcional); se sube a la API al registrar la entrega.
    var receipt by remember(order.id) { mutableStateOf<ByteArray?>(null) }
    var receiptError by remember(order.id) { mutableStateOf<String?>(null) }
    // Solo el texto libre de Observaciones; la modalidad y la dirección que van antes no se tocan.
    val originalNotes = remember(order.id) { OrderObservations.decode(response?.notes).notes }
    var notes by remember(order.id) { mutableStateOf(originalNotes.take(MAX_ORDER_NOTES)) }
    // Referencia de la tarjeta o transferencia: la API la exige si MontoTarjeta > 0.
    var reference by remember(order.id) { mutableStateOf("") }
    var confirmingDelivery by remember(order.id) { mutableStateOf<DeliveryPayment?>(null) }
    // Si no cierra la asesora (repartidor o administrador), se elige el asesor de ventas (sección 2.4).
    val sellerRequired = mustChooseSeller(sessionRol)
    var sellerId by remember(order.id) { mutableStateOf(response?.sellerId) }
    var sellers by remember { mutableStateOf<List<StaffMember>>(emptyList()) }
    var sellersError by remember { mutableStateOf<String?>(null) }
    var sellersKey by remember { mutableStateOf(0) }
    LaunchedEffect(sellersKey) {
        if (!sellerRequired) return@LaunchedEffect
        sellersError = null
        repository.getAssignableSellers().fold(
            onSuccess = { sellers = it },
            onFailure = { sellersError = "No fue posible cargar los asesores. ${it.message.orEmpty()}".trim() }
        )
    }
    // CU-11: pedido ya Entregado sin pago; solo se registra el cobro y sigue Entregado.
    val alreadyDelivered = response?.orderStatus == OrderStatus.Delivered
    val photoPicker = rememberReceiptPhotoPicker(
        onPhoto = { receipt = it; receiptError = null },
        onError = { receiptError = it }
    )

    val check = checkDeliveryPayment(total, cash, card)
    val type = check.payment?.type
    val referenceError = paymentReferenceError(check.payment, reference)
    // Con el pago ya guardado, los montos y la foto ya no se pueden cambiar.
    val editable = !saving && !paymentLocked

    PlatformBackHandler(enabled = !saving) { onBack() }

    Scaffold(
        containerColor = Background,
        topBar = {
            ScreenHeader(
                eyebrow = if (alreadyDelivered) "REGISTRAR PAGO" else "REGISTRAR ENTREGA",
                title = "Pedido ${order.number}",
                onBack = { if (!saving) onBack() }
            )
        }
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val sectionModifier = Modifier.fillMaxWidth().widthIn(max = 520.dp)

            DeliverySection(sectionModifier) {
                Text("Cliente", color = Gray, fontSize = 13.sp)
                Text(order.client, color = Navy, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (order.destination.isNotBlank()) {
                    Text("Entrega en: ${order.destination}", color = Gray, fontSize = 13.sp)
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = Background)
                Spacer(Modifier.height(12.dp))
                order.products.forEach { product ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(product.name, color = Navy, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text("${formatOrderKg(product.quantity)} kg", color = Gray, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Total a cobrar", color = Navy, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(formatMoney(total), color = Navy, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (sellerRequired) {
                DeliverySection(sectionModifier) {
                    Text("Asesor de ventas", color = Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Asesor al que pertenece la venta de este pedido.", color = Gray, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    StaffDropdown(
                        label = "Asesor de ventas",
                        selectedId = sellerId,
                        staff = sellers,
                        enabled = editable,
                        allowNone = false,
                        error = SELLER_REQUIRED_MESSAGE.takeIf { triedToSave && sellerId == null }
                    ) { sellerId = it; saveError = null }
                    sellersError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        TextButton(onClick = { sellersKey++ }) { Text("Reintentar") }
                    }
                }
            }

            DeliverySection(sectionModifier) {
                Text("¿Cómo pagó el cliente?", color = Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Escribe lo que recibiste en efectivo; lo que falte se pasa solo a transferencia.",
                    color = Gray,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                AmountField(
                    label = "Efectivo",
                    icon = Icons.Outlined.Payments,
                    value = cash,
                    enabled = editable,
                    onValueChange = { text ->
                        cash = sanitizeAmountInput(text)
                        card = remainingForCard(total, cash)
                        saveError = null
                    }
                )
                Spacer(Modifier.height(10.dp))
                AmountField(
                    label = "Transferencia",
                    icon = Icons.Outlined.CreditCard,
                    value = card,
                    enabled = editable,
                    onValueChange = { text ->
                        card = sanitizeAmountInput(text)
                        saveError = null
                    }
                )
                Spacer(Modifier.height(12.dp))
                when {
                    check.error != null && (triedToSave || cash.isNotEmpty() || card.isNotEmpty()) ->
                        StatusLine(Icons.Outlined.ErrorOutline, check.error!!, DangerRed)
                    type != null -> StatusLine(Icons.Outlined.CheckCircle, "Cuadra con el total · Pago: ${type.label}", Green)
                }
                // Solo cuando parte del pago es con tarjeta o transferencia.
                if ((check.payment?.card ?: parseAmount(card) ?: 0.0) > 0.0) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = reference,
                        onValueChange = { reference = it; saveError = null },
                        label = { Text("Referencia de la transferencia") },
                        placeholder = { Text("Folio o número de la transferencia") },
                        isError = referenceError != null && triedToSave,
                        supportingText = (referenceError?.takeIf { triedToSave })?.let { { Text(it) } },
                        singleLine = true,
                        enabled = editable,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            DeliverySection(sectionModifier) {
                Text("Comprobante de entrega", color = Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Foto del recibo firmado por el cliente.", color = Gray, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                val photo = receipt
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (photo != null) {
                        ReceiptPhotoPreview(
                            jpeg = photo,
                            modifier = Modifier.size(96.dp).clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = photoPicker::takePhoto, enabled = editable) {
                                Text("Tomar otra", color = Navy)
                            }
                            TextButton(onClick = { receipt = null }, enabled = editable) {
                                Text("Quitar", color = DangerRed)
                            }
                        }
                    } else {
                        PhotoButton("Tomar foto", Icons.Outlined.PhotoCamera, editable, photoPicker::takePhoto)
                        Spacer(Modifier.width(10.dp))
                        PhotoButton("Galería", Icons.Outlined.PhotoLibrary, editable, photoPicker::pickFromGallery)
                    }
                }
                receiptError?.let {
                    Spacer(Modifier.height(8.dp))
                    StatusLine(Icons.Outlined.ErrorOutline, it, DangerRed)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Opcional. Se envía junto con el pago al registrar la entrega.",
                    color = Gray,
                    fontSize = 12.sp
                )
            }

            DeliverySection(sectionModifier) {
                Text("Observaciones (opcional)", color = Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Agrega o corrige las indicaciones del pedido.", color = Gray, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(MAX_ORDER_NOTES) },
                    placeholder = { Text("Indicaciones para almacén o reparto (máximo $MAX_ORDER_NOTES caracteres)") },
                    supportingText = {
                        Text("${notes.length}/$MAX_ORDER_NOTES", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
                    },
                    minLines = 3,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Text(
                if (alreadyDelivered) "Al confirmar se registrará el pago del pedido entregado. El pago ya no podrá cambiarse."
                else "Al confirmar, el pedido quedará Entregado con la fecha de hoy. El pago ya no podrá cambiarse.",
                color = Gray,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = sectionModifier
            )
            saveError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 14.sp, modifier = sectionModifier)
            }
            val submit: (DeliveryPayment) -> Unit = { payment ->
                    saving = true
                    saveError = null
                    val date = currentPaymentDate()
                    scope.launch {
                        try {
                            // Hasta cinco peticiones: foto, pago, consulta, cambio de estado y confirmación.
                            val result = withTimeoutOrNull(60_000L) {
                                // Solo se reescriben las observaciones si el vendedor las cambió.
                                val changedNotes = notes.trim().takeIf { it != originalNotes.trim() }
                                registration.submit(
                                    payment, date, changedNotes, receipt, reference,
                                    // El asesor que registra va en automático; el repartidor manda el elegido.
                                    sellerId = paymentSellerId(sessionRol, sessionUserId, sellerId),
                                    sellerRequired = sellerRequired,
                                    current = response
                                )
                            } ?: Result.failure(IllegalStateException(
                                "Se agotó el tiempo para confirmar el guardado. Actualiza el pedido antes de reintentar."
                            ))
                            result.fold(
                                onSuccess = onDelivered,
                                onFailure = { saveError = it.message ?: "No se pudo registrar la entrega." }
                            )
                        } finally {
                            paymentLocked = registration.savedPayment != null
                            saving = false
                        }
                    }
            }
            confirmingDelivery?.let { payment ->
                AlertDialog(
                    onDismissRequest = { confirmingDelivery = null },
                    title = { Text("Confirmar entrega", color = Navy, fontWeight = FontWeight.Bold) },
                    // RF-REP-02: se pide confirmar antes de registrar la entrega.
                    text = { Text("¿Confirma que el pedido ${order.number.removePrefix("#")} fue entregado?") },
                    confirmButton = {
                        Button(
                            onClick = { confirmingDelivery = null; submit(payment) },
                            colors = ButtonDefaults.buttonColors(containerColor = Navy)
                        ) { Text("Sí, fue entregado") }
                    },
                    dismissButton = { TextButton(onClick = { confirmingDelivery = null }) { Text("Cancelar", color = Gray) } }
                )
            }
            Button(
                onClick = {
                    triedToSave = true
                    val payment = check.payment ?: return@Button
                    if (referenceError != null && !paymentLocked) return@Button
                    if (sellerRequired && sellerId == null && !paymentLocked) return@Button
                    // Al entregar (En reparto o recolección) se confirma; un cierre de pedido ya Entregado no.
                    if (!alreadyDelivered && !paymentLocked) confirmingDelivery = payment else submit(payment)
                },
                // RNF-DIS-01: sin conexión no se registran operaciones.
                enabled = !saving && response != null && online,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Navy, contentColor = Color.White),
                modifier = sectionModifier.height(52.dp)
            ) {
                Text(
                    when {
                        saving -> "Guardando…"
                        paymentLocked -> "Reintentar"
                        alreadyDelivered -> "Registrar pago"
                        else -> "Registrar entrega"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DeliverySection(modifier: Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun AmountField(
    label: String,
    icon: ImageVector,
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = Navy) },
        prefix = { Text("$ ") },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun PhotoButton(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Gray.copy(alpha = 0.5f)),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = Navy, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, color = Navy, fontSize = 13.sp)
        }
    }
}

@Composable
private fun StatusLine(icon: ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 13.sp)
    }
}
