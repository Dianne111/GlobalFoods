package com.globalfoods.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.globalfoods.project.sharedlogic.network.orders.OrderRepository
import com.globalfoods.project.sharedlogic.network.orders.SELLER_REQUIRED_MESSAGE
import com.globalfoods.project.sharedlogic.network.orders.OrderResponse
import com.globalfoods.project.sharedlogic.network.orders.OrderStatus
import com.globalfoods.project.sharedlogic.network.orders.StaffMember
import com.globalfoods.project.sharedlogic.network.orders.orderStatus
import kotlinx.coroutines.launch

/** Nombre a mostrar del usuario asignado: su nombre en la lista, "#Id" si ya no está activo, o "Sin asignar". */
internal fun assignedLabel(id: Int?, staff: List<StaffMember>): String = when (id) {
    null -> "Sin asignar"
    else -> staff.firstOrNull { it.id == id }?.name?.ifBlank { null } ?: "Usuario #$id"
}

/**
 * Asignación del pedido (sección 2.4 del documento corregido): el asesor de ventas y el repartidor quedan
 * registrados al cerrar el pedido. Después, solo el administrador puede corregirlos en un pedido Entregado.
 * El asesor es obligatorio; el repartidor puede quedar vacío (por ejemplo, en recolección).
 */
@Composable
internal fun OrderAssignmentSection(response: OrderResponse, onAssigned: (OrderResponse) -> Unit) {
    val repository = remember { OrderRepository() }
    val scope = rememberCoroutineScope()
    var sellers by remember { mutableStateOf<List<StaffMember>>(emptyList()) }
    var drivers by remember { mutableStateOf<List<StaffMember>>(emptyList()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var sellerId by remember(response.id, response.sellerId) { mutableStateOf(response.sellerId) }
    var driverId by remember(response.id, response.driverId) { mutableStateOf(response.driverId) }
    var saving by remember { mutableStateOf(false) }
    var message by remember(response.id) { mutableStateOf<String?>(null) }
    var saveError by remember(response.id) { mutableStateOf<String?>(null) }
    val editable = response.orderStatus == OrderStatus.Delivered

    LaunchedEffect(reloadKey) {
        loadError = null
        val sellersResult = repository.getSellers()
        val driversResult = repository.getDrivers()
        sellers = sellersResult.getOrDefault(emptyList())
        drivers = driversResult.getOrDefault(emptyList())
        if (sellersResult.isFailure || driversResult.isFailure) {
            loadError = "No fue posible cargar los asesores y repartidores."
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Asignación", color = Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (!editable) {
                Text("Asesor: ${assignedLabel(response.sellerId, sellers)}", color = Navy, fontSize = 14.sp)
                Text("Repartidor: ${assignedLabel(response.driverId, drivers)}", color = Navy, fontSize = 14.sp)
                Text("Se registran al cerrar el pedido; se pueden corregir cuando esté Entregado.", color = Gray, fontSize = 12.sp)
                return@Column
            }
            Text("Corrige el asesor de ventas o el repartidor que quedaron registrados al cerrar el pedido.", color = Gray, fontSize = 13.sp)
            StaffDropdown(
                "Asesor de ventas", sellerId, sellers, enabled = !saving, allowNone = false,
                error = SELLER_REQUIRED_MESSAGE.takeIf { sellerId == null }
            ) { sellerId = it; message = null }
            StaffDropdown("Repartidor", driverId, drivers, enabled = !saving) { driverId = it; message = null }
            loadError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                TextButton(onClick = { reloadKey++ }) { Text("Reintentar") }
            }
            saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            message?.let { Text(it, color = Green, fontSize = 13.sp) }
            Button(
                onClick = {
                    saving = true
                    saveError = null
                    scope.launch {
                        val seller = sellerId ?: return@launch
                        repository.assignOrder(response.id, seller, driverId).fold(
                            onSuccess = { message = "Asignación guardada."; onAssigned(it) },
                            onFailure = { saveError = it.message ?: "No fue posible guardar la asignación." }
                        )
                        saving = false
                    }
                },
                enabled = !saving && sellerId != null && (sellerId != response.sellerId || driverId != response.driverId),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Navy),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) { Text(if (saving) "Guardando…" else "Guardar corrección", fontWeight = FontWeight.Bold) }
        }
    }
}

/** Selector de un asesor o repartidor; con [allowNone] incluye "Sin asignar". [error] se muestra debajo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StaffDropdown(
    label: String,
    selectedId: Int?,
    staff: List<StaffMember>,
    enabled: Boolean,
    allowNone: Boolean = true,
    error: String? = null,
    onSelected: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (enabled) expanded = it }) {
        OutlinedTextField(
            value = if (selectedId == null && !allowNone) "" else assignedLabel(selectedId, staff),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled)
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allowNone) {
                DropdownMenuItem(text = { Text("Sin asignar") }, onClick = { onSelected(null); expanded = false })
            }
            staff.forEach { member ->
                DropdownMenuItem(text = { Text(member.name) }, onClick = { onSelected(member.id); expanded = false })
            }
        }
    }
}
