package com.globalfoods.project.sharedlogic.network.core

import io.ktor.client.call.body
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.utils.io.errors.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lanza un error con un mensaje para el usuario si la respuesta no fue exitosa.
 * [what] completa la frase: "consultar [what]" (p. ej. "tus sucursales").
 */
fun ensureSuccess(response: HttpResponse, what: String) {
    if (response.status.isSuccess()) return
    error(errorMessageFor(response.status.value, what))
}

/** CU-01 E1 (y en general sin red o con el tiempo agotado): texto exacto de los requerimientos. */
const val NO_SERVER_MESSAGE = "No es posible conectar con el servidor. Intente más tarde."
const val TIMEOUT_MESSAGE = NO_SERVER_MESSAGE
/** RNF-DIS-01: el teléfono no tiene conexión. */
const val NO_CONNECTION_MESSAGE = "Sin conexión. Los cambios no se enviarán hasta que se restablezca."

/**
 * Mensaje en español cuando la petición falló por la red (tiempo agotado o sin conexión), o null si
 * el error es de otro tipo. Revisa también la causa, porque los repositorios envuelven las excepciones.
 */
fun networkErrorMessage(error: Throwable): String? = when (error) {
    is HttpRequestTimeoutException, is ConnectTimeoutException, is SocketTimeoutException -> TIMEOUT_MESSAGE
    is IOException -> NO_CONNECTION_MESSAGE
    else -> error.cause?.takeIf { it !== error }?.let(::networkErrorMessage)
}

fun errorMessageFor(status: Int, what: String): String = when (status) {
    401 -> SESSION_EXPIRED_MESSAGE
    403 -> "Tu usuario no tiene permiso para consultar $what. Comunícate con tu asesor de ventas."
    404 -> "No se encontró la información de $what."
    else -> "No se pudo consultar $what. Intente más tarde."
}

/**
 * Mensaje para el usuario cuando una operación falla y la API no manda un motivo. No muestra el
 * código HTTP: [fallback] dice qué falló (p. ej. "No se pudo registrar la sucursal") y se añade qué hacer.
 */
fun friendlyFailureMessage(status: Int, fallback: String): String {
    val base = fallback.trim().trimEnd('.')
    return when (status) {
        401 -> SESSION_EXPIRED_MESSAGE
        403 -> "$base. Su usuario no tiene permiso para esta acción."
        404 -> "$base. No se encontró la información; actualice la pantalla e intente de nuevo."
        in 500..599 -> "$base. $NO_SERVER_MESSAGE"
        else -> "$base. Revise los datos e intente de nuevo."
    }
}

/** Muestra el motivo de validación de POST/PUT en lugar de perderlo y mostrar solo HTTP 400. */
suspend fun ensureWriteSuccess(response: HttpResponse, what: String) {
    if (response.status.isSuccess()) return
    val body = try {
        response.bodyAsText()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ""
    }
    error(writeErrorMessageFor(response.status.value, what, body))
}

internal fun writeErrorMessageFor(status: Int, what: String, body: String): String {
    // Sin el código HTTP ni los nombres internos de los campos: solo el motivo que manda la API.
    if (status == 401) return SESSION_EXPIRED_MESSAGE
    val prefix = "No se pudo guardar $what"
    fun messages(value: JsonElement): List<String> = when (value) {
        JsonNull -> emptyList()
        is JsonPrimitive -> if (value.isString) listOf(value.content) else emptyList()
        is JsonArray -> value.flatMap(::messages)
        is JsonObject -> value.values.flatMap(::messages)
    }
    val text = body.trim()
    val parsed = runCatching { Json.parseToJsonElement(text) }.getOrNull()
    val details = when (parsed) {
        is JsonObject -> {
            val validation = (parsed["errors"] ?: parsed["Errors"])?.let(::messages).orEmpty().filter(String::isNotBlank)
            if (validation.isNotEmpty()) validation.joinToString("; ")
            else sequenceOf("error", "message", "Message", "detail", "title")
                .mapNotNull { key -> parsed[key]?.let(::messages)?.filter(String::isNotBlank)?.joinToString("; ") }
                .firstOrNull { it.isNotBlank() }.orEmpty()
        }
        is JsonPrimitive -> messages(parsed).joinToString("; ")
        else -> if (parsed == null && !text.startsWith("<")) text else ""
    }.trim().take(800)
    return if (details.isEmpty()) friendlyFailureMessage(status, prefix) else "$prefix: $details"
}

/**
 * La API rechazó la operación por un conflicto (HTTP 409), por ejemplo al dar de baja un cliente
 * o una sucursal con pedidos pendientes. [message] es el texto que manda la API.
 */
class ApiConflictException(message: String) : Exception(message)

@Serializable
private data class ApiErrorBody(val error: String? = null)

/** Texto del campo "error" que manda la API al rechazar una petición, o null si no viene. */
suspend fun apiErrorMessage(response: HttpResponse): String? =
    try {
        response.body<ApiErrorBody>().error?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

/**
 * Si la respuesta no fue exitosa, lanza un error con el mensaje de la API (o [fallback] con una
 * indicación para el usuario si no manda uno). Un 409 se lanza como [ApiConflictException].
 */
suspend fun ensureSuccessWithApiMessage(response: HttpResponse, fallback: String) {
    if (response.status.isSuccess()) return
    val message = apiErrorMessage(response)
    if (response.status == HttpStatusCode.Conflict) {
        throw ApiConflictException(message ?: fallback)
    }
    error(message ?: friendlyFailureMessage(response.status.value, fallback))
}
