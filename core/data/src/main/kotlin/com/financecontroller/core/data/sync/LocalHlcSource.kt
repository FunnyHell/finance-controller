package com.financecontroller.core.data.sync

import android.content.Context
import com.financecontroller.core.domain.sync.Hlc
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.sync.HybridLogicalClock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Device-local HLC. The node id and the last issued timestamp survive process restarts. */
@Singleton
class LocalHlcSource @Inject constructor(
    @ApplicationContext context: Context,
) : HlcSource {

    private val prefs = context.getSharedPreferences("hlc", Context.MODE_PRIVATE)

    override val nodeId: String = prefs.getString(KEY_NODE, null) ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
        prefs.edit().putString(KEY_NODE, it).apply()
    }

    private val clock = HybridLogicalClock(
        nodeId = nodeId,
        wallClock = { System.currentTimeMillis() },
        initial = prefs.getString(KEY_LAST, null)?.let(Hlc::parse),
    )

    override fun next(): String = clock.tick().encode().also(::persist)

    override fun observe(remote: String) {
        val parsed = Hlc.parse(remote) ?: return
        persist(clock.receive(parsed).encode())
    }

    override fun current(): String = clock.current().encode()

    private fun persist(encoded: String) {
        prefs.edit().putString(KEY_LAST, encoded).apply()
    }

    private companion object {
        const val KEY_NODE = "node_id"
        const val KEY_LAST = "last_hlc"
    }
}
