package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.auth.LoginResponse
import com.globalfoods.project.sharedlogic.network.auth.UserRole
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserRoleTest {
    @Test
    fun readsTheRoleIgnoringCase() {
        assertEquals(UserRole.Administrator, UserRole.fromApi("Administrador"))
        assertEquals(UserRole.Administrator, UserRole.fromApi(" admin "))
        assertEquals(UserRole.Seller, UserRole.fromApi("Vendedor"))
        assertEquals(UserRole.Seller, UserRole.fromApi("EMPLEADO"))
        assertEquals(UserRole.Seller, UserRole.fromApi("asesorventas"))
        assertEquals(UserRole.Client, UserRole.fromApi("Cliente"))
        assertEquals(UserRole.DeliveryDriver, UserRole.fromApi("Repartidor"))
    }

    @Test
    fun aMissingOrUnknownRoleCannotLogIn() {
        assertNull(UserRole.fromApi(null))
        assertNull(UserRole.fromApi(""))
        assertNull(UserRole.fromApi("Reporte"))
        assertNull(UserRole.fromApi("Supervisor"))
        assertNull(UserRole.fromApi("Almacen"))
        assertNull(UserRole.fromApi("BOT"))
    }

    @Test
    fun theAppHasFourRoles() {
        assertEquals(
            listOf(UserRole.Administrator, UserRole.Seller, UserRole.DeliveryDriver, UserRole.Client),
            UserRole.entries
        )
    }

    @Test
    fun permissionsFollowTheMatrixOfTheDocument() {
        // Tabla 2: registrar y modificar pedidos (CU-05, CU-06) y consultar productos (CU-04) es de la asesora.
        assertEquals(listOf(UserRole.Administrator, UserRole.Seller, UserRole.Client), UserRole.entries.filter { it.canCreateOrders })
        assertEquals(listOf(UserRole.Seller), UserRole.entries.filter { it.canEditOrders })
        assertEquals(listOf(UserRole.Administrator, UserRole.Seller), UserRole.entries.filter { it.canSeeInventory })
        // Cancelar (CU-07) y consultar clientes (CU-03): asesora y personal administrativo.
        assertEquals(listOf(UserRole.Administrator, UserRole.Seller), UserRole.entries.filter { it.canCancelOrders })
        assertEquals(listOf(UserRole.Administrator, UserRole.Seller), UserRole.entries.filter { it.canSeeClients })
        // Reparto (CU-10): solo el repartidor. Cierre comercial (CU-11): todos menos el cliente.
        assertEquals(listOf(UserRole.DeliveryDriver), UserRole.entries.filter { it.canDeliverOrders })
        assertEquals(
            listOf(UserRole.Administrator, UserRole.Seller, UserRole.DeliveryDriver),
            UserRole.entries.filter { it.canRegisterPayment }
        )
    }

    @Test
    fun onlyAdministratorsManageClientsAndTheirBranches() {
        // RN-18 y CU-16 a CU-22: la asesora (vendedor) solo consulta clientes (CU-03).
        assertEquals(listOf(UserRole.Administrator), UserRole.entries.filter { it.canManageClients })
    }

    @Test
    fun aClientCreatesAndConsultsButDoesNotEditDeleteOrSeeStock() {
        val client = UserRole.Client
        assertTrue(client.canManageOwnBranches)
        assertFalse(client.canEditOrders)
        assertFalse(client.canCancelOrders)
        assertFalse(client.canSeeInventory)
        assertFalse(client.canRegisterPayment)
    }

    @Test
    fun parsesTipoUsuarioFromTheLoginResponse() {
        val json = Json { ignoreUnknownKeys = true }
        val withRole = json.decodeFromString(
            LoginResponse.serializer(),
            """{"accessToken":"t","nombre":"Ana","tipoUsuario":"Empleado"}"""
        )
        val withoutRole = json.decodeFromString(LoginResponse.serializer(), """{"accessToken":"t","nombre":"Ana"}""")
        assertTrue(withRole.tipoUsuario == "Empleado")
        assertFalse(withoutRole.tipoUsuario != null)
    }
}
