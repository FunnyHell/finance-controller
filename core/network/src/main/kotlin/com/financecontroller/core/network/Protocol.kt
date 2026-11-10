package com.financecontroller.core.network

import com.financecontroller.core.domain.sync.ChangeRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class ChangeDto(val table: String, val id: String, val hlc: String, val deleted: Boolean, val payload: String) {
    fun toDomain() = ChangeRecord(table, id, hlc, deleted, payload)

    companion object {
        fun from(record: ChangeRecord) = ChangeDto(record.table, record.id, record.hlc, record.deleted, record.payload)
    }
}

@Serializable
internal data class SyncRequest(
    val nodeId: String,
    val name: String,
    /** Highest HLC this node has already received from the peer; the peer answers with newer rows only. */
    val since: String? = null,
    val changes: List<ChangeDto> = emptyList(),
)

@Serializable
internal data class SyncResponse(
    val nodeId: String,
    val name: String,
    val changes: List<ChangeDto> = emptyList(),
)

internal val ProtocolJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal object SyncPorts {
    const val SERVICE_TYPE = "_finance_sync._tcp"
    const val SERVICE_PREFIX = "fc-"
    const val HTTP_FIRST = 48556
    const val HTTP_LAST = 48560
    const val UDP = 48555
    const val BEACON_MAGIC = "FCSYNC1"
}
