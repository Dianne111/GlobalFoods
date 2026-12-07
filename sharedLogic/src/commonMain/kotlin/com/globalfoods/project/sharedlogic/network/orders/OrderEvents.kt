package com.globalfoods.project.sharedlogic.network.orders

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Evento de la bitácora del pedido (CU-12, RF-HIS-01): tabla PedidosEventosAppVentas, que la API
 * devuelve en "eventos" dentro de GET /api/pedidos/{id}. Es de solo lectura (RN-10).
 */
@Serializable
data class OrderEvent(
    @SerialName("Id") val id: Int = 0,
    /** ISO 8601, por ejemplo "2026-12-06T19:43:22.410Z". */
    @SerialName("FechaHora") val dateTime: String = "",
    @SerialName("IdUsuario") val userId: Int? = null,
    @SerialName("UsuarioNombre") val userName: String = "",
    @SerialName("Perfil") val profile: String = "",
    @SerialName("Accion") val action: String = "",
    @SerialName("EstadoAnterior") val previousStatus: Int? = null,
    @SerialName("EstadoResultante") val resultingStatus: Int? = null,
    @SerialName("ValorAnterior") val previousValue: String? = null,
    @SerialName("ValorNuevo") val newValue: String? = null,
    @SerialName("Motivo") val reason: String? = null,
    @SerialName("Origen") val origin: String = ""
)

/** RF-HIS-01: en orden cronológico (FechaHora y luego Id, de lo más antiguo a lo más reciente). */
fun chronological(events: List<OrderEvent>): List<OrderEvent> =
    events.sortedWith(compareBy<OrderEvent> { it.dateTime }.thenBy { it.id })

/** "movil" → "App móvil", "web" → "Web"; otro valor se muestra con mayúscula inicial. */
fun originLabel(origin: String): String = when (origin.trim().lowercase()) {
    "movil", "móvil", "app", "android" -> "App móvil"
    "web" -> "Web"
    "" -> ""
    else -> origin.trim().replaceFirstChar { it.uppercase() }
}

/** "empleado" → "Empleado", como lo muestra la web. */
fun profileLabel(profile: String): String = profile.trim().replaceFirstChar { it.uppercase() }

/** Línea de cambio: "antes → después", solo el valor nuevo, o null si no hay ninguno. */
fun eventChange(event: OrderEvent): String? {
    val before = event.previousValue?.trim().orEmpty()
    val after = event.newValue?.trim().orEmpty()
    return when {
        before.isNotEmpty() && after.isNotEmpty() -> "$before → $after"
        after.isNotEmpty() -> after
        before.isNotEmpty() -> before
        else -> null
    }
}
