package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.orders.FAILED_DELIVERY_REASON_REQUIRED
import com.globalfoods.project.sharedlogic.network.orders.OrderLineResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderRequest
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.failedDeliveryReason
import com.globalfoods.project.sharedlogic.network.orders.isReadyForDelivery
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeliveryRouteTest {
    private val supplied = OrderResponse(
        id = 30, clientId = 12, branchId = 3, date = 20261201, paymentMethod = 0, status = 2,
        totalKg = 5.0, total = 1250.0, notes = "A domicilio · Entrega 04/12/2026 · Dir: Calle 1",
        lines = listOf(OrderLineResponse(id = 40, productCode = 101, size = "26-30", quantity = 5.0, price = 250.0, subtotal = 1250.0))
    )
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    /** API simulada con varios pedidos; guarda los cuerpos de los PUT. */
    private fun api(orders: MutableMap<Int, OrderResponse>, puts: MutableList<String>) =
        HttpClient(MockEngine { request ->
            val id = request.url.encodedPath.substringAfterLast('/').toInt()
            if (request.method == HttpMethod.Put) {
                val text = (request.body as TextContent).text
                puts += text
                val status = Json.parseToJsonElement(text).jsonObject.getValue("Estatus").jsonPrimitive.content.toInt()
                orders[id] = orders.getValue(id).copy(status = status)
                respond("", HttpStatusCode.NoContent)
            } else respond(Json.encodeToString(OrderResponse.serializer(), orders.getValue(id)), headers = jsonHeaders)
        }) { install(ContentNegotiation) { json() } }

    @Test
    fun onlySuppliedHomeDeliveriesCanBeTaken() {
        assertTrue(supplied.isReadyForDelivery)
        assertFalse(supplied.copy(status = 3).isReadyForDelivery)
        assertFalse(supplied.copy(branchId = null, notes = "Recolección en congeladora · Entrega 04/12/2026").isReadyForDelivery)
    }

    @Test
    fun startingDeliveryMovesSuppliedOrdersToOnRouteAndReportsTheTakenOnes() = runBlocking {
        val orders = mutableMapOf(30 to supplied, 31 to supplied.copy(id = 31, status = 3))
        val puts = mutableListOf<String>()
        val client = api(orders, puts)
        try {
            val results = OrderRepository(client).startDelivery(listOf(30, 31))
            assertTrue(results.getValue(30).isSuccess)
            assertEquals(3, orders.getValue(30).status)
            // El 31 ya estaba En reparto: otro repartidor lo tomó (CU-10 A2) y no se toca.
            assertEquals("El pedido #31 ya fue tomado por otro repartidor.", results.getValue(31).exceptionOrNull()?.message)
            assertEquals(1, puts.size)
            // Solo el estado (y el origen): la API asigna al repartidor con el userId del token.
            val sent = Json.parseToJsonElement(puts.single()).jsonObject
            assertEquals(setOf("Estatus", "origen"), sent.keys)
            assertEquals("3", sent.getValue("Estatus").jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun aConflictMeansAnotherDriverTookTheOrder() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            if (request.method == HttpMethod.Put) respond("""{"error":"Pedido asignado a otro repartidor"}""", HttpStatusCode.Conflict, jsonHeaders)
            else respond(Json.encodeToString(OrderResponse.serializer(), supplied), headers = jsonHeaders)
        }) { install(ContentNegotiation) { json() } }
        try {
            val result = OrderRepository(client).startDelivery(listOf(30)).getValue(30)
            assertEquals("El pedido #30 ya fue tomado por otro repartidor.", result.exceptionOrNull()?.message)
        } finally { client.close() }
    }

    @Test
    fun aFailedDeliveryReturnsTheOrderToSuppliedWithTheReason() = runBlocking {
        val orders = mutableMapOf(30 to supplied.copy(status = 3))
        val puts = mutableListOf<String>()
        val client = api(orders, puts)
        try {
            OrderRepository(client).reportFailedDelivery(30, "Cliente ausente").getOrThrow()
            assertEquals(2, orders.getValue(30).status)
            val sent = Json.parseToJsonElement(puts.single()).jsonObject
            assertEquals("Cliente ausente", sent.getValue("MotivoEvento").jsonPrimitive.content)
            assertEquals("movil", sent.getValue("origen").jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun aFailedDeliveryNeedsAReasonAndAnOrderOnRoute() = runBlocking {
        val orders = mutableMapOf(30 to supplied)
        val puts = mutableListOf<String>()
        val client = api(orders, puts)
        try {
            val repository = OrderRepository(client)
            assertEquals(FAILED_DELIVERY_REASON_REQUIRED, repository.reportFailedDelivery(30, " ").exceptionOrNull()?.message)
            assertTrue(repository.reportFailedDelivery(30, "Cliente ausente").isFailure)
            assertTrue(puts.isEmpty())
        } finally { client.close() }
    }

    @Test
    fun theReasonOtherNeedsADescription() {
        assertNull(failedDeliveryReason(null, ""))
        assertEquals("Dirección incorrecta", failedDeliveryReason("Dirección incorrecta", ""))
        assertNull(failedDeliveryReason("Otro", "  "))
        assertEquals("Otro: Perro bravo en la entrada", failedDeliveryReason("Otro", " Perro bravo en la entrada "))
    }
}
