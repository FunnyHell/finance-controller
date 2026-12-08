package com.financecontroller.feature.transactions

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Emoji offered as account icons. */
val ACCOUNT_EMOJI = listOf("💳", "💵", "🏦", "🐷", "💰", "🪙", "💎", "📱", "🛒", "✈️", "🏠", "🚗", "🎓", "❤️", "⭐", "🌿")

/** Circle colours offered for accounts. */
val ACCOUNT_COLORS = listOf(
    0xFF2D7BFFL, 0xFF36C28BL, 0xFFFFB547L, 0xFFFF5C5CL, 0xFF8E7CFFL, 0xFFFF4F9AL,
    0xFF35C9D6L, 0xFF6F8CFFL, 0xFFFF9F6EL, 0xFF9BA1ABL,
)

/** Pictures chosen for accounts live in app storage; the account keeps "img:<file name>". */
object AccountImages {
    private const val PREFIX = "img:"
    private const val DIR = "account_icons"
    private const val SIZE = 256

    fun isImage(icon: String?): Boolean = icon?.startsWith(PREFIX) == true

    fun file(context: Context, icon: String): File = File(File(context.filesDir, DIR), icon.removePrefix(PREFIX))

    /** Copies a picked picture as a small square PNG and returns the icon value, or null if it cannot be read. */
    suspend fun import(context: Context, uri: Uri, accountId: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= SIZE && bounds.outHeight / (sample * 2) >= SIZE) sample *= 2
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            val side = minOf(decoded.width, decoded.height)
            val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
            val scaled = Bitmap.createScaledBitmap(square, SIZE, SIZE, true)
            val name = "$accountId-${System.currentTimeMillis()}.png"
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            File(dir, name).outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            PREFIX + name
        }.getOrNull()
    }

    /** Removes a picture that is no longer used. */
    fun delete(context: Context, icon: String?) {
        if (isImage(icon)) runCatching { file(context, icon!!).delete() }
    }
}

fun defaultAccountColor(type: AccountType): Long = when (type) {
    AccountType.CARD -> 0xFF2D7BFFL
    AccountType.CASH -> 0xFF36C28BL
    AccountType.SAVINGS -> 0xFF35C9D6L
    AccountType.CREDIT -> 0xFFFF5C5CL
}

/** The account's picture, emoji or first letter on its colour. */
@Composable
fun AccountIcon(account: Account, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    AccountIcon(account.icon, account.colorArgb ?: defaultAccountColor(account.type), account.name, modifier, size)
}

@Composable
fun AccountIcon(icon: String?, colorArgb: Long, name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, icon) {
        value = if (AccountImages.isImage(icon)) {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(AccountImages.file(context, icon!!).path)?.asImageBitmap() }.getOrNull()
            }
        } else {
            null
        }
    }
    Box(
        modifier.size(size).clip(CircleShape).background(Color(colorArgb).copy(alpha = 0.25f)),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        when {
            bitmap != null -> Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            icon != null && !AccountImages.isImage(icon) -> Text(icon, fontSize = (size.value * 0.5f).sp)
            else -> Text(name.take(1).uppercase(), fontSize = (size.value * 0.42f).sp, color = Color(colorArgb))
        }
    }
}
