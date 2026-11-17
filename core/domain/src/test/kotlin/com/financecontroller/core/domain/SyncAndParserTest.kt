package com.financecontroller.core.domain

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.parser.AccountMatcher
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.parser.BankNotificationParser
import com.financecontroller.core.domain.sankey.SankeyGraphBuilder
import com.financecontroller.core.domain.sankey.SankeyLayoutEngine
import com.financecontroller.core.domain.sankey.SankeyLayoutParams
import com.financecontroller.core.domain.sync.Hlc
import com.financecontroller.core.domain.sync.HybridLogicalClock
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncAndParserTest {

    @Test
    fun hlcIsMonotonicWhenWallClockGoesBack() {
        var wall = 1_000L
        val clock = HybridLogicalClock("a", { wall })
        val first = clock.tick()
        wall = 500L
        val second = clock.tick()
        val third = clock.tick()
        assertTrue(second > first)
        assertTrue(third > second)
        assertTrue(second.encode() > first.encode())
        assertTrue(third.encode() > second.encode())
    }

    @Test
    fun hlcReceiveOrdersAfterRemote() {
        val clock = HybridLogicalClock("a", { 1_000L })
        val remote = Hlc(5_000, 7, "b")
        val merged = clock.receive(remote)
        assertTrue(merged > remote)
        assertTrue(clock.tick() > merged)
        assertEquals(remote, Hlc.parse(remote.encode()))
        assertTrue(Hlc.ZERO < merged.encode())
    }

    private val parser = BankNotificationParser()

    @Test
    fun parsesRussianPurchaseWithBalance() {
        val parsed = parser.parse("Банк", "Покупка 1 234,56 ₽, MAGNIT. Баланс 12 300 ₽")
        assertNotNull(parsed)
        assertEquals(123_456L, parsed!!.amountMinor)
        assertEquals("MAGNIT", parsed.merchant)
        assertEquals(1_230_000L, parsed.balanceMinor)
        assertEquals(false, parsed.isIncome)
    }

    @Test
    fun skipsCardMaskBeforeAmount() {
        val parsed = parser.parse(null, "Покупка, карта *1234. 349 RUB. PYATEROCHKA. Доступно 15 000 RUB")
        assertNotNull(parsed)
        assertEquals(34_900L, parsed!!.amountMinor)
        assertEquals(1_500_000L, parsed.balanceMinor)
    }

    @Test
    fun parsesEnglishPurchaseAndIncome() {
        val purchase = parser.parse(null, "Purchase of \$12.50 at Coffee House. Available balance \$1,204.10")
        assertNotNull(purchase)
        assertEquals(1_250L, purchase!!.amountMinor)
        assertEquals("Coffee House", purchase.merchant)
        assertEquals(120_410L, purchase.balanceMinor)

        val income = parser.parse(null, "Зачисление 5 000 ₽ от Ивана И.")
        assertNotNull(income)
        assertEquals(500_000L, income!!.amountMinor)
        assertTrue(income.isIncome)
    }

    @Test
    fun parsesSberStyleShortCurrency() {
        val parsed = parser.parse(null, "VISA1234 12:34 Покупка 450р Пятёрочка Баланс: 1234.56р")
        assertNotNull(parsed)
        assertEquals(45_000L, parsed!!.amountMinor)
        assertEquals("Пятёрочка", parsed.merchant)
        assertEquals(123_456L, parsed.balanceMinor)
    }

    @Test
    fun parsesSignedIncomeAndTitleSplit() {
        val income = parser.parse("Яндекс Банк", "+5 000 ₽ от Ивана И.")
        assertNotNull(income)
        assertEquals(500_000L, income!!.amountMinor)
        assertTrue(income.isIncome)

        val purchase = parser.parse("Покупка, карта *1234", "450 ₽, Магазин. Доступно 1 234 ₽")
        assertNotNull(purchase)
        assertEquals(45_000L, purchase!!.amountMinor)
        assertEquals(false, purchase.isIncome)

        val incoming = parser.parse("Альфа-Банк", "Вам перевели 1 000 ₽ от Анны")
        assertNotNull(incoming)
        assertTrue(incoming!!.isIncome)
    }

    @Test
    fun readsCardEnding() {
        assertEquals("1234", parser.parse("Покупка, карта *1234", "450 ₽, Магазин")!!.cardDigits)
        assertEquals("5678", parser.parse(null, "MIR-5678 12:34 Покупка 450р Пятёрочка")!!.cardDigits)
        assertEquals(null, parser.parse(null, "Покупка 1 234,56 ₽, MAGNIT. Баланс 12 300 ₽")!!.cardDigits)
    }

    @Test
    fun picksAccountByCardThenAppThenDefault() {
        val salary = Account("a1", "Зарплатная", AccountType.CARD, 0, cardDigits = "1234, 9999", bankPackage = "ru.sberbankmobile")
        val tbank = Account("a2", "Т-Банк", AccountType.CARD, 0, bankPackage = "com.idamob.tinkoff.android")
        val cash = Account("a3", "Наличные", AccountType.CASH, 0)
        val accounts = listOf(salary, tbank, cash)
        val settings = AppSettings(defaultAccountId = "a3", defaultIncomeAccountId = "a1")
        val purchase = parser.parse("Покупка, карта *9999", "450 ₽, Магазин")!!
        assertEquals("a1", AccountMatcher.match(accounts, purchase, "com.idamob.tinkoff.android", settings)!!.id)
        val noCard = parser.parse(null, "Покупка 450 ₽, Магазин")!!
        assertEquals("a2", AccountMatcher.match(accounts, noCard, "com.idamob.tinkoff.android", settings)!!.id)
        assertEquals("a3", AccountMatcher.match(accounts, noCard, "com.unknown.bank", settings)!!.id)
        val income = parser.parse(null, "Зачисление 5 000 ₽ от Ивана")!!
        assertEquals("a1", AccountMatcher.match(accounts, income, "com.unknown.bank", settings)!!.id)
    }

    @Test
    fun ignoresUnrelatedNotifications() {
        assertNull(parser.parse("Chat", "See you at 5 tomorrow"))
        assertNull(parser.parse(null, null))
    }

    @Test
    fun amountNormalisation() {
        assertEquals(150_000L, BankNotificationParser.parseAmount("1.500"))
        assertEquals(45_050L, BankNotificationParser.parseAmount("450.5"))
        assertEquals(123_456L, BankNotificationParser.parseAmount("1,234.56"))
    }

    @Test
    fun sankeyLayoutFollowsScaleAndColumnFormulas() {
        val accounts = listOf(Account("card", "Card", AccountType.CARD, 0))
        val categories = listOf(
            Category("rent", "Rent", Bucket.FIXED, 0xFF000000, 0),
            Category("food", "Groceries", Bucket.VARIABLE, 0xFF000000, 1),
        )
        val tx = listOf(
            Transaction("1", TransactionType.INCOME, 100_000, "card", timestamp = 0, incomeSource = "Salary"),
            Transaction("2", TransactionType.EXPENSE, 40_000, "card", categoryId = "rent", timestamp = 0),
            Transaction("3", TransactionType.EXPENSE, 20_000, "card", categoryId = "food", timestamp = 0),
            Transaction("4", TransactionType.EXPENSE, 10_000, "card", categoryId = "food", timestamp = 0, isImpulse = true),
        )
        val graph = SankeyGraphBuilder.build(tx, accounts, categories)
        assertEquals(7, graph.nodes.size)
        val params = SankeyLayoutParams(1000f, 600f, 20f, 20f, 10f, 10f, 24f, 12f, 16f)
        val layout = SankeyLayoutEngine.layout(graph, params)

        // Widest column is a single node of 100 000 over 580 px of usable height.
        assertEquals(580f / 100_000f, layout.scale, 1e-6f)
        val account = layout.nodes.first { it.node.rank == 1 }
        assertEquals(100_000L, account.valueMinor)
        assertEquals(20f + (960f - 24f) / 3f, account.x, 0.01f)
        val lastColumnX = layout.nodes.first { it.node.rank == 3 }.x
        assertEquals(20f + 936f, lastColumnX, 0.01f)

        layout.ribbons.forEach { ribbon ->
            assertEquals(ribbon.link.valueMinor * layout.scale, ribbon.thickness, 1e-3f)
            assertTrue(ribbon.contains((ribbon.srcX + ribbon.dstX) / 2f, (ribbon.srcY + ribbon.dstY) / 2f + ribbon.thickness / 2f))
        }
        // Ribbons leaving a node stack without overlapping.
        val outgoing = layout.ribbons.filter { it.link.sourceId == account.node.id }.sortedBy { it.srcY }
        assertEquals(2, outgoing.size)
        assertTrue(abs(outgoing[0].srcY + outgoing[0].thickness - outgoing[1].srcY) < 0.01f)

        val connected = SankeyLayoutEngine.connectedLinks(graph, "leaf:rent")
        assertEquals(3, connected.size)
    }
}
