package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.orders.DeliveryPayment
import com.globalfoods.project.sharedlogic.network.orders.DeliveryRegistration
import com.globalfoods.project.sharedlogic.network.orders.MAX_RECEIPT_BYTES
import com.globalfoods.project.sharedlogic.network.orders.OrderLineResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderRequest
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.PAYMENT_REFERENCE_REQUIRED_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.PaymentRecordRequest
import com.globalfoods.project.sharedlogic.network.orders.awaitsPaymentBy
import com.globalfoods.project.sharedlogic.network.orders.paymentReferenceError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeliveryRegistrationTest {
    private val inDelivery = OrderResponse(
        id = 25, clientId = 12, branchId = 3, date = 20261120, paymentMethod = 0, status = 3,
        totalKg = 5.0, total = 1250.0, notes = "A domicilio · Entrega 29/11/2026 · Dir: Calle 1",
        lines = listOf(OrderLineResponse(id = 40, productCode = 101, size = "26-30", quantity = 5.0, price = 250.0, subtotal = 1250.0))
    )
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    private val photo = byteArrayOf(-1, -40, -1, -32, 1, 2, 3)
    private val mixed = DeliveryPayment(cash = 500.0, card = 750.0)

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpClient(MockEngine(handler)) { install(ContentNegotiation) { json() } }

    /**
     * API simulada como la describe el equipo web: registrar el pago deja En reparto → Entregado,
     * acepta un Entregado sin pago (CU-11) y responde 409 si ya tenía pago.
     */
    private class FakeApi(var stored: OrderResponse) {
        val calls = mutableListOf<String>()
        var payment: PaymentRecordRequest? = null
        var failNextGetAfterPayment = false
    }

    private fun fakeClient(api: FakeApi) = client { request ->
        val path = request.url.encodedPath
        api.calls += "${request.method.value} $path"
        when {
            request.method == HttpMethod.Post && path == "/api/archivos" ->
                respond("""{"IdComprobante":17}""", HttpStatusCode.Created, jsonHeaders)
            request.method == HttpMethod.Post && path == "/api/pagos-pedidos-app" -> {
                if (api.payment != null) {
                    respond("""{"error":"El pedido ya tiene un pago registrado."}""", HttpStatusCode.Conflict, jsonHeaders)
                } else {
                    val record = Json.decodeFromString<PaymentRecordRequest>((request.body as TextContent).text)
                    api.payment = record
                    api.stored = api.stored.copy(
                        status = 4,
                        paymentMethod = record.type,
                        deliveryDate = api.stored.deliveryDate ?: record.date,
                        paymentReference = record.reference
                    )
                    respond("""{"Id":1}""", HttpStatusCode.Created, jsonHeaders)
                }
            }
            request.method == HttpMethod.Put -> {
                val body = Json.decodeFromString<OrderRequest>((request.body as TextContent).text)
                api.stored = api.stored.copy(notes = body.notes)
                respond("", HttpStatusCode.NoContent)
            }
            api.failNextGetAfterPayment && api.payment != null -> {
                api.failNextGetAfterPayment = false
                respond("", HttpStatusCode.InternalServerError)
            }
            else -> respond(Json.encodeToString(OrderResponse.serializer(), api.stored), headers = jsonHeaders)
        }
    }

    @Test
    fun uploadsThePhotoAsMultipartInTheArchivoField() = runBlocking {
        var body = ""
        var contentType: ContentType? = null
        val client = client { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/archivos", request.url.encodedPath)
            contentType = request.body.contentType
            body = request.body.toByteArray().decodeToString()
            respond("""{"IdComprobante":17}""", HttpStatusCode.Created, jsonHeaders)
        }
        try {
            assertEquals(17, OrderRepository(client).uploadReceipt(photo).getOrThrow())
            assertTrue(contentType?.match(ContentType.MultiPart.FormData) == true)
            assertTrue("name=archivo" in body || "name=\"archivo\"" in body)
            assertTrue("image/jpeg" in body)
        } finally { client.close() }
    }

    @Test
    fun aPhotoOverTwoMegabytesIsNotSent() = runBlocking {
        var requests = 0
        val client = client { requests++; respond("", HttpStatusCode.OK) }
        try {
            val result = OrderRepository(client).uploadReceipt(ByteArray(MAX_RECEIPT_BYTES + 1))
            assertTrue(result.isFailure)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun aMixedPaymentUploadsThePhotoAndThePaymentDeliversTheOrder() = runBlocking {
        val api = FakeApi(inDelivery)
        val client = fakeClient(api)
        try {
            val result = DeliveryRegistration(OrderRepository(client), 25)
                .submit(mixed, 20261129, notes = null, receipt = photo, reference = " VOUCHER-881 ")
                .getOrThrow()
            // La API ya deja el pedido Entregado al registrar el pago: no hace falta un PUT.
            assertEquals(listOf("POST /api/archivos", "POST /api/pagos-pedidos-app", "GET /api/pedidos/25"), api.calls)
            assertEquals(PaymentRecordRequest(25, 3, 500.0, 750.0, 20261129, 17, "VOUCHER-881"), api.payment)
            assertEquals(4, result.status)
            assertEquals(3, result.paymentMethod)
            assertEquals("VOUCHER-881", result.paymentReference)
        } finally { client.close() }
    }

    @Test
    fun thePaymentBodyUsesTheApiFieldNames() = runBlocking {
        var keys = emptySet<String>()
        val client = client { request ->
            keys = Json.parseToJsonElement((request.body as TextContent).text).jsonObject.keys
            respond("", HttpStatusCode.Created)
        }
        try {
            OrderRepository(client).registerPaymentRecord(PaymentRecordRequest(25, 1, 1250.0, 0.0, 20261129)).getOrThrow()
            assertEquals(setOf("IdPedido", "TipoPago", "MontoEfectivo", "MontoTarjeta", "FechaPago"), keys)
            OrderRepository(client).registerPaymentRecord(PaymentRecordRequest(25, 2, 0.0, 1250.0, 20261129, 17, "T-1")).getOrThrow()
            assertEquals(setOf("IdPedido", "TipoPago", "MontoEfectivo", "MontoTarjeta", "FechaPago", "IdComprobante", "ReferenciasPago"), keys)
        } finally { client.close() }
    }

    @Test
    fun aCardPaymentNeedsAReferenceAndCashDoesNot() = runBlocking {
        assertEquals(PAYMENT_REFERENCE_REQUIRED_MESSAGE, paymentReferenceError(mixed, "  "))
        assertEquals(PAYMENT_REFERENCE_REQUIRED_MESSAGE, paymentReferenceError(DeliveryPayment(0.0, 1250.0), ""))
        assertNull(paymentReferenceError(DeliveryPayment(1250.0, 0.0), ""))
        assertNull(paymentReferenceError(mixed, "VOUCHER-881"))

        val api = FakeApi(inDelivery)
        val client = fakeClient(api)
        try {
            val result = DeliveryRegistration(OrderRepository(client), 25)
                .submit(mixed, 20261129, notes = null, receipt = photo, reference = "")
            assertTrue(result.isFailure)
            assertTrue(api.calls.isEmpty())
        } finally { client.close() }
    }

    @Test
    fun withoutAPhotoNothingIsUploaded() = runBlocking {
        val api = FakeApi(inDelivery)
        val client = fakeClient(api)
        try {
            DeliveryRegistration(OrderRepository(client), 25)
                .submit(DeliveryPayment(cash = 1250.0, card = 0.0), 20261129, notes = null, receipt = null)
                .getOrThrow()
            assertFalse("POST /api/archivos" in api.calls)
            assertNull(api.payment?.receiptId)
            assertNull(api.payment?.reference)
            assertEquals(1, api.payment?.type)
        } finally { client.close() }
    }

    @Test
    fun retryingAfterAFailedConfirmationDoesNotRepeatThePhotoOrThePayment() = runBlocking {
        val api = FakeApi(inDelivery).apply { failNextGetAfterPayment = true }
        val client = fakeClient(api)
        try {
            val registration = DeliveryRegistration(OrderRepository(client), 25)
            val first = registration.submit(mixed, 20261129, notes = null, receipt = photo, reference = "V-1")
            assertTrue(first.isFailure)
            assertTrue(first.exceptionOrNull()?.message.orEmpty().startsWith("El pago ya quedó registrado"))

            registration.submit(mixed, 20261129, notes = null, receipt = photo, reference = "V-1").getOrThrow()
            assertEquals(1, api.calls.count { it == "POST /api/archivos" })
            assertEquals(1, api.calls.count { it == "POST /api/pagos-pedidos-app" })
            assertEquals(4, api.stored.status)
        } finally { client.close() }
    }

    @Test
    fun changedNotesAreSavedAfterThePayment() = runBlocking {
        val api = FakeApi(inDelivery)
        val client = fakeClient(api)
        try {
            DeliveryRegistration(OrderRepository(client), 25)
                .submit(DeliveryPayment(1250.0, 0.0), 20261129, notes = "Dejó propina", receipt = null)
                .getOrThrow()
            assertEquals("PUT /api/pedidos/25", api.calls[2])
            assertEquals("A domicilio · Entrega 29/11/2026 · Dir: Calle 1 · Dejó propina", api.stored.notes)
        } finally { client.close() }
    }

    @Test
    fun cu11RegistersThePaymentOfAnAlreadyDeliveredOrder() = runBlocking {
        val delivered = inDelivery.copy(status = 4, deliveryDate = 20261128)
        val api = FakeApi(delivered)
        val client = fakeClient(api)
        try {
            val result = DeliveryRegistration(OrderRepository(client), 25)
                .submit(DeliveryPayment(1250.0, 0.0), 20261129, notes = null, receipt = null)
                .getOrThrow()
            assertEquals(4, result.status)
            assertEquals(20261128, result.deliveryDate)
            assertEquals(listOf("POST /api/pagos-pedidos-app", "GET /api/pedidos/25"), api.calls)
        } finally { client.close() }
    }

    @Test
    fun aDuplicatedPaymentShowsTheApiMessage() = runBlocking {
        val api = FakeApi(inDelivery).apply { payment = PaymentRecordRequest(25, 1, 1250.0, 0.0, 20261128) }
        val client = fakeClient(api)
        try {
            val result = DeliveryRegistration(OrderRepository(client), 25)
                .submit(DeliveryPayment(1250.0, 0.0), 20261129, notes = null, receipt = null)
            // RF-VEN-01: texto exacto del pedido con cierre previo.
            assertEquals("El pedido #25 ya cuenta con cierre comercial.", result.exceptionOrNull()?.message)
        } finally { client.close() }
    }

    @Test
    fun whoCanRegisterThePayment() {
        val delivered = inDelivery.copy(status = 4)
        val pickupSupplied = inDelivery.copy(status = 2, branchId = null, notes = "Recolección en congeladora · Entrega 29/11/2026")
        // En reparto: el repartidor al entregar y la asesora (CU-11, RF-VEN-01).
        assertTrue(inDelivery.awaitsPaymentBy(UserRole.DeliveryDriver))
        assertTrue(inDelivery.awaitsPaymentBy(UserRole.Seller))
        assertFalse(inDelivery.awaitsPaymentBy(UserRole.Administrator))
        assertFalse(inDelivery.awaitsPaymentBy(UserRole.Client))
        // Surtido en recolección: la asesora cuando el cliente lo recoge.
        assertTrue(pickupSupplied.awaitsPaymentBy(UserRole.Seller))
        assertFalse(pickupSupplied.awaitsPaymentBy(UserRole.DeliveryDriver))
        assertFalse(inDelivery.copy(status = 2).awaitsPaymentBy(UserRole.Seller))
        // Entregado sin cierre: la asesora o el personal administrativo.
        assertTrue(delivered.awaitsPaymentBy(UserRole.Seller))
        assertTrue(delivered.awaitsPaymentBy(UserRole.Administrator))
        assertFalse(delivered.awaitsPaymentBy(UserRole.DeliveryDriver))
        // Con pago, pendiente o cancelado: nadie.
        assertFalse(delivered.copy(paymentMethod = 1).awaitsPaymentBy(UserRole.Seller))
        assertFalse(inDelivery.copy(paymentMethod = 3).awaitsPaymentBy(UserRole.DeliveryDriver))
        assertFalse(inDelivery.copy(status = 1).awaitsPaymentBy(UserRole.Seller))
        assertFalse(inDelivery.copy(status = 5).awaitsPaymentBy(UserRole.Seller))
    }
}
