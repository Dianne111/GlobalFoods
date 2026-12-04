package com.globalfoods.project.sharedlogic.network.core

import io.ktor.client.*
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.Json

// La sesión (token, rol, etc.) está en Session.kt.

/** Tiempo máximo para conectar con el servidor. */
const val CONNECT_TIMEOUT_MS = 10_000L
/** Tiempo máximo de una petición (RF-TEC-01: 10 s); después se muestra un error en lugar de seguir cargando. */
const val REQUEST_TIMEOUT_MS = 10_000L

val globalFoodsClient = HttpClient {
    // Sin esto, si la red o el servidor no responden, la app se queda cargando sin fin.
    install(HttpTimeout) {
        connectTimeoutMillis = CONNECT_TIMEOUT_MS
        requestTimeoutMillis = REQUEST_TIMEOUT_MS
        socketTimeoutMillis = REQUEST_TIMEOUT_MS
    }

    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        })
    }

    // CU-02: un 401 con sesión abierta (token revocado o vencido) cierra la sesión en la app.
    HttpResponseValidator {
        validateResponse { response ->
            if (isSessionExpiredResponse(response.status.value, response.call.request.url.encodedPath)) {
                SessionEvents.expire()
            }
        }
    }

    defaultRequest {
        sessionToken?.let { token ->
            header("Authorization", listOf("Bearer", token).joinToString(" "))
        }
    }
}
