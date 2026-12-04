package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.orders.CANCEL_DESCRIPTION_REQUIRED
import com.globalfoods.project.sharedlogic.network.orders.CANCEL_REASON_REQUIRED
import com.globalfoods.project.sharedlogic.network.orders.OrderLineResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.cancellationReason
import com.globalfoods.project.sharedlogic.network.orders.cancellationReasonError
import com.globalfoods.project.sharedlogic.network.orders.cancellationReasons
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CancellationReasonTest {
    private val order = OrderResponse(
        id = 22, clientId = 12, branchId = 3, date = 20261201, paymentMethod = 0, status = 1,
        totalKg = 2.0, total = 224.0,
        lines = listOf(OrderLineResponse(id = 1, productCode = 101, size = "36-40", quantity = 2.0, price = 112.0, subtotal = 224.0))
    )

    @Test
    fun theReasonsAreTheOnesOfTheDocument() {
        assertEquals(
            listOf("El cliente desistió", "Producto no disponible", "Datos incorrectos", "Entrega no realizada", "Otro"),
            cancellationReasons
        )
    }

    @Test
    fun aReasonIsRequiredAndOtherNeedsADescription() {
        assertEquals(CANCEL_REASON_REQUIRED, cancellationReasonError(null, ""))
        assertEquals(CANCEL_DESCRIPTION_REQUIRED, cancellationReasonError("Otro", "   "))
        assertNull(cancellationReasonError("Datos incorrectos", ""))
        assertNull(cancellationReason(null, "algo"))
        assertNull(cancellationReason("Otro", ""))
    }

    @Test
    fun theReasonIncludesTheDescriptionWhenThereIsOne() {
        assertEquals("El cliente desistió", cancellationReason("El cliente desistió", "  "))
        assertEquals("Producto no disponible: Sin 26-30 esta semana", cancellationReason("Producto no disponible", " Sin 26-30 esta semana "))
        assertEquals("Otro: Pedido duplicado", cancellationReason("Otro", "Pedido duplicado"))
        // La descripción se corta a 250 caracteres: con el motivo no pasa de los 300 de MotivoEvento.
        assertTrue(cancellationReason("Otro", "x".repeat(400))!!.length <= 300)
    }

    @Test
    fun cancellingSendsStatus5WithTheReasonAsMotivoEvento() = runBlocking {
        var sent = ""
        val client = HttpClient(MockEngine { request ->
            sent = (request.body as TextContent).text
            respond("", HttpStatusCode.NoContent)
        }) { install(ContentNegotiation) { json() } }
        try {
            OrderRepository(client).cancelOrder(order, "Otro: Pedido duplicado").getOrThrow()
            val body = Json.parseToJsonElement(sent).jsonObject
            assertEquals("5", body.getValue("Estatus").jsonPrimitive.content)
            assertEquals("Otro: Pedido duplicado", body.getValue("MotivoEvento").jsonPrimitive.content)
            assertTrue(OrderRepository(client).cancelOrder(order, " ").isFailure)
        } finally { client.close() }
    }
}
