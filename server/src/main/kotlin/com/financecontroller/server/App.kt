package com.financecontroller.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing

const val MAX_BODY_BYTES = 32L * 1024 * 1024
const val MAX_FIELD = 128
const val MAX_PAYLOAD = 256 * 1024
const val MAX_CHANGES_PER_REQUEST = 20_000

/** Идентификатор хранилища: 64 hex-символа (SHA-256 от ключа сопряжения, считается на устройстве). */
private val VAULT_FORMAT = Regex("^[0-9a-f]{64}$")

fun Application.syncModule(store: VaultStore, version: String) {
    routing {
        get("/health") { call.respondText("ok") }
        get("/version") { call.respondText(version) }
        post("/v1/sync") {
            val vault = call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")?.trim()
            if (vault == null || !VAULT_FORMAT.matches(vault)) {
                call.respond(HttpStatusCode.Unauthorized)
                return@post
            }
            val length = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            if (length == null || length > MAX_BODY_BYTES) {
                call.respond(HttpStatusCode.PayloadTooLarge)
                return@post
            }
            val request = runCatching { ProtocolJson.decodeFromString(SyncRequest.serializer(), call.receiveText()) }.getOrNull()
            if (request == null || request.since < 0 || !valid(request)) {
                call.respond(HttpStatusCode.BadRequest)
                return@post
            }
            val response = try {
                store.sync(vault, request.since, request.changes)
            } catch (full: LimitExceededException) {
                call.respond(HttpStatusCode.InsufficientStorage, full.message.orEmpty())
                return@post
            }
            call.respondText(ProtocolJson.encodeToString(SyncResponse.serializer(), response), ContentType.Application.Json)
        }
    }
}

private fun valid(request: SyncRequest): Boolean =
    request.changes.size <= MAX_CHANGES_PER_REQUEST && request.changes.all {
        it.table.isNotEmpty() && it.table.length <= MAX_FIELD && it.id.isNotEmpty() && it.id.length <= MAX_FIELD &&
            it.hlc.isNotEmpty() && it.hlc.length <= MAX_FIELD && it.payload.length <= MAX_PAYLOAD
    }
