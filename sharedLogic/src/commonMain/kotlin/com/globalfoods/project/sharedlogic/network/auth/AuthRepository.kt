package com.globalfoods.project.sharedlogic.network.auth

import com.globalfoods.project.sharedlogic.network.core.globalFoodsClient
import com.globalfoods.project.sharedlogic.network.core.NO_SERVER_MESSAGE
import com.globalfoods.project.sharedlogic.network.core.SessionEvents
import com.globalfoods.project.sharedlogic.network.core.networkErrorMessage
import com.globalfoods.project.sharedlogic.network.core.sessionNombreUsuario
import com.globalfoods.project.sharedlogic.network.core.sessionIdCliente
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import com.globalfoods.project.sharedlogic.network.core.sessionToken
import com.globalfoods.project.sharedlogic.network.core.sessionTelefono
import com.globalfoods.project.sharedlogic.network.core.sessionUserId
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess

/** CU-01 A1: campos vacíos (se muestra debajo de los campos). */
const val LOGIN_EMPTY_MESSAGE = "Capture su usuario y contraseña."
/** CU-01 A2: no revela si falló el usuario o la contraseña. */
const val LOGIN_INVALID_MESSAGE = "Usuario o contraseña incorrectos."
/** CU-01 A3. */
const val LOGIN_INACTIVE_MESSAGE = "Su cuenta está inactiva. Contacte al administrador."
/** CU-01 A4: 5 intentos fallidos (HTTP 429). */
const val LOGIN_LOCKED_MESSAGE = "Demasiados intentos fallidos. Intente nuevamente en 15 minutos."

/** Mensaje exacto de los requerimientos para cada respuesta de error del login. */
fun loginErrorMessage(status: Int, apiError: String?): String = when {
    status == 429 -> LOGIN_LOCKED_MESSAGE
    apiError?.contains("inactiv", ignoreCase = true) == true -> LOGIN_INACTIVE_MESSAGE
    status == 401 || status == 400 || status == 404 -> LOGIN_INVALID_MESSAGE
    status >= 500 -> NO_SERVER_MESSAGE
    else -> apiError?.takeIf { it.isNotBlank() } ?: LOGIN_INVALID_MESSAGE
}

class AuthRepository {
    private val loginUrl = "https://api.globalfoodsmexico.com/api/auth/login"

    suspend fun iniciarSesion(usuario: String, contrasena: String): Result<LoginResponse> {
        return try {
            val response = globalFoodsClient.post(loginUrl) {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest(usuario = usuario, contrasena = contrasena))
            }

            if (response.status.isSuccess()) {
                val loginResponse: LoginResponse = response.body()
                // Solo entran Administrador, Vendedor y Cliente; cualquier otro rol se rechaza.
                val rol = UserRole.fromApi(loginResponse.tipoUsuario)
                    ?: return Result.failure(Exception(UserRole.INVALID_ROLE_MESSAGE))
                sessionToken = loginResponse.accessToken
                sessionNombreUsuario = loginResponse.nombre
                sessionRol = rol
                sessionIdCliente = loginResponse.idCliente
                sessionTelefono = loginResponse.telefono
                sessionUserId = loginResponse.userId
                SessionEvents.reset()

                Result.success(loginResponse)
            } else {
                val apiError = try {
                    response.body<ErrorResponse>().error
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                Result.failure(Exception(loginErrorMessage(response.status.value, apiError)))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            // CU-01 E1: tiempo agotado (10 s) o sin conexión.
            Result.failure(Exception(networkErrorMessage(e) ?: NO_SERVER_MESSAGE))
        }
    }

    fun cerrarSesion() {
        sessionToken = null
        sessionNombreUsuario = null
        sessionRol = UserRole.Client
        sessionIdCliente = null
        sessionTelefono = null
        sessionUserId = null
    }

    fun haySesion(): Boolean = sessionToken != null
}