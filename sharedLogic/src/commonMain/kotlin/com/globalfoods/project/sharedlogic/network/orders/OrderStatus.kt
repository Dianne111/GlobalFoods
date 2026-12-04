package com.globalfoods.project.sharedlogic.network.orders

import com.globalfoods.project.sharedlogic.network.auth.UserRole

/**
 * Estados de un pedido tal como los guarda la API en la columna Estatus.
 * Almacén gestiona las etapas previas; confirmar el pago en el móvil finaliza la entrega.
 */
enum class OrderStatus(val code: Int, val label: String) {
    Pending(1, "Pendiente"),
    Supplied(2, "Surtido"),
    InDelivery(3, "En reparto"),
    Delivered(4, "Entregado"),
    Cancelled(5, "Cancelado");

    /** Solo un pedido Pendiente puede modificarse (RN-13). */
    val isEditable: Boolean get() = this == Pending

    /** Solo se cancela antes de salir a reparto: Pendiente o Surtido (CU-07, RF-PED-03). */
    val isCancellable: Boolean get() = this == Pending || this == Supplied

    /**
     * Pedido en proceso: todavía no se entrega ni se cancela (Pendiente, Surtido o En reparto).
     * Mientras un cliente o una sucursal tenga alguno, no se puede dar de baja (CU-18, CU-22).
     */
    val isInProcess: Boolean get() = this == Pending || this == Supplied || this == InDelivery

    /** Mensaje de RF-PED-03 cuando el estado no permite cancelar. */
    val cancelBlockedMessage: String get() = "El pedido no puede cancelarse porque se encuentra $label."

    /** Solo desde reparto se puede confirmar el pago y finalizar la entrega. */
    val acceptsPayment: Boolean get() = this == InDelivery

    companion object {
        /** Etapas normales del pedido, en orden (Cancelado queda fuera del flujo). */
        val flow: List<OrderStatus> = listOf(Pending, Supplied, InDelivery, Delivered)

        fun fromCode(code: Int): OrderStatus? = entries.firstOrNull { it.code == code }
    }
}

val OrderResponse.orderStatus: OrderStatus?
    get() = OrderStatus.fromCode(status)

/**
 * Recolección en congeladora. Primero se usa la modalidad que la app y la web anotan en Observaciones
 * ("A domicilio" o "Recolección en congeladora"); solo si no viene, se decide por IdSucursal, porque
 * la lista de pedidos puede no incluirlo.
 */
val OrderResponse.isPickup: Boolean
    get() = when (OrderObservations.decode(notes).delivery?.method) {
        "Recolección" -> true
        "Dirección" -> false
        else -> (branchId ?: 0) <= 0
    }

/** Todavía no tiene cierre comercial: la API deja MetodoPago en 0 hasta registrar el pago. */
val OrderResponse.hasPayment: Boolean
    get() = (paymentMethod ?: 0) > 0

/**
 * Si [role] puede registrar el pago (cierre comercial, CU-11 y RF-VEN-01) de este pedido:
 *  - En reparto: el repartidor al entregarlo y la asesora; el pago lo deja Entregado.
 *  - Surtido en recolección: la asesora, cuando el cliente lo recoge.
 *  - Entregado sin cierre: la asesora o el personal administrativo; sigue Entregado.
 * La API rechaza con 409 un segundo pago.
 */
fun OrderResponse.awaitsPaymentBy(role: UserRole): Boolean = !hasPayment && when (orderStatus) {
    OrderStatus.InDelivery -> role == UserRole.DeliveryDriver || role == UserRole.Seller
    OrderStatus.Supplied -> role == UserRole.Seller && isPickup
    OrderStatus.Delivered -> role == UserRole.Seller || role == UserRole.Administrator
    else -> false
}

/** Pedido a domicilio Surtido que el repartidor puede tomar para reparto (RF-REP-01). */
val OrderResponse.isReadyForDelivery: Boolean
    get() = orderStatus == OrderStatus.Supplied && !isPickup

/** RF-REP-02: el pedido ya no estaba Surtido al iniciar el reparto. */
fun takenByOtherDriverMessage(id: Int): String = "El pedido #$id ya fue tomado por otro repartidor."

const val FAILED_DELIVERY_REASON_REQUIRED = "Seleccione el motivo por el que no se entregó."

/** Motivos de entrega no realizada (CU-10 A3, RF-REP-02). */
val failedDeliveryReasons = listOf("Cliente ausente", "Dirección incorrecta", "Cliente rechazó el pedido", "Otro")

/** Texto de MotivoEvento: el motivo elegido y, si es "Otro", la descripción. */
fun failedDeliveryReason(choice: String?, other: String): String? = when {
    choice == null -> null
    choice == "Otro" -> other.trim().takeIf { it.isNotEmpty() }?.let { "Otro: $it" }
    else -> choice
}

const val ASSIGNMENT_STATE_MESSAGE = "Solo se puede corregir el asesor o el repartidor de un pedido Entregado."

/**
 * Pedidos que ve el repartidor (RF-REP-01 y CU-12): los Surtidos a domicilio sin repartidor o asignados
 * a él, y los En reparto que tiene asignados. Sin su Id (la API no lo mandó en el login) no se filtra.
 */
fun OrderResponse.visibleToDriver(driverUserId: Int?): Boolean {
    val mine = driverUserId == null || driverId == null || driverId == driverUserId
    return when {
        isReadyForDelivery -> mine
        orderStatus == OrderStatus.InDelivery -> mine
        else -> false
    }
}

private val sellerRoles = setOf("asesor", "asesora", "asesorventas", "asesor de ventas", "vendedor", "empleado")
private val roleKeys = listOf("Rol", "rol", "TipoUsuario", "tipoUsuario", "Perfil", "perfil")
private val assignableJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

/** Lee la respuesta de GET /api/usuarios/asignables y deja solo los asesores de ventas. */
fun assignableSellers(body: kotlinx.serialization.json.JsonElement): List<StaffMember> {
    val items: List<kotlinx.serialization.json.JsonElement> = when (body) {
        is kotlinx.serialization.json.JsonArray -> body
        is kotlinx.serialization.json.JsonObject ->
            (body["asesores"] as? kotlinx.serialization.json.JsonArray)
                ?: (body["usuarios"] as? kotlinx.serialization.json.JsonArray)
                ?: body.values.filterIsInstance<kotlinx.serialization.json.JsonArray>().firstOrNull()
                ?: emptyList()
        else -> emptyList()
    }
    return items.mapNotNull { item ->
        val obj = item as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
        val role = roleKeys.firstNotNullOfOrNull { key ->
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.lowercase()
        }
        if (role != null && role !in sellerRoles) return@mapNotNull null
        runCatching { assignableJson.decodeFromJsonElement(StaffMember.serializer(), obj) }.getOrNull()
    }
}

/** Motivos de cancelación de RF-PED-03. */
val cancellationReasons = listOf(
    "El cliente desistió",
    "Producto no disponible",
    "Datos incorrectos",
    "Entrega no realizada",
    "Otro"
)

const val CANCEL_REASON_REQUIRED = "Seleccione el motivo de la cancelación."
const val CANCEL_DESCRIPTION_REQUIRED = "Describa el motivo de la cancelación."
const val MAX_CANCEL_DESCRIPTION = 250

/** Error a mostrar en el diálogo de cancelación, o null si el motivo está completo. */
fun cancellationReasonError(choice: String?, description: String): String? = when {
    choice == null -> CANCEL_REASON_REQUIRED
    choice == "Otro" && description.isBlank() -> CANCEL_DESCRIPTION_REQUIRED
    else -> null
}

/**
 * Texto de MotivoEvento: el motivo y, si se escribió, la descripción ("Otro: …" o
 * "Producto no disponible: …"). Null mientras falte algo obligatorio.
 */
fun cancellationReason(choice: String?, description: String): String? {
    if (cancellationReasonError(choice, description) != null) return null
    val detail = description.trim().take(MAX_CANCEL_DESCRIPTION)
    return if (detail.isEmpty()) choice else "$choice: $detail"
}
