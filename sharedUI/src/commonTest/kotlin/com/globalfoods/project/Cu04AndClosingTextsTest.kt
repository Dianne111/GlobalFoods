package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.core.NO_CONNECTION_MESSAGE
import com.globalfoods.project.sharedlogic.network.core.NO_SERVER_MESSAGE
import com.globalfoods.project.sharedlogic.network.dashboard.AVAILABILITY_ERROR_MESSAGE
import com.globalfoods.project.sharedlogic.network.dashboard.ArticuloInventario
import com.globalfoods.project.sharedlogic.network.orders.CLOSING_ERROR_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.CLOSING_SUCCESS_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.OrderPaymentMethod
import com.globalfoods.project.sharedlogic.network.orders.PAYMENT_METHOD_REQUIRED_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.PAYMENT_REFERENCE_REQUIRED_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.PaymentType
import com.globalfoods.project.sharedlogic.network.orders.alreadyClosedMessage
import com.globalfoods.project.sharedlogic.network.orders.checkDeliveryPayment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Cu04AndClosingTextsTest {
    private val inventory = listOf(
        ArticuloInventario(codigoProducto = 1000006, nombre = "CAMARÓN 26-30", talla = "26-30", precio = 134.0, cantidadKg = 40.0),
        ArticuloInventario(codigoProducto = 1000055, nombre = "CAMARON 16-20", talla = "16/20", precio = 185.0, cantidadKg = 0.0)
    )

    @Test
    fun cu04SearchesByNameSizeOrCodeAndMarksSoldOut() {
        assertEquals(listOf(1000006), searchInventory(inventory, "camaron 26").map { it.codigoProducto })
        assertEquals(listOf(1000055), searchInventory(inventory, "16/20").map { it.codigoProducto })
        assertEquals(listOf(1000055), searchInventory(inventory, "1000055").map { it.codigoProducto })
        assertTrue(isSoldOut(inventory[1], UserRole.Seller))
        assertFalse(isSoldOut(inventory[0], UserRole.Seller))
        // El cliente no ve existencias: su catálogo solo trae productos disponibles.
        assertFalse(isSoldOut(inventory[1], UserRole.Client))
        assertEquals("No se encontraron productos con ese criterio.", NO_PRODUCT_MATCH_MESSAGE)
        assertEquals("Agotado – no puede agregarse a un pedido.", SOLD_OUT_MESSAGE)
        assertEquals("No es posible confirmar la disponibilidad en este momento.", AVAILABILITY_ERROR_MESSAGE)
    }

    @Test
    fun rfVen01Texts() {
        assertEquals("Transferencia", PaymentType.Card.label)
        assertEquals("Transferencia", OrderPaymentMethod.CardOrTransfer.label)
        assertEquals("Seleccione la forma de pago.", PAYMENT_METHOD_REQUIRED_MESSAGE)
        assertEquals(PAYMENT_METHOD_REQUIRED_MESSAGE, checkDeliveryPayment(268.0, "", "").error)
        assertEquals("Capture la referencia de la transferencia.", PAYMENT_REFERENCE_REQUIRED_MESSAGE)
        assertEquals("El pedido #19 ya cuenta con cierre comercial.", alreadyClosedMessage(19))
        assertEquals("No fue posible registrar el cierre. Intente nuevamente.", CLOSING_ERROR_MESSAGE)
        assertEquals("Cierre comercial registrado.", CLOSING_SUCCESS_MESSAGE)
    }

    @Test
    fun connectionTexts() {
        assertEquals("Sin conexión. Los cambios no se enviarán hasta que se restablezca.", NO_CONNECTION_MESSAGE)
        assertEquals("No es posible conectar con el servidor. Intente más tarde.", NO_SERVER_MESSAGE)
    }
}
