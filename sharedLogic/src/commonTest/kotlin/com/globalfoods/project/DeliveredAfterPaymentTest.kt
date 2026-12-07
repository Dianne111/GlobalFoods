package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.orders.DeliveryPayment
import com.globalfoods.project.sharedlogic.network.orders.DeliveryRegistration
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class DeliveredAfterPaymentTest {
    @Test
    fun withoutNewNotesTheOrderIsNotQueriedAgainAfterThePayment() = runBlocking {
        // El repartidor puede no tener permiso de consultar el pedido (la API responde 404):
        // con el pago registrado basta, porque la API ya lo dejó Entregado.
        val calls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            calls += "${request.method.value} ${request.url.encodedPath}"
            if (request.url.encodedPath == "/api/pagos-pedidos-app") respond("""{"Id":1}""", HttpStatusCode.Created)
            else respond("", HttpStatusCode.NotFound)
        }) { install(ContentNegotiation) { json() } }
        try {
            val shown = OrderResponse(id = 19, status = 3, total = 268.0, paymentMethod = 0)
            val result = DeliveryRegistration(OrderRepository(client), 19)
                .submit(DeliveryPayment(268.0, 0.0), 20261204, notes = null, receipt = null, sellerId = 8, sellerRequired = true, current = shown)
                .getOrThrow()
            assertEquals(listOf("POST /api/pagos-pedidos-app"), calls)
            assertEquals(4, result.status)
            assertEquals(1, result.paymentMethod)
            assertEquals(20261204, result.deliveryDate)
            assertEquals(8, result.sellerId)
        } finally { client.close() }
    }
}
