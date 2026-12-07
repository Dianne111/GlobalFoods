package com.globalfoods.project.sharedlogic.network.orders

import com.globalfoods.project.sharedlogic.network.auth.UserRole
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong

/** TipoPago de la tabla PagoPedidosApp (y MetodoPago del pedido): 3 es Mixto. */
enum class PaymentType(val code: Int, val label: String) {
    Pending(0, "Pendiente"),
    Cash(1, "Efectivo"),
    // RF-VEN-01: las formas de pago son efectivo, transferencia o mixto.
    Card(2, "Transferencia"),
    Mixed(3, "Mixto");

    companion object {
        fun fromCode(code: Int?): PaymentType? = entries.firstOrNull { it.code == code }
    }
}

/** Lo que se cobró al entregar: efectivo, tarjeta o ambos (pago mixto). */
data class DeliveryPayment(val cash: Double, val card: Double) {
    val type: PaymentType
        get() = when {
            cash > 0.0 && card > 0.0 -> PaymentType.Mixed
            cash > 0.0 -> PaymentType.Cash
            card > 0.0 -> PaymentType.Card
            else -> PaymentType.Pending
        }
}

/** Resultado de revisar los montos capturados: el pago listo para guardar o el error a mostrar. */
data class DeliveryPaymentCheck(val payment: DeliveryPayment?, val error: String?)

/** Cuerpo de POST /api/pagos-pedidos-app (tabla PagoPedidosApp). */
@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class PaymentRecordRequest(
    @SerialName("IdPedido") val orderId: Int,
    @SerialName("TipoPago") val type: Int,
    @SerialName("MontoEfectivo") val cash: Double,
    @SerialName("MontoTarjeta") val card: Double,
    /** Fecha del cobro en formato aaaammdd. */
    @SerialName("FechaPago") val date: Int,
    /** Foto del comprobante ya subida a POST /api/archivos; se omite si no hay foto. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("IdComprobante") val receiptId: Int? = null,
    /** Referencia de la tarjeta o transferencia; obligatoria si MontoTarjeta > 0. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("ReferenciasPago") val reference: String? = null,
    /** Asesor de ventas del pedido: obligatorio cuando cobra el repartidor (si falta, la API responde 400). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("IdAsesor") val sellerId: Int? = null
)

const val SELLER_REQUIRED_MESSAGE = "Seleccione el asesor de ventas del pedido."

/**
 * IdAsesor que va en el pago (sección 2.4 y CU-11 paso 6): si cierra la asesora, queda ella (su userId,
 * en automático); si cierra el repartidor o el administrador, el asesor que eligió.
 */
fun paymentSellerId(role: UserRole, userId: Int?, selectedSellerId: Int?): Int? = when (role) {
    UserRole.Seller -> userId
    UserRole.DeliveryDriver, UserRole.Administrator -> selectedSellerId
    else -> null
}

/** Quien cierra el pedido sin ser la asesora debe elegir al asesor de ventas. */
fun mustChooseSeller(role: UserRole): Boolean = role == UserRole.DeliveryDriver || role == UserRole.Administrator

/** Textos exactos de RF-VEN-01 (cierre comercial). */
const val PAYMENT_REFERENCE_REQUIRED_MESSAGE = "Capture la referencia de la transferencia."
const val PAYMENT_METHOD_REQUIRED_MESSAGE = "Seleccione la forma de pago."
const val CLOSING_ERROR_MESSAGE = "No fue posible registrar el cierre. Intente nuevamente."
const val CLOSING_SUCCESS_MESSAGE = "Cierre comercial registrado."
fun alreadyClosedMessage(orderId: Int): String = "El pedido #$orderId ya cuenta con cierre comercial."

/** La API exige la referencia cuando parte del pago es con tarjeta o transferencia. */
fun paymentReferenceError(payment: DeliveryPayment?, reference: String): String? =
    PAYMENT_REFERENCE_REQUIRED_MESSAGE.takeIf { payment != null && payment.card > 0.0 && reference.isBlank() }

/** Respuesta de POST /api/archivos, por ejemplo {"IdComprobante":17}. */
@Serializable
data class ReceiptUploadResponse(@SerialName("IdComprobante") val receiptId: Int = 0)

/** Límite de la API para la foto del comprobante: 2 MiB. */
const val MAX_RECEIPT_BYTES = 2 * 1024 * 1024

const val RECEIPT_TOO_LARGE_MESSAGE = "La foto pesa más de 2 MB. Tómala de nuevo."

/** Deja solo dígitos y un punto decimal con hasta dos decimales, para los campos de monto. */
fun sanitizeAmountInput(text: String): String {
    val builder = StringBuilder()
    var hasDot = false
    var decimals = 0
    for (char in text) {
        when {
            char.isDigit() && (!hasDot || decimals < 2) -> {
                builder.append(char)
                if (hasDot) decimals++
            }
            char == '.' && !hasDot -> {
                hasDot = true
                builder.append(if (builder.isEmpty()) "0." else ".")
            }
        }
    }
    return builder.toString()
}

/** Monto escrito por el vendedor; vacío cuenta como 0. Devuelve null si no es un número. */
fun parseAmount(text: String): Double? = text.trim().ifEmpty { "0" }.toDoubleOrNull()

/** Monto para un campo de captura: sin signo de pesos ni comas, con dos decimales. */
fun amountInput(value: Double): String {
    val cents = (value * 100).roundToLong().coerceAtLeast(0)
    return "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
}

/** Al escribir el efectivo, lo que falta para el total se llena solo en tarjeta. */
fun remainingForCard(total: Double, cashText: String): String {
    val cash = parseAmount(cashText) ?: return ""
    return amountInput((total - cash).coerceAtLeast(0.0))
}

private fun toCents(value: Double): Long = (value * 100).roundToLong()

private fun money(cents: Long): String {
    val whole = (cents / 100).toString().reversed().chunked(3).joinToString(",").reversed()
    return "$$whole.${(cents % 100).toString().padStart(2, '0')}"
}

/** Revisa que los montos sean números y que juntos sumen exactamente el total del pedido. */
fun checkDeliveryPayment(total: Double, cashText: String, cardText: String): DeliveryPaymentCheck {
    val cash = parseAmount(cashText)
        ?: return DeliveryPaymentCheck(null, "Escribe un monto válido en Efectivo.")
    val card = parseAmount(cardText)
        ?: return DeliveryPaymentCheck(null, "Escribe un monto válido en Tarjeta.")
    if (cash < 0.0 || card < 0.0) {
        return DeliveryPaymentCheck(null, "Los montos no pueden ser negativos.")
    }
    val difference = toCents(total) - (toCents(cash) + toCents(card))
    return when {
        toCents(cash) + toCents(card) == 0L ->
            DeliveryPaymentCheck(null, PAYMENT_METHOD_REQUIRED_MESSAGE)
        difference > 0 ->
            DeliveryPaymentCheck(null, "Faltan ${money(difference)} por asignar a un método de pago.")
        difference < 0 ->
            DeliveryPaymentCheck(null, "Los montos suman ${money(abs(difference))} más que el total.")
        else -> DeliveryPaymentCheck(DeliveryPayment(cash, card), null)
    }
}
