package com.globalfoods.project.sharedlogic.network.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** CU-02 y guía de la API: texto exacto al cerrar la sesión por 401 o por inactividad. */
const val SESSION_EXPIRED_MESSAGE = "Su sesión expiró. Inicie sesión nuevamente."

/** CU-02: la app móvil cierra la sesión tras 8 horas sin uso. */
val INACTIVITY_LIMIT: Duration = 8.hours

/**
 * Avisa a la app que la sesión terminó: la API respondió 401 (contraseña cambiada, cliente dado de baja
 * o token vencido) o pasaron [INACTIVITY_LIMIT] sin usar la app. La app escucha [expired], limpia la
 * sesión y regresa al login con [SESSION_EXPIRED_MESSAGE].
 */
object SessionEvents {
    private val expiredState = MutableStateFlow(false)
    val expired: StateFlow<Boolean> = expiredState.asStateFlow()

    private var lastActivity: TimeMark = TimeSource.Monotonic.markNow()

    /** El usuario tocó la pantalla o hizo una petición. */
    fun markActivity() {
        lastActivity = TimeSource.Monotonic.markNow()
    }

    fun isInactive(limit: Duration = INACTIVITY_LIMIT): Boolean = lastActivity.elapsedNow() >= limit

    /** Solo aplica con una sesión abierta (un 401 en el login no es una sesión expirada). */
    fun expire() {
        if (sessionToken != null) expiredState.value = true
    }

    /** Al iniciar sesión: sesión nueva y sin aviso pendiente. */
    fun reset() {
        expiredState.value = false
        markActivity()
    }
}

/** Un 401 de cualquier petición con sesión, salvo el propio login, significa que la sesión terminó. */
fun isSessionExpiredResponse(status: Int, path: String): Boolean = status == 401 && !path.endsWith("/auth/login")
