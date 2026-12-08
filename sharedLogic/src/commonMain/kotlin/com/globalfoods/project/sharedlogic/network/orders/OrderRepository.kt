package com.globalfoods.project.sharedlogic.network.orders

import com.globalfoods.project.sharedlogic.network.core.ApiConflictException
import com.globalfoods.project.sharedlogic.network.core.ensureSuccess
import com.globalfoods.project.sharedlogic.network.core.ensureSuccessWithApiMessage
import com.globalfoods.project.sharedlogic.network.core.ensureWriteSuccess
import com.globalfoods.project.sharedlogic.network.core.globalFoodsClient
import com.globalfoods.project.sharedlogic.network.core.networkErrorMessage
import io.ktor.client.call.body
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.core.sessionToken
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class OrderRepository internal constructor(private val client: HttpClient) {
    constructor() : this(globalFoodsClient)
    private val baseUrl = "https://api.globalfoodsmexico.com/api"

    suspend fun getClients(): Result<List<Client>> = request {
        val response = client.get("$baseUrl/clientes/activos")
        ensureSuccess(response, "los clientes")
        response.body()
    }

    /**
     * Sucursales del cliente (CU-20). El administrador pide también las inactivas
     * (?incluirInactivas=1) para poder reactivarlas; al cliente y a la asesora la API solo les da las activas.
     */
    suspend fun getBranches(clientId: Int): Result<List<Branch>> = request {
        val response = client.get("$baseUrl/sucursales-clientes") {
            if (sessionRol != UserRole.Client && clientId > 0) {
                header("X-Id-Cliente", clientId.toString())
            }
            if (sessionRol == UserRole.Administrator) parameter("incluirInactivas", 1)
        }
        ensureSuccess(response, "las sucursales")
        response.body()
    }

    suspend fun createBranch(branch: BranchRequest): Result<Unit> = request {
        validate(branch)
        val response = client.post("$baseUrl/sucursales-clientes") {
            contentType(ContentType.Application.Json)
            setBody(branch)
        }
        if (!response.status.isSuccess()) error("No se pudo registrar la sucursal (HTTP ${response.status.value})")
    }

    suspend fun updateBranch(id: Int, branch: BranchRequest): Result<Unit> = request {
        validate(branch)
        val response = client.put("$baseUrl/sucursales-clientes/$id") {
            contentType(ContentType.Application.Json)
            setBody(branch)
        }
        if (!response.status.isSuccess()) error("No se pudo actualizar la sucursal (HTTP ${response.status.value})")
    }

    /**
     * Cambia el Estatus de la sucursal con PUT; se usa para reactivarla (Estatus 1, solo el administrador).
     * La baja va por [deactivateBranch] (DELETE, que en la API es baja lógica).
     * No revalida nombre ni dirección para poder dar de baja sucursales antiguas incompletas.
     * Si tiene pedidos pendientes, la API responde 409 y falla con [ApiConflictException].
     */
    suspend fun setBranchActive(branch: Branch, active: Boolean): Result<Unit> = request {
        require(branch.clientId > 0) { "La sucursal no tiene un cliente válido." }
        val payload = buildJsonObject {
            put("IdCliente", branch.clientId)
            put("idCliente", branch.clientId)
            put("NombreSucursal", branch.name)
            put("Direccion", branch.address)
            put("Telefono", branch.phone)
            put("Estatus", if (active) 1 else 0)
        }
        val response = client.put("$baseUrl/sucursales-clientes/${branch.id}") {
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        val action = if (active) "reactivar" else "dar de baja"
        ensureSuccessWithApiMessage(response, "No se pudo $action la sucursal")
    }

    /**
     * CU-22: baja lógica con DELETE /api/sucursales-clientes/{id} (la API la deja con Estatus 0 y responde
     * 200). Es la forma que acepta para el cliente, que no puede cambiar el Estatus con PUT.
     * 409 (PEDIDOS_EN_PROCESO) llega como [ApiConflictException].
     */
    suspend fun deactivateBranch(branch: Branch): Result<Unit> = request {
        val response = client.delete("$baseUrl/sucursales-clientes/${branch.id}")
        ensureSuccessWithApiMessage(response, "No se pudo dar de baja la sucursal")
    }

    private fun validate(branch: BranchRequest) {
        require(branch.clientId > 0) { "Tu usuario no está vinculado a un cliente." }
        require(branch.name.isNotBlank()) { "Escribe el nombre de la sucursal." }
        require(branch.address.isNotBlank()) { "Escribe la dirección de la sucursal." }
    }

    suspend fun getOrders(): Result<List<OrderResponse>> = request {
        // Determinamos si el usuario es cliente para usar su ruta exclusiva o la general
        val esCliente = sessionRol == UserRole.Client
        val endpoint = if (esCliente) "$baseUrl/pedidos/mios" else "$baseUrl/pedidos"

        val response = client.get(endpoint)
        ensureSuccess(response, "los pedidos")
        response.body()
    }

    suspend fun getOrder(id: Int): Result<OrderResponse> = request {
        val response = client.get("$baseUrl/pedidos/$id")
        ensureSuccess(response, "el pedido")
        response.body()
    }

    suspend fun createOrder(order: OrderRequest): Result<OrderResponse> = request {
        val initial = order.copy(paymentMethod = 0, deliveryDate = null)
        validate(initial)
        val response = client.post("$baseUrl/pedidos") {
            contentType(ContentType.Application.Json)
            setBody(initial)
        }
        ensureWriteSuccess(response, "el pedido")
        response.body<OrderResponse>().also {
            require(it.id > 0) { "La API no devolvió el Id del pedido creado" }
        }
    }

    /**
     * Reemplaza el pedido [id] (encabezado y líneas) con [order].
     * Devuelve el pedido actualizado si la API lo incluye en la respuesta; si no, null.
     */
    suspend fun updateOrder(id: Int, order: OrderRequest): Result<OrderResponse?> = request {
        require(id > 0) { "El pedido a editar no tiene un Id válido" }
        validate(order)
        val response = client.put("$baseUrl/pedidos/$id") {
            contentType(ContentType.Application.Json)
            setBody(order)
        }
        ensureWriteSuccess(response, "los cambios del pedido")
        try {
            response.body<OrderResponse>().takeIf { it.id == id }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * [notes] es el texto libre de Observaciones que escribió el vendedor al entregar; null lo deja igual.
     * Se conserva la modalidad, fecha y dirección que la app y la web guardan al inicio de Observaciones.
     */
    suspend fun registerPayment(
        id: Int,
        method: OrderPaymentMethod,
        date: Int,
        notes: String? = null
    ): Result<OrderResponse> = confirmDelivery(id, method.code, date, notes)

    /**
     * Deja el pedido Entregado con [paymentCode] en MetodoPago (1 Efectivo, 2 Tarjeta, 3 Mixto) y
     * FechaEntrega = [date]. Con [paymentRecorded] el pago ya se guardó en PagoPedidosApp: si la API
     * ya marcó el pedido como Entregado al registrarlo, se acepta tal como quedó.
     */
    internal suspend fun confirmDelivery(
        id: Int,
        paymentCode: Int,
        date: Int,
        notes: String? = null,
        paymentRecorded: Boolean = false
    ): Result<OrderResponse> = request {
        // Se consulta la versión más reciente antes de reenviar el encabezado y las líneas.
        val current = getOrder(id).getOrThrow()
        if (current.orderStatus == OrderStatus.Delivered) {
            // Reintento de una entrega ya guardada: no modifica el método ni ninguna fecha.
            require(paymentRecorded || (current.deliveryDate != null && current.paymentMethod == paymentCode)) {
                "El pedido ya está Entregado y su método de pago no se puede modificar. Actualiza el pedido."
            }
            val newNotes = notes?.let { OrderObservations.replaceNotes(current.notes, it) }
            if (newNotes == null || newNotes == current.notes.orEmpty()) {
                current
            } else {
                // Solo faltan las observaciones que escribió el vendedor al entregar.
                updateOrder(id, current.toRequest().copy(notes = newNotes)).getOrThrow()
                getOrder(id).getOrThrow()
            }
        } else {
            // Surtido en recolección: el cliente lo recoge y se cobra en ese momento (CU-11).
            val pickupPaid = paymentRecorded && current.orderStatus == OrderStatus.Supplied && current.isPickup
            val base = if (pickupPaid) {
                current.toRequest().copy(deliveryDate = date, paymentMethod = paymentCode, status = OrderStatus.Delivered.code)
            } else {
                paymentRequest(current, paymentCode, date)
            }
            val body = base.let { request ->
                if (notes == null) request else request.copy(notes = OrderObservations.replaceNotes(current.notes, notes))
            }
            updateOrder(id, body).getOrThrow()
            val confirmed = getOrder(id).getOrThrow()
            requireNotNull(confirmed.paymentMethod) {
                "La API aceptó la actualización, pero la consulta del pedido no devolvió MetodoPago para confirmarla."
            }
            requireNotNull(confirmed.deliveryDate) {
                "La API aceptó la actualización, pero la consulta del pedido no devolvió FechaEntrega para confirmarla."
            }
            require(confirmed.paymentMethod == paymentCode && confirmed.deliveryDate == date &&
                confirmed.date == current.date && confirmed.orderStatus == OrderStatus.Delivered) {
                "La API no confirmó el pago, FechaEntrega o el estado Entregado conservando la fecha de creación. Actualiza el pedido."
            }
            confirmed
        }
    }

    /**
     * Sube la foto del comprobante (JPEG de hasta 2 MiB) a POST /api/archivos como multipart/form-data
     * en el campo "archivo". Devuelve el IdComprobante para ligarlo al pago.
     */
    suspend fun uploadReceipt(jpeg: ByteArray): Result<Int> = request {
        require(jpeg.isNotEmpty()) { "La foto del comprobante está vacía. Tómala de nuevo." }
        require(jpeg.size <= MAX_RECEIPT_BYTES) { RECEIPT_TOO_LARGE_MESSAGE }
        val response = client.submitFormWithBinaryData(
            url = "$baseUrl/archivos",
            formData = formData {
                append("archivo", jpeg, Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"comprobante.jpg\"")
                })
            }
        )
        ensureWriteSuccess(response, "la foto del comprobante")
        response.body<ReceiptUploadResponse>().receiptId.also {
            require(it > 0) { "La API no devolvió el IdComprobante de la foto." }
        }
    }

    /** Guarda lo que se cobró en la tabla PagoPedidosApp (POST /api/pagos-pedidos-app). */
    suspend fun registerPaymentRecord(record: PaymentRecordRequest): Result<Unit> = request {
        require(record.orderId > 0) { "El pedido no tiene un Id válido." }
        require(record.type in 1..3) { "El tipo de pago no es válido." }
        require(record.card <= 0.0 || !record.reference.isNullOrBlank()) { PAYMENT_REFERENCE_REQUIRED_MESSAGE }
        val response = client.post("$baseUrl/pagos-pedidos-app") {
            contentType(ContentType.Application.Json)
            setBody(record)
        }
        // 409: el pedido ya tiene pago o cierre; se muestra el mensaje de la API.
        ensureSuccessWithApiMessage(response, "No se pudo registrar el pago")
    }

    /**
     * CU-10 pasos 4 a 6: el repartidor toma pedidos Surtidos a domicilio y los pasa a En reparto.
     * Basta con {"Estatus":3}: la API toma el userId del token y lo guarda en IdRepartidor si el pedido
     * no estaba asignado; si ya es de otro repartidor responde 409 (A2). Antes se consulta el pedido para
     * avisar igual si ya no está Surtido. Devuelve el resultado por pedido; uno que falla no detiene a los demás.
     */
    suspend fun startDelivery(ids: List<Int>): Map<Int, Result<Unit>> = ids.associateWith { id ->
        request {
            val current = getOrder(id).getOrThrow()
            if (current.orderStatus != OrderStatus.Supplied) throw ApiConflictException(takenByOtherDriverMessage(id))
            require(!current.isPickup) { "El pedido #$id es de recolección en congeladora." }
            val response = client.put("$baseUrl/pedidos/$id") {
                contentType(ContentType.Application.Json)
                setBody(StatusChangeRequest(status = OrderStatus.InDelivery.code))
            }
            if (response.status == HttpStatusCode.Conflict) throw ApiConflictException(takenByOtherDriverMessage(id))
            ensureSuccessWithApiMessage(response, "No se pudo iniciar el reparto del pedido #$id")
        }
    }

    /**
     * CU-10 A3: entrega no realizada. El pedido regresa a Surtido y el motivo queda en la bitácora
     * (MotivoEvento), para un nuevo reparto o para que la asesora lo cancele.
     */
    suspend fun reportFailedDelivery(id: Int, reason: String): Result<OrderResponse?> = request {
        require(reason.isNotBlank()) { FAILED_DELIVERY_REASON_REQUIRED }
        val current = getOrder(id).getOrThrow()
        require(current.orderStatus == OrderStatus.InDelivery) {
            "El pedido #$id ya no está En reparto. Actualiza la lista."
        }
        updateOrder(
            id,
            current.toRequest().copy(status = OrderStatus.Supplied.code, eventReason = reason.trim().take(300))
        ).getOrThrow()
    }

    /** Asesores de ventas activos para asignar a un pedido (requiere usuarios:read). */
    suspend fun getSellers(): Result<List<StaffMember>> = request {
        val response = client.get("$baseUrl/usuarios/asesores")
        ensureSuccess(response, "los asesores")
        response.body<SellersResponse>().sellers
    }

    /**
     * Asesores de ventas que puede elegir el repartidor al registrar la entrega (GET /api/usuarios/asignables).
     * Acepta {"asesores":[…]}, una lista simple o una lista con el rol de cada usuario (se dejan los asesores).
     */
    suspend fun getAssignableSellers(): Result<List<StaffMember>> = request {
        val response = client.get("$baseUrl/usuarios/asignables")
        ensureSuccess(response, "los asesores")
        assignableSellers(response.body())
    }

    /** Repartidores activos para asignar a un pedido (requiere usuarios:read). */
    suspend fun getDrivers(): Result<List<StaffMember>> = request {
        val response = client.get("$baseUrl/usuarios/repartidores")
        ensureSuccess(response, "los repartidores")
        response.body<DriversResponse>().drivers
    }

    /**
     * Sección 2.4: el asesor y el repartidor quedan registrados al cerrar el pedido; después solo el
     * administrador puede corregirlos, y solo en un pedido Entregado. El asesor es obligatorio; el
     * repartidor puede quedar vacío (null), por ejemplo en recolección. Se envían solo esos campos.
     */
    suspend fun assignOrder(id: Int, sellerId: Int, driverId: Int?): Result<OrderResponse> = request {
        val current = getOrder(id).getOrThrow()
        require(current.orderStatus == OrderStatus.Delivered) { ASSIGNMENT_STATE_MESSAGE }
        val response = client.put("$baseUrl/pedidos/$id") {
            contentType(ContentType.Application.Json)
            setBody(AssignmentRequest(sellerId = sellerId, driverId = assignmentValue(driverId)))
        }
        ensureSuccessWithApiMessage(response, "No fue posible guardar la asignación")
        getOrder(id).getOrThrow()
    }

    private fun validate(order: OrderRequest) {
        require(order.paymentMethod in 0..3) { "El método de pago no es válido." }
        require(order.date > 0) { "La fecha del pedido no es válida" }
        require(order.totalKg > 0.0) { "El total de kilos debe ser mayor que cero" }
        require(order.total > 0.0) { "El total del pedido debe ser mayor que cero" }
        require(order.lines.isNotEmpty()) { "El pedido debe contener al menos una línea" }
        require(order.lines.all { it.productCode > 0 }) {
            "El inventario no proporcionó un CodigoProducto válido"
        }
        require(order.lines.all { it.quantity > 0.0 && it.price >= 0.0 && it.subtotal >= 0.0 }) {
            "El pedido contiene una línea inválida"
        }
    }

    /**
     * Cancelación (baja lógica, CU-07 y RF-PED-03): reenvía el pedido tal como está con Estatus 5 y el
     * motivo en MotivoEvento, que la API guarda en la bitácora con usuario y fecha. No se usa DELETE
     * para conservar el pedido en el historial. [reason] sale de cancellationReason.
     */
    suspend fun cancelOrder(order: OrderResponse, reason: String): Result<OrderResponse?> {
        val status = OrderStatus.fromCode(order.status)
        if (status?.isCancellable != true) {
            return Result.failure(
                Exception(status?.cancelBlockedMessage ?: "El pedido no puede cancelarse (estado ${order.status}).")
            )
        }
        if (reason.isBlank()) return Result.failure(IllegalArgumentException(CANCEL_REASON_REQUIRED))
        return updateOrder(order.id, cancellationRequest(order, reason.trim()))
    }

    private suspend fun <T> request(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiConflictException) {
            Result.failure(e)
        } catch (e: Throwable) {
            Result.failure(Exception(networkErrorMessage(e) ?: e.message ?: "Error de comunicación con el servidor", e))
        }
}
