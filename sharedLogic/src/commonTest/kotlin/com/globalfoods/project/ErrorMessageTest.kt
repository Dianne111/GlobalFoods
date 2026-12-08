package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.core.errorMessageFor
import com.globalfoods.project.sharedlogic.network.core.friendlyFailureMessage
import com.globalfoods.project.sharedlogic.network.core.writeErrorMessageFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ErrorMessageTest {
    @Test
    fun preservesTheServerValidationMessageWithoutCodesOrFieldNames() {
        assertEquals("No se pudo guardar el pedido: Motivo devuelto por el servidor",
            writeErrorMessageFor(400, "el pedido", """{"error":"Motivo devuelto por el servidor"}"""))
        assertEquals("No se pudo guardar el pedido: Sucursal inválida; Fecha inválida",
            writeErrorMessageFor(400, "el pedido", """{"title":"Validation failed","errors":{"IdSucursal":["Sucursal inválida"],"Fecha":["Fecha inválida"]}}"""))
        assertEquals("No se pudo guardar los cambios del pedido: Datos inválidos",
            writeErrorMessageFor(400, "los cambios del pedido", """{"message":"Datos inválidos"}"""))
    }

    @Test
    fun emptyOrHtmlResponsesShowAFriendlyMessageWithoutTheHttpCode() {
        for (body in listOf("", "<html>Error</html>")) {
            assertEquals("No se pudo guardar el pedido. Revise los datos e intente de nuevo.", writeErrorMessageFor(400, "el pedido", body))
        }
    }

    @Test
    fun explainsPermissionAndSessionErrorsInPlainSpanish() {
        assertEquals(
            "Tu usuario no tiene permiso para consultar las sucursales. Comunícate con tu asesor de ventas.",
            errorMessageFor(403, "las sucursales")
        )
        assertEquals("Su sesión expiró. Inicie sesión nuevamente.", errorMessageFor(401, "los pedidos"))
        assertEquals("No se pudo consultar los pedidos. Intente más tarde.", errorMessageFor(500, "los pedidos"))
    }

    @Test
    fun failuresWithoutAnApiMessageNeverShowTheHttpCode() {
        assertEquals(
            "No se pudo registrar la sucursal. No se encontró la información; actualice la pantalla e intente de nuevo.",
            friendlyFailureMessage(404, "No se pudo registrar la sucursal")
        )
        for (status in listOf(400, 403, 404, 422, 500, 503)) {
            assertFalse(friendlyFailureMessage(status, "No se pudo guardar").contains(status.toString()))
        }
    }
}
