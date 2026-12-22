package com.financecontroller.server

import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import java.io.File

/**
 * Облачный сервер синхронизации Finance Controller.
 * Настройка через переменные окружения: PORT (8080), DATA_DIR (/data), MAX_VAULTS (1000), MAX_ROWS_PER_VAULT (500000), APP_VERSION.
 */
fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val dataDir = File(System.getenv("DATA_DIR") ?: "/data").also { it.mkdirs() }
    val limits = VaultStore.Limits(
        maxVaults = System.getenv("MAX_VAULTS")?.toIntOrNull() ?: 1000,
        maxRowsPerVault = System.getenv("MAX_ROWS_PER_VAULT")?.toIntOrNull() ?: 500_000,
    )
    val version = System.getenv("APP_VERSION") ?: "dev"
    val store = VaultStore(File(dataDir, "sync.db"), limits)
    Runtime.getRuntime().addShutdownHook(Thread { store.close() })
    println("Finance Controller sync server $version on :$port, data in $dataDir")
    embeddedServer(CIO, port = port, host = "0.0.0.0") { syncModule(store, version) }.start(wait = true)
}
