package com.globalfoods.project.sharedlogic.network.dashboard

import com.globalfoods.project.sharedlogic.network.auth.UserRole
import com.globalfoods.project.sharedlogic.network.core.errorMessageFor
import com.globalfoods.project.sharedlogic.network.core.globalFoodsClient
import com.globalfoods.project.sharedlogic.network.core.networkErrorMessage
import com.globalfoods.project.sharedlogic.network.core.sessionRol
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*

/** CU-04 E1: no se muestra inventario viejo ni se puede agregar si falla la consulta. */
const val AVAILABILITY_ERROR_MESSAGE = "No es posible confirmar la disponibilidad en este momento."

class DashboardRepository {
    private val baseUrl = "https://api.globalfoodsmexico.com/api/inventario"

    suspend fun obtenerInventario(): Result<List<ArticuloInventario>> {
        return try {
            // CU-04: la asesora ve también los agotados (para marcarlos); el cliente solo el catálogo disponible.
            val endpoint = if (sessionRol == UserRole.Client) {
                "$baseUrl/catalogo"
            } else {
                "$baseUrl/actual?incluirAgotados=1"
            }

            val response = globalFoodsClient.get(endpoint)

            if (response.status.isSuccess()) {
                val inventario: List<ArticuloInventario> = response.body()
                Result.success(inventario)
            } else {
                Result.failure(Exception(AVAILABILITY_ERROR_MESSAGE))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(Exception(AVAILABILITY_ERROR_MESSAGE, e))
        }
    }
}