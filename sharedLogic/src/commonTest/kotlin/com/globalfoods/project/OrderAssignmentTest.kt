package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.auth.LoginResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderLineResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.OrderRequest
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.StaffMember
import com.globalfoods.project.sharedlogic.network.orders.toRequest
import com.globalfoods.project.sharedlogic.network.orders.visibleToDriver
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrderAssignmentTest {
    private val order = OrderResponse(
        id = 40, clientId = 12, branchId = 3, date = 20261201, paymentMethod = 0, status = 1,
        totalKg = 2.0, total = 224.0, notes = "A domicilio · Entrega 05/12/2026 · Dir: Calle 1",
        lines = listOf(OrderLineResponse(id = 1, productCode = 101, size = "36-40", quantity = 2.0, price = 112.0, subtotal = 224.0)),
        sellerId = 8, driverId = 14
    )
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    private val json = Json { ignoreUnknownKeys = true }

    private fun encoded(request: OrderRequest): JsonObject =
        Json.parseToJsonElement(Json.encodeToString(OrderRequest.serializer(), request)).jsonObject

    @Test
    fun readsTheAssignmentFromTheApi() {
        val parsed = json.decodeFromString(OrderResponse.serializer(), """{"Id":40,"IdAsesor":8,"IdRepartidor":14}""")
        assertEquals(8, parsed.sellerId)
        assertEquals(14, parsed.driverId)
    }

    @Test
    fun otherRolesNeverSendTheAssignmentSoTheApiKeepsIt() {
        // toRequest() no copia la asignación: un PUT de la asesora o del repartidor no la toca.
        val keys = encoded(order.toRequest().copy(status = 3)).keys
        assertFalse("IdAsesor" in keys)
        assertFalse("IdRepartidor" in keys)
    }

    @Test
    fun theAdministratorCorrectsOnlyDeliveredOrders() = runBlocking {
        var stored = order.copy(status = 4)
        var sent: JsonObject? = null
        var puts = 0
        val client = HttpClient(MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                puts++
                sent = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                respond("", HttpStatusCode.NoContent)
            } else respond(Json.encodeToString(OrderResponse.serializer(), stored), headers = jsonHeaders)
        }) { install(ContentNegotiation) { json() } }
        try {
            val repository = OrderRepository(client)
            repository.assignOrder(40, sellerId = 9, driverId = null).getOrThrow()
            // Solo la asignación: no se reenvía el pedido Entregado.
            assertEquals(setOf("IdAsesor", "IdRepartidor", "origen"), sent!!.keys)
            assertEquals("9", sent!!.getValue("IdAsesor").jsonPrimitive.content)
            assertEquals(JsonNull, sent!!.getValue("IdRepartidor"))

            // Pendiente, Surtido o En reparto: se asigna al cerrarlo, no antes (sección 2.4).
            for (status in listOf(1, 2, 3)) {
                stored = order.copy(status = status)
                assertTrue(repository.assignOrder(40, 8, 14).isFailure)
            }
            assertEquals(1, puts)
        } finally { client.close() }
    }

    @Test
    fun readsTheStaffLists() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/usuarios/asesores" -> respond("""{"asesores":[{"Id":8,"Nombre":"Dianne Parroquin Diaz","Usuario":"DPARRO"}]}""", headers = jsonHeaders)
                else -> respond("""{"repartidores":[{"Id":14,"Nombre":"repartidor"}]}""", headers = jsonHeaders)
            }
        }) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
        try {
            val repository = OrderRepository(client)
            assertEquals(listOf(StaffMember(8, "Dianne Parroquin Diaz")), repository.getSellers().getOrThrow())
            assertEquals(listOf(StaffMember(14, "repartidor")), repository.getDrivers().getOrThrow())
        } finally { client.close() }
    }

    @Test
    fun theDriverSeesUnassignedOrHisOwnOrders() {
        val supplied = order.copy(status = 2, driverId = null)
        assertTrue(supplied.visibleToDriver(14))
        assertTrue(supplied.copy(driverId = 14).visibleToDriver(14))
        assertFalse(supplied.copy(driverId = 15).visibleToDriver(14))
        assertTrue(order.copy(status = 3, driverId = 14).visibleToDriver(14))
        assertFalse(order.copy(status = 3, driverId = 15).visibleToDriver(14))
        // Pendiente, entregado o recolección: nunca.
        assertFalse(order.copy(driverId = 14).visibleToDriver(14))
        assertFalse(order.copy(status = 4, driverId = 14).visibleToDriver(14))
        // Sin el Id del repartidor en el login no se filtra.
        assertTrue(order.copy(status = 3, driverId = 15).visibleToDriver(null))
    }

    @Test
    fun readsTheUserIdFromTheLogin() {
        assertEquals(14, json.decodeFromString(LoginResponse.serializer(), """{"accessToken":"t","nombre":"r","userId":14}""").userId)
    }
}
