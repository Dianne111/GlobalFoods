package com.globalfoods.project

import com.globalfoods.project.sharedlogic.network.auth.LOGIN_INACTIVE_MESSAGE
import com.globalfoods.project.sharedlogic.network.auth.LOGIN_INVALID_MESSAGE
import com.globalfoods.project.sharedlogic.network.auth.LOGIN_LOCKED_MESSAGE
import com.globalfoods.project.sharedlogic.network.auth.loginErrorMessage
import com.globalfoods.project.sharedlogic.network.core.NO_SERVER_MESSAGE
import com.globalfoods.project.sharedlogic.network.core.REQUEST_TIMEOUT_MS
import com.globalfoods.project.sharedlogic.network.core.SESSION_EXPIRED_MESSAGE
import com.globalfoods.project.sharedlogic.network.core.SessionEvents
import com.globalfoods.project.sharedlogic.network.core.errorMessageFor
import com.globalfoods.project.sharedlogic.network.core.isSessionExpiredResponse
import com.globalfoods.project.sharedlogic.network.core.sessionToken
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class SessionAndLoginTest {
    @Test
    fun loginErrorsUseTheExactTexts() {
        assertEquals("Usuario o contraseña incorrectos.", loginErrorMessage(401, "Credenciales inválidas"))
        assertEquals(LOGIN_INVALID_MESSAGE, loginErrorMessage(400, null))
        assertEquals("Su cuenta está inactiva. Contacte al administrador.", loginErrorMessage(401, "La cuenta está inactiva"))
        assertEquals(LOGIN_INACTIVE_MESSAGE, loginErrorMessage(403, "Usuario inactivo"))
        assertEquals("Demasiados intentos fallidos. Intente nuevamente en 15 minutos.", loginErrorMessage(429, null))
        assertEquals(LOGIN_LOCKED_MESSAGE, loginErrorMessage(429, "otro texto"))
        assertEquals("No es posible conectar con el servidor. Intente más tarde.", loginErrorMessage(500, null))
        assertEquals(NO_SERVER_MESSAGE, loginErrorMessage(503, "Error interno del servidor"))
    }

    @Test
    fun theTimeoutIsTenSeconds() {
        assertEquals(10_000L, REQUEST_TIMEOUT_MS)
    }

    @Test
    fun a401OutsideTheLoginEndsTheSession() {
        assertTrue(isSessionExpiredResponse(401, "/api/pedidos"))
        assertFalse(isSessionExpiredResponse(401, "/api/auth/login"))
        assertFalse(isSessionExpiredResponse(403, "/api/pedidos"))
        assertEquals(SESSION_EXPIRED_MESSAGE, errorMessageFor(401, "los pedidos"))
        assertEquals("Su sesión expiró. Inicie sesión nuevamente.", SESSION_EXPIRED_MESSAGE)
    }

    @Test
    fun theSessionExpiresOnlyWhenItIsOpen() {
        val previous = sessionToken
        try {
            sessionToken = null
            SessionEvents.reset()
            SessionEvents.expire()
            assertFalse(SessionEvents.expired.value)

            sessionToken = "token"
            SessionEvents.expire()
            assertTrue(SessionEvents.expired.value)

            SessionEvents.reset()
            assertFalse(SessionEvents.expired.value)
            assertFalse(SessionEvents.isInactive())
            assertTrue(SessionEvents.isInactive(limit = 0.milliseconds))
        } finally {
            sessionToken = previous
            SessionEvents.reset()
        }
    }
}
