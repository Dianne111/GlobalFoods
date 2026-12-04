package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.clients.AdminClient
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UseCaseMessagesTest {
    private fun order(id: Int, status: Int, date: Int) = toOrder(OrderResponse(id = id, status = status, date = date, branchId = 1))

    @Test
    fun clientSearchFollowsCu03() {
        val clients = listOf(
            AdminClient(id = 1, user = "MARIS1", name = "MARISQUERÍA PALO SECO", phone = "6674091536"),
            AdminClient(id = 2, user = "FARO", name = "El Faro", phone = "6671112233")
        )
        assertTrue(isClientSearchTooShort("ma"))
        assertEquals(clients, searchClients(clients, "ma"))
        assertEquals(listOf(1), searchClients(clients, "marisqueria").map { it.id })
        assertEquals(listOf(2), searchClients(clients, "667 111").map { it.id })
        val many = (1..80).map { AdminClient(id = it, name = "Cliente $it") }
        assertEquals(50, searchClients(many, "cliente").size)
        assertEquals("Capture al menos 3 caracteres para buscar.", CLIENT_SEARCH_TOO_SHORT)
        assertEquals(
            "No se encontraron clientes con ese criterio. Si es un cliente nuevo, solicite su alta al personal administrativo.",
            CLIENT_SEARCH_NO_MATCH
        )
        assertEquals("No fue posible consultar a los clientes. Intente nuevamente.", CLIENT_LOAD_ERROR)
    }

    @Test
    fun ordersAreFilteredByStatusAndDates() {
        val orders = listOf(order(1, 1, 20261101), order(2, 4, 20261115), order(3, 4, 20261130))
        assertEquals(listOf(2, 3), filterOrders(orders, OrderStatus.Delivered, null, null).map { it.id })
        assertEquals(listOf(1, 2), filterOrders(orders, null, "01/11/2026", "15/11/2026").map { it.id })
        assertEquals(listOf(3), filterOrders(orders, OrderStatus.Delivered, "16/11/2026", null).map { it.id })
        assertEquals("La fecha inicial debe ser anterior a la fecha final.", dateRangeError("30/11/2026", "01/11/2026"))
        assertNull(dateRangeError("01/11/2026", "01/11/2026"))
        // Rango inválido: la pantalla avisa y no filtra por fechas.
        assertEquals(3, filterOrders(orders, null, "30/11/2026", "01/11/2026").size)
        assertEquals(20261105, dateTextToInt("05/11/2026"))
    }

    @Test
    fun orderAndBranchMessagesAreTheExactOnes() {
        assertEquals("¿Confirma el registro del pedido por $1,250.00?", createOrderConfirmation(1250.0))
        assertEquals("Pedido #48 registrado correctamente.", orderCreatedMessage(48))
        assertEquals("No fue posible registrar el pedido. Intente nuevamente.", createOrderErrorMessage(Exception("")))
        assertEquals(
            "No tiene sucursales registradas. Agregue una o elija recolección en congeladora.",
            NO_BRANCHES_FOR_ORDER_MESSAGE
        )
        assertEquals("Sucursal Centro registrada correctamente.", branchCreatedMessage(" Centro "))
        assertEquals("Sucursal actualizada correctamente.", BRANCH_UPDATED_MESSAGE)
        assertEquals("Sucursal dada de baja correctamente.", BRANCH_DEACTIVATED_MESSAGE)
        assertEquals("¿Confirma la baja de la sucursal Centro?", branchDeactivateConfirmation("Centro"))
        assertEquals("No fue posible dar de baja la sucursal. Intente nuevamente.", BRANCH_DEACTIVATE_ERROR)
    }
}
