package com.financecontroller.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Одна изменённая строка. Сервер не расшифровывает [payload]: это шифротекст, он видит только служебные поля. */
@Serializable
data class Change(val table: String, val id: String, val hlc: String, val deleted: Boolean, val payload: String)

@Serializable
data class SyncRequest(
    val nodeId: String = "",
    /** Курсор сервера, полученный в прошлом ответе; 0 — отдать всё. */
    val since: Long = 0,
    val changes: List<Change> = emptyList(),
)

@Serializable
data class SyncResponse(
    val cursor: Long,
    val changes: List<Change>,
    /** true, если отдана не вся разница: клиенту нужно повторить запрос с новым курсором. */
    val more: Boolean = false,
)

val ProtocolJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
