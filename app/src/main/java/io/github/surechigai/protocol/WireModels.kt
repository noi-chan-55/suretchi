package io.github.surechigai.protocol

import io.github.surechigai.core.MeshConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A post or reply as it travels between devices (spec 4.1). */
@Serializable
data class WireMessage(
    val ver: Int = MeshConfig.PROTOCOL_VERSION,
    val id: String,
    /** 0 = post, 1 = reply */
    val type: Int,
    val parentId: String? = null,
    val authorId: String,
    val nick: String,
    val body: String,
    /** UTC epoch seconds */
    val createdAt: Long,
    /** Signature over the fields above `hops`. Empty until signing is implemented. */
    val sig: String = "",
    /** Number of relays. Not covered by the signature. */
    val hops: Int = 0,
) {
    companion object {
        const val TYPE_POST = 0
        const val TYPE_REPLY = 1
    }
}

/** "Received" notification (spec 4.2). Carries no nickname or device info. */
@Serializable
data class WireAck(
    val ver: Int = MeshConfig.PROTOCOL_VERSION,
    val ackId: String,
    val messageId: String,
    val receiverId: String,
    /** UTC epoch seconds */
    val ackedAt: Long,
)

/**
 * One request or response of the sync protocol. A single envelope type keeps the JSON
 * easy to read in logs and lets new fields be added without breaking old peers.
 */
@Serializable
data class SyncFrame(
    val t: String,
    val ver: Int = MeshConfig.PROTOCOL_VERSION,
    /** Advertised token of the sender (client only), so the server can recognise the peer. */
    val tok: String? = null,
    val ids: List<String> = emptyList(),
    val ackIds: List<String> = emptyList(),
    val want: List<String> = emptyList(),
    val wantAcks: List<String> = emptyList(),
    val messages: List<WireMessage> = emptyList(),
    val acks: List<WireAck> = emptyList(),
) {
    companion object {
        const val HELLO = "hello"
        const val HELLO_OK = "hello_ok"
        const val PUSH = "push"
        const val PUSH_OK = "push_ok"
        const val ERROR = "error"
    }
}

val WireJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}
