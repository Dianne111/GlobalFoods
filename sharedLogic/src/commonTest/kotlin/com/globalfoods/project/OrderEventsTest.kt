package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.orders.OrderEvent
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.chronological
import com.globalfoods.project.sharedlogic.network.orders.eventChange
import com.globalfoods.project.sharedlogic.network.orders.originLabel
import com.globalfoods.project.sharedlogic.network.orders.profileLabel
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OrderEventsTest {
    @Test
    fun readsTheEventsOfTheOrderDetail() {
        val json = """{"Id":40,"Estatus":1,"eventos":[
            {"Id":2,"FechaHora":"2026-12-06T19:53:00.000Z","UsuarioNombre":"Dianne Parroquin Diaz","Perfil":"empleado","Accion":"Modificación de pedido","EstadoResultante":1,"ValorAnterior":"Total: $268.00","ValorNuevo":"Total: $268.00","Motivo":"A domicilio","Origen":"web"},
            {"Id":1,"FechaHora":"2026-12-06T19:43:00.000Z","UsuarioNombre":"Dianne Parroquin Diaz","Perfil":"empleado","Accion":"Pedido registrado","EstadoResultante":1,"ValorNuevo":"Total: $268.00 · 2.00 kg · Pago: Pendiente","Motivo":"Recolección en congeladora · Entrega 07/12/2026","Origen":"movil"}
        ]}"""
        val order = Json { ignoreUnknownKeys = true }.decodeFromString(OrderResponse.serializer(), json)
        assertEquals(listOf("Pedido registrado", "Modificación de pedido"), chronological(order.events).map { it.action })
    }

    @Test
    fun labelsLikeTheWeb() {
        assertEquals("App móvil", originLabel("movil"))
        assertEquals("Web", originLabel("web"))
        assertEquals("Empleado", profileLabel("empleado"))
        assertEquals("A → B", eventChange(OrderEvent(previousValue = "A", newValue = "B")))
        assertEquals("B", eventChange(OrderEvent(newValue = "B")))
        assertNull(eventChange(OrderEvent()))
    }
}
