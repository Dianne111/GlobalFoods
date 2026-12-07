package com.globalfoods.project.sharedlogic.network.auth

/**
 * Rol con el que inició sesión el usuario (campo tipoUsuario del login). Los permisos siguen la
 * matriz de permisos (Tabla 2) y los casos de uso del documento corregido.
 */
enum class UserRole {
    /** Personal administrativo: supervisa, cancela pedidos, administra clientes y registra cierres. */
    Administrator,
    /** Asesora de ventas (en la base de datos: Empleado / Vendedor). */
    Seller,
    /** Repartidor / chofer: lleva los pedidos a domicilio y cobra al entregar (CU-10). */
    DeliveryDriver,
    Client;

    /**
     * Puede registrar el pago de algún pedido (CU-11): la asesora, el repartidor al entregar y el
     * personal administrativo. Qué pedidos puede cobrar cada uno lo decide awaitsPaymentBy.
     */
    val canRegisterPayment: Boolean get() = this != Client

    /** Consultar productos y existencias (CU-04): la asesora y el administrador (inventario en Inicio). */
    val canSeeInventory: Boolean get() = this == Seller || this == Administrator

    /**
     * Registrar pedidos (CU-05): la asesora y el cliente (este, solo los suyos). El administrador también,
     * por decisión del equipo (la Tabla 2 del documento no lo incluye).
     */
    val canCreateOrders: Boolean get() = this == Seller || this == Client || this == Administrator

    /** Modificar pedidos (CU-06): solo la asesora. */
    val canEditOrders: Boolean get() = this == Seller

    /** Cancelar es una baja lógica (Estatus 5) que hacen la asesora y el personal administrativo (CU-07). */
    val canCancelOrders: Boolean get() = this == Seller || this == Administrator

    /** Consultar clientes y su historial (CU-03, CU-14): la asesora y el personal administrativo. */
    val canSeeClients: Boolean get() = this == Seller || this == Administrator

    /**
     * Alta, edición y baja de clientes y de sus sucursales: solo personal administrativo
     * (RN-18, CU-16 a CU-22). La asesora solo los consulta (CU-03).
     */
    val canManageClients: Boolean get() = this == Administrator

    /** El cliente administra sus propias sucursales desde su pestaña Sucursales. */
    val canManageOwnBranches: Boolean get() = this == Client

    /** Corregir el asesor de ventas y el repartidor de un pedido Entregado (sección 2.4): solo el administrador. */
    val canAssignOrders: Boolean get() = this == Administrator

    /** Iniciar el reparto y registrar el resultado de la entrega (CU-10): solo el repartidor. */
    val canDeliverOrders: Boolean get() = this == DeliveryDriver

    companion object {
        /** Se muestra en el login cuando la API manda un rol que la app no maneja. */
        const val INVALID_ROLE_MESSAGE = "Tu usuario no tiene un rol válido. Comunícate con el administrador."

        /**
         * Compara sin importar mayúsculas ni espacios. Devuelve null si la API no manda el rol o manda
         * uno que la app no maneja (Almacén, Reporte o el bot); en ese caso no se permite iniciar sesión.
         */
        fun fromApi(value: String?): UserRole? = when (value?.trim()?.lowercase()) {
            "administrador", "admin", "administrator" -> Administrator
            "vendedor", "empleado", "asesorventas" -> Seller
            "repartidor" -> DeliveryDriver
            "cliente" -> Client
            else -> null
        }
    }
}
