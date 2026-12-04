package com.globalfoods.project.sharedlogic.network.orders

/**
 * Registro de una entrega en tres pasos:
 *  1. Sube la foto del comprobante (si hay) y obtiene su IdComprobante.
 *  2. Guarda lo cobrado en PagoPedidosApp.
 *  3. Confirma que el pedido quedó Entregado (la API lo marca al registrar el pago) y guarda
 *     las observaciones si cambiaron.
 *
 * Recuerda qué pasos ya se hicieron: si falla el paso 3 y el vendedor reintenta, no se vuelve a
 * subir la foto ni a registrar el pago, para no duplicarlos. Una instancia por pedido en pantalla.
 */
class DeliveryRegistration(private val repository: OrderRepository, private val orderId: Int) {
    /** Foto que ya se subió y su IdComprobante; si el vendedor toma otra, se vuelve a subir. */
    private var uploadedReceipt: ByteArray? = null
    private var receiptId: Int? = null

    /** Pago ya guardado en PagoPedidosApp; a partir de aquí no se puede cambiar. */
    var savedPayment: PaymentRecordRequest? = null
        private set

    suspend fun submit(
        payment: DeliveryPayment,
        date: Int,
        notes: String?,
        receipt: ByteArray?,
        reference: String? = null,
        /** IdAsesor del pedido; el repartidor está obligado a mandarlo. */
        sellerId: Int? = null,
        sellerRequired: Boolean = false
    ): Result<OrderResponse> {
        val record = savedPayment ?: run {
            if (payment.type == PaymentType.Pending) {
                return Result.failure(IllegalArgumentException("Escribe cuánto se cobró."))
            }
            paymentReferenceError(payment, reference.orEmpty())?.let {
                return Result.failure(IllegalArgumentException(it))
            }
            if (sellerRequired && sellerId == null) {
                return Result.failure(IllegalArgumentException(SELLER_REQUIRED_MESSAGE))
            }
            if (receipt == null) {
                uploadedReceipt = null
                receiptId = null
            } else if (receipt !== uploadedReceipt) {
                receiptId = repository.uploadReceipt(receipt).getOrElse {
                    return Result.failure(Exception("No se pudo subir la foto del comprobante. ${it.message.orEmpty()}".trim(), it))
                }
                uploadedReceipt = receipt
            }
            val newRecord = PaymentRecordRequest(
                orderId = orderId,
                type = payment.type.code,
                cash = payment.cash,
                card = payment.card,
                date = date,
                receiptId = receiptId,
                reference = reference?.trim()?.ifEmpty { null },
                sellerId = sellerId
            )
            repository.registerPaymentRecord(newRecord).getOrElse { return Result.failure(it) }
            newRecord.also { savedPayment = it }
        }
        return repository.confirmDelivery(orderId, record.type, record.date, notes, paymentRecorded = true)
            .recoverCatching { error ->
                throw Exception(
                    "El pago ya quedó registrado, pero no se pudo marcar el pedido como Entregado. " +
                        "Toca Reintentar. (${error.message.orEmpty()})",
                    error
                )
            }
    }
}
