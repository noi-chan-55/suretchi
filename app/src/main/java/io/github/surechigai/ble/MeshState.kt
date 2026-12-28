package io.github.surechigai.ble

/** Snapshot of the mesh, shared by the service, its notification and the UI. */
data class MeshState(
    val mode: Mode = Mode.STOPPED,
    val nearbyCount: Int = 0,
    val wifiAwareActive: Boolean = false,
) {
    enum class Mode {
        /** Service not running. */
        STOPPED,

        /** Starting up (waiting for GATT server, etc.). */
        STARTING,

        /** Advertising + scanning + serving via BLE only. */
        BROADCASTING,

        /** Hybrid mesh: BLE advertising/serving + Wi-Fi Aware (NAN) simultaneous transport. */
        HYBRID,

        /** Device cannot advertise: scan and connect only (spec 2). */
        RECEIVE_ONLY,

        BLUETOOTH_OFF,
        PERMISSION_MISSING,
    }

    val isActive: Boolean get() = mode == Mode.BROADCASTING || mode == Mode.HYBRID || mode == Mode.RECEIVE_ONLY
    val isHybrid: Boolean get() = mode == Mode.HYBRID
}
