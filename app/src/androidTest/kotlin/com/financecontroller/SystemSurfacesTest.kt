package com.financecontroller

import android.Manifest
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.feature.widgets.AgendaWidgetReceiver
import com.financecontroller.feature.widgets.AllocationWidgetReceiver
import com.financecontroller.feature.widgets.BankDraft
import com.financecontroller.feature.widgets.BankPrompt
import com.financecontroller.feature.widgets.RunwayWidgetReceiver
import com.financecontroller.feature.widgets.SafeToSpendWidgetReceiver
import com.financecontroller.feature.widgets.WidgetEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.time.YearMonth
import java.util.regex.Pattern
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the parts of the app that live outside its own activities, on a real system image. */
@RunWith(AndroidJUnit4::class)
class SystemSurfacesTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val entry: WidgetEntryPoint = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)

    @Test
    fun bankPromptSavesTransactionInOneTap() = runBlocking {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val parsed = entry.parser().parse("Bank", "Покупка 349 ₽, PYATEROCHKA. Баланс 15 000 ₽")
        assertNotNull(parsed)
        val draft = BankDraft(
            promptId = 4242,
            amountMinor = parsed!!.amountMinor,
            merchant = parsed.merchant.orEmpty(),
            isIncome = false,
            balanceMinor = parsed.balanceMinor ?: -1,
            impulse = true,
            firstId = "cat-groceries",
            firstLabel = "Groceries",
            secondId = "cat-eating-out",
            secondLabel = "Eating out",
        )
        BankPrompt.show(context, draft, "₽")
        val manager = context.getSystemService(NotificationManager::class.java)
        val posted = waitFor { manager.activeNotifications.firstOrNull { it.id == draft.promptId } }
        assertNotNull("the prompt must be posted", posted)
        assertEquals(3, posted!!.notification.actions.size)

        // Same broadcast the "Groceries" button fires.
        context.sendBroadcast(BankPrompt.actionIntent(context, draft, BankPrompt.ACTION_SAVE, draft.firstId))

        val month = YearMonth.from(entry.time().today())
        val saved = waitFor {
            entry.observeMonth()(month).first().transactions.firstOrNull { it.source == TransactionSource.NOTIFICATION }
        }
        assertNotNull("the tapped category must create a transaction", saved)
        assertEquals(34_900L, saved!!.amountMinor)
        assertEquals("cat-groceries", saved.categoryId)
        assertEquals("PYATEROCHKA", saved.merchant)
        assertTrue(saved.isImpulse)
        assertTrue("the prompt is dismissed after saving", waitFor { manager.activeNotifications.none { it.id == draft.promptId }.takeIf { it } } == true)
    }

    @Test
    fun widgetsRenderOnTheLauncher() = runBlocking {
        val manager = AppWidgetManager.getInstance(context)
        assumeTrue(manager.isRequestPinAppWidgetSupported)
        entry.addTransaction()(type = TransactionType.INCOME, amountMinor = 9_000_00, incomeSource = "Salary")
        entry.addTransaction()(type = TransactionType.EXPENSE, amountMinor = 1_250_00, categoryId = "cat-groceries")

        val receivers = listOf(
            SafeToSpendWidgetReceiver::class.java to "Safe to spend|+ Expense", // the title shows on phones, the buttons on tablets
            RunwayWidgetReceiver::class.java to "Runway",
            AllocationWidgetReceiver::class.java to "Spent in",
            AgendaWidgetReceiver::class.java to "Next 30 days",
        )
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        receivers.forEachIndexed { index, (receiver, _) ->
            var accepted = false
            scenario.onActivity { accepted = manager.requestPinAppWidget(ComponentName(context, receiver), null, null) }
            assertTrue("the launcher must accept the pin request", accepted)
            val confirm = device.wait(Until.findObject(By.text(Pattern.compile("(?i)add( to home screen| automatically)?"))), 8_000)
            screenshot("pin-request-${index + 1}")
            dumpHierarchy("pin-request-${index + 1}")
            confirm?.click()
            Thread.sleep(2_500)
        }
        device.pressHome()
        Thread.sleep(6_000)

        val found = HashSet<String>()
        repeat(5) { page ->
            screenshot("widgets-page-${page + 1}")
            receivers.forEach { (_, marker) ->
                if (marker.split("|").any { device.hasObject(By.textContains(it)) }) found.add(marker)
            }
            // The launcher stays on the page it added last, so the earlier widgets are on the pages before it.
            device.swipe(device.displayWidth / 5, device.displayHeight / 2, device.displayWidth * 4 / 5, device.displayHeight / 2, 20)
            Thread.sleep(1_500)
        }
        val pinned = receivers.count { (receiver, _) -> manager.getAppWidgetIds(ComponentName(context, receiver)).isNotEmpty() }
        assertEquals("every widget must be bound by the launcher", receivers.size, pinned)
        assertEquals("every widget must show its content", receivers.map { it.second }.toSet(), found)
    }

    private fun screenshot(name: String) {
        val directory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(directory).mkdirs()
        device.takeScreenshot(File(directory, "$name.png"))
    }

    private fun dumpHierarchy(name: String) {
        val directory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(directory).mkdirs()
        device.dumpWindowHierarchy(File(directory, "$name.xml"))
    }

    private suspend fun <T : Any> waitFor(timeoutMillis: Long = 10_000, probe: suspend () -> T?): T? {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            probe()?.let { return it }
            Thread.sleep(250)
        }
        return null
    }
}
