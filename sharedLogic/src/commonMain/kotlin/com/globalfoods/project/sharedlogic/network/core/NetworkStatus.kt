package com.globalfoods.project.sharedlogic.network.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * RNF-DIS-01: si el teléfono no tiene conexión, la app lo avisa con [NO_CONNECTION_MESSAGE] y no deja
 * registrar operaciones. Cada plataforma actualiza [online] con el estado de la red.
 */
object NetworkStatus {
    private val onlineState = MutableStateFlow(true)
    val online: StateFlow<Boolean> = onlineState.asStateFlow()

    fun update(isOnline: Boolean) {
        onlineState.value = isOnline
    }
}
