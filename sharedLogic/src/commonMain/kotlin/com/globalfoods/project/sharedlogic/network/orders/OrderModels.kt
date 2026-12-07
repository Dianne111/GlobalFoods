package com.globalfoods.project.sharedlogic.network.orders

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonNames

@Serializable
data class Client(
    @SerialName("Id") val id: Int,
    @SerialName("Nombre") val name: String,
    @SerialName("Telefono") private val phonePascal: String? = null,
    @SerialName("telefono") private val phoneLower: String? = null,
    @SerialName("Sucursales") private val branchesPascal: List<Branch> = emptyList(),
    @SerialName("sucursales") private val branchesLower: List<Branch> = emptyList(),
    @SerialName("SucursalesAppVentas") private val branchesTableName: List<Branch> = emptyList(),
    @SerialName("sucursalesAppVentas") private val branchesTableNameLower: List<Branch> = emptyList(),
    @SerialName("Sucursal") private val branchSingular: List<Branch> = emptyList()
) {
    val phone: String
        get() = phonePascal ?: phoneLower.orEmpty()

    val branches: List<Branch>
        get() = sequenceOf(
            branchesPascal,
            branchesLower,
            branchesTableName,
            branchesTableNameLower,
            branchSingular
        ).firstOrNull { it.isNotEmpty() }.orEmpty()
}

@Serializable
data class Branch(
    @SerialName("Id") val id: Int,
    @SerialName("IdCliente") val clientId: Int,
    @SerialName("NombreSucursal") val name: String,
    @SerialName("Direccion") val address: String = "",
    @SerialName("Telefono") val phone: String = "",
    @SerialName("Estatus") val status: Int = 1
)

/** Cuerpo de POST /api/sucursales-clientes y PUT /api/sucursales-clientes/{id} (mismo formato que la web). */
@Serializable
data class BranchRequest(
    @SerialName("idCliente") val clientId: Int,
    @SerialName("NombreSucursal") val name: String,
    @SerialName("Direccion") val address: String,
    @SerialName("Telefono") val phone: String,
    @SerialName("Estatus") val status: Int = 1
)

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class OrderRequest(
    @SerialName("IdCliente") val clientId: Int?,
    @SerialName("IdSucursal") val branchId: Int?,
    @SerialName("Fecha") val date: Int,
    @SerialName("TotalKG") val totalKg: Double,
    @SerialName("Total") val total: Double,
    @SerialName("Estatus") val status: Int,
    @SerialName("Observaciones") val notes: String? = null,
    @SerialName("lineas") val lines: List<OrderLineRequest>,
    @EncodeDefault @SerialName("MetodoPago") val paymentMethod: Int = 0,
    @EncodeDefault @SerialName("FechaEntrega") val deliveryDate: Int? = null,
    /** Bitácora de la API (RF-TEC-02): las peticiones de la app móvil van con origen "movil". */
    @EncodeDefault @SerialName("origen") val origin: String = "movil",
    /** Motivo del cambio para la bitácora (obligatorio al cancelar o al reportar entrega fallida). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("MotivoEvento") val eventReason: String? = null,
    /**
     * Asignación (solo el administrador; ver assignmentValue). Sin valor no se envía y la API conserva
     * la asignación; JsonNull la limpia. Por eso toRequest() nunca la copia del pedido.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("IdAsesor") val sellerId: JsonElement? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("IdRepartidor") val driverId: JsonElement? = null
)

/** Cambio de estado sin reenviar el pedido (por ahora, iniciar el reparto). */
@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class StatusChangeRequest(
    @SerialName("Estatus") val status: Int,
    @EncodeDefault @SerialName("origen") val origin: String = "movil"
)

/** Corrección de la asignación de un pedido Entregado (solo el administrador). */
@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class AssignmentRequest(
    @SerialName("IdAsesor") val sellerId: Int,
    /** JsonNull quita al repartidor. */
    @SerialName("IdRepartidor") val driverId: JsonElement,
    @EncodeDefault @SerialName("origen") val origin: String = "movil"
)

/** Valor de IdAsesor o IdRepartidor para un PUT del administrador: el Id elegido, o null para quitarlo. */
fun assignmentValue(id: Int?): JsonElement = id?.let(::JsonPrimitive) ?: JsonNull

/** Asesor de ventas o repartidor activo (GET /api/usuarios/asesores y /repartidores). */
@Serializable
data class StaffMember(
    @SerialName("Id") val id: Int,
    @SerialName("Nombre") val name: String = ""
)

@Serializable
data class SellersResponse(@SerialName("asesores") val sellers: List<StaffMember> = emptyList())

@Serializable
data class DriversResponse(@SerialName("repartidores") val drivers: List<StaffMember> = emptyList())

@Serializable
data class OrderLineRequest(
    @SerialName("CodigoProducto") val productCode: Int,
    @SerialName("Talla") val size: String,
    @SerialName("Cantidad") val quantity: Double,
    @SerialName("Precio") val price: Double,
    @SerialName("Subtotal") val subtotal: Double
)

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class OrderResponse(
    @SerialName("Id") val id: Int,
    @SerialName("IdCliente") val clientId: Int? = null,
    @SerialName("IdSucursal") val branchId: Int? = null,
    @SerialName("Fecha") val date: Int = 0,
    @SerialName("TotalKG") val totalKg: Double = 0.0,
    @SerialName("Total") val total: Double = 0.0,
    @SerialName("Estatus") val status: Int = 1,
    @SerialName("Observaciones") val notes: String? = null,
    @SerialName("lineas") val lines: List<OrderLineResponse> = emptyList(),
    @SerialName("Cliente") val client: Client? = null,
    @SerialName("MetodoPago") val paymentMethod: Int? = null,
    @SerialName("FechaEntrega") val deliveryDate: Int? = null,
    /** Referencia del pago con tarjeta o transferencia (PedidosAppVentasHdr.ReferenciasPago). */
    @SerialName("ReferenciasPago") val paymentReference: String? = null,
    /** Nombre de la sucursal de entrega (GET /api/pedidos/mios lo incluye aunque se haya dado de baja). */
    @SerialName("NombreSucursal") val branchName: String? = null,
    /**
     * Datos del cliente y de la entrega si la API los incluye en el pedido. El repartidor no puede consultar
     * clientes ni sucursales, así que los necesita aquí para RF-REP-01 (cliente, teléfono, dirección).
     */
    @JsonNames("ClienteNombre") @SerialName("NombreCliente") val clientName: String? = null,
    @JsonNames("ClienteTelefono") @SerialName("TelefonoCliente") val clientPhone: String? = null,
    @JsonNames("DireccionSucursal", "Direccion") @SerialName("DireccionEntrega") val deliveryAddress: String? = null,
    @JsonNames("ReferenciasSucursal") @SerialName("ReferenciasEntrega") val deliveryReferences: String? = null,
    /** Asesor de ventas y repartidor asignados (opcionales). */
    @SerialName("IdAsesor") val sellerId: Int? = null,
    @SerialName("IdRepartidor") val driverId: Int? = null,
    /** Historial del pedido (CU-12); solo viene en GET /api/pedidos/{id}. */
    @SerialName("eventos") val events: List<OrderEvent> = emptyList()
)

/** El mismo pedido, sin cambios, pero con Estatus Cancelado (para PUT /api/pedidos/{id}). */
fun cancellationRequest(order: OrderResponse, reason: String? = null): OrderRequest =
    order.toRequest().copy(status = OrderStatus.Cancelled.code, eventReason = reason)

fun OrderResponse.toRequest(): OrderRequest = OrderRequest(
    clientId = clientId ?: client?.id,
    branchId = branchId,
    date = date,
    totalKg = totalKg,
    total = total,
    status = status,
    notes = notes,
    lines = lines.map { OrderLineRequest(it.productCode, it.size, it.quantity, it.price, it.subtotal) },
    paymentMethod = paymentMethod ?: 0,
    deliveryDate = deliveryDate
)

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class OrderLineResponse(
    @SerialName("Id") val id: Int = 0,
    @JsonNames("codigoProducto") @SerialName("CodigoProducto") val productCode: Int = 0,
    @SerialName("Talla") val size: String = "",
    @SerialName("Cantidad") val quantity: Double = 0.0,
    @SerialName("Precio") val price: Double = 0.0,
    @SerialName("Subtotal") val subtotal: Double = 0.0
)
