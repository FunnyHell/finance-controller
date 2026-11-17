package com.financecontroller.feature.widgets

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.FinanceTheme
import com.financecontroller.core.designsystem.Haptics
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.feature.transactions.QuickEntryContent
import dagger.hilt.android.AndroidEntryPoint

/**
 * Transparent floating entry point used by widgets, the quick settings tile and the bank
 * notification prompt. The keypad is on screen as soon as the window appears.
 */
@AndroidEntryPoint
class QuickEntryActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Haptics(this).click()
        val type = runCatching { TransactionType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }
            .getOrDefault(TransactionType.EXPENSE)
        val source = runCatching { TransactionSource.valueOf(intent.getStringExtra(EXTRA_SOURCE).orEmpty()) }
            .getOrDefault(TransactionSource.WIDGET)
        val presetAmount = intent.getLongExtra(EXTRA_AMOUNT, 0L).takeIf { it > 0 }
        val presetMerchant = intent.getStringExtra(EXTRA_MERCHANT)
        val promptId = intent.getIntExtra(EXTRA_PROMPT_ID, 0)
        val presetAccount = intent.getStringExtra(EXTRA_ACCOUNT)

        setContent {
            FinanceTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    OneUiCard(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(8.dp)
                            .widthIn(max = 480.dp)
                            .fillMaxWidth()
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                        color = OneUi.Background,
                        contentPadding = PaddingValues(vertical = 10.dp),
                    ) {
                        QuickEntryContent(
                            initialType = type,
                            source = source,
                            presetAmountMinor = presetAmount,
                            presetMerchant = presetMerchant,
                            presetAccountId = presetAccount,
                            onSaved = {
                                if (promptId != 0) BankPrompt.dismiss(this@QuickEntryActivity, promptId)
                                finish()
                            },
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_TYPE = "type"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_AMOUNT = "amount_minor"
        private const val EXTRA_MERCHANT = "merchant"
        private const val EXTRA_PROMPT_ID = "prompt_id"
        private const val EXTRA_ACCOUNT = "account_id"

        fun intent(
            context: Context,
            type: TransactionType,
            source: TransactionSource = TransactionSource.WIDGET,
            amountMinor: Long? = null,
            merchant: String? = null,
            promptId: Int = 0,
            accountId: String? = null,
        ): Intent = Intent(context, QuickEntryActivity::class.java)
            .setAction("com.financecontroller.QUICK_ENTRY.${type.name}.$promptId")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_TYPE, type.name)
            .putExtra(EXTRA_SOURCE, source.name)
            .putExtra(EXTRA_AMOUNT, amountMinor ?: 0L)
            .putExtra(EXTRA_MERCHANT, merchant)
            .putExtra(EXTRA_PROMPT_ID, promptId)
            .putExtra(EXTRA_ACCOUNT, accountId)
    }
}
