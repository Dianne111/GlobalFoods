package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.orders.DeliveryPayment
import com.globalfoods.project.sharedlogic.network.orders.DeliveryRegistration
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.PaymentRecordRequest
import com.globalfoods.project.sharedlogic.network.orders.SELLER_REQUIRED_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.StaffMember
import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.orders.assignableSellers
import com.globalfoods.project.sharedlogic.network.orders.mustChooseSeller
import com.globalfoods.project.sharedlogic.network.orders.paymentSellerId
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AssignableSellersTest {
    private val dianne = StaffMember(8, "Dianne Parroquin Diaz")

    @Test
    fun readsTheSellersInAnyOfTheExpectedShapes() {
        assertEquals(listOf(dianne), assignableSellers(Json.parseToJsonElement(
            """{"asesores":[{"Id":8,"Nombre":"Dianne Parroquin Diaz"}],"repartidores":[{"Id":14,"Nombre":"repartidor"}]}""")))
        assertEquals(listOf(dianne), assignableSellers(Json.parseToJsonElement(
            """[{"Id":8,"Nombre":"Dianne Parroquin Diaz","Rol":"Empleado"},{"Id":14,"Nombre":"repartidor","Rol":"Repartidor"}]""")))
        assertEquals(listOf(dianne), assignableSellers(Json.parseToJsonElement(
            """{"usuarios":[{"Id":8,"Nombre":"Dianne Parroquin Diaz","TipoUsuario":"Vendedor"},{"Id":3,"Nombre":"Daniel","TipoUsuario":"Administrador"}]}""")))
    }

    @Test
    fun theDriverMustSendTheSeller() = runBlocking {
        var requests = 0
        val client = HttpClient(MockEngine { requests++; respond("", HttpStatusCode.Created) }) { install(ContentNegotiation) { json() } }
        try {
            val result = DeliveryRegistration(OrderRepository(client), 25)
                .submit(DeliveryPayment(1250.0, 0.0), 20261204, null, null, sellerId = null, sellerRequired = true)
            assertEquals(SELLER_REQUIRED_MESSAGE, result.exceptionOrNull()?.message)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun theLoggedSellerIsTheSellerOfThePaymentAutomatically() {
        // Asesor de ventas (Empleado o Vendedor): su propio userId, aunque no elija nada.
        assertEquals(8, paymentSellerId(UserRole.Seller, userId = 8, selectedSellerId = null))
        assertEquals(8, paymentSellerId(UserRole.Seller, userId = 8, selectedSellerId = 9))
        // Repartidor o administrador: el asesor que eligieron (sección 2.4).
        assertEquals(9, paymentSellerId(UserRole.DeliveryDriver, userId = 14, selectedSellerId = 9))
        assertEquals(9, paymentSellerId(UserRole.Administrator, userId = 3, selectedSellerId = 9))
        assertTrue(mustChooseSeller(UserRole.DeliveryDriver) && mustChooseSeller(UserRole.Administrator))
        assertFalse(mustChooseSeller(UserRole.Seller))
    }

    @Test
    fun idAsesorGoesInThePaymentOnlyWhenThereIsOne() {
        val keys = { r: PaymentRecordRequest -> Json.parseToJsonElement(Json.encodeToString(PaymentRecordRequest.serializer(), r)).jsonObject.keys }
        assertTrue("IdAsesor" in keys(PaymentRecordRequest(25, 1, 1250.0, 0.0, 20261204, sellerId = 8)))
        assertTrue("IdAsesor" !in keys(PaymentRecordRequest(25, 1, 1250.0, 0.0, 20261204)))
    }
}
