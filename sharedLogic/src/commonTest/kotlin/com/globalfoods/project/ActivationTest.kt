package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import com.globalfoods.project.sharedlogic.network.orders.Branch
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ActivationTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun theAdministratorAlsoGetsInactiveBranchesToReactivateThem() = runBlocking {
        val previous = sessionRol
        val queries = mutableListOf<String?>()
        val client = HttpClient(MockEngine { request ->
            queries += request.url.parameters["incluirInactivas"]
            respond("[]", headers = jsonHeaders)
        }) { install(ContentNegotiation) { json() } }
        try {
            sessionRol = UserRole.Administrator
            OrderRepository(client).getBranches(12).getOrThrow()
            sessionRol = UserRole.Seller
            OrderRepository(client).getBranches(12).getOrThrow()
            assertEquals("1", queries[0])
            assertNull(queries[1])
        } finally {
            sessionRol = previous
            client.close()
        }
    }

    @Test
    fun aBranchIsDeactivatedWithDeleteWhichIsALogicalRemoval() = runBlocking {
        var call = ""
        val client = HttpClient(MockEngine { request ->
            call = "${request.method.value} ${request.url.encodedPath}"
            respond("""{"Id":5,"IdCliente":12,"NombreSucursal":"Centro","Estatus":0}""", HttpStatusCode.OK, jsonHeaders)
        }) { install(ContentNegotiation) { json() } }
        try {
            OrderRepository(client).deactivateBranch(Branch(id = 5, clientId = 12, name = "Centro")).getOrThrow()
            assertEquals("${HttpMethod.Delete.value} /api/sucursales-clientes/5", call)
        } finally { client.close() }
    }
}
