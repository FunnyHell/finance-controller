package com.financecontroller.feature.planning

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.feature.transactions.ChoiceRow
import com.financecontroller.feature.transactions.FormDialog
import com.financecontroller.feature.transactions.FormField
import com.financecontroller.feature.transactions.title
import java.util.UUID
import com.financecontroller.core.designsystem.R as Res

/** Colours offered for a category; picked to stay readable on the dark surfaces. */
private val CATEGORY_COLORS = listOf(
    0xFF4CC38AL, 0xFF36C28BL, 0xFF35C9D6L, 0xFF5AA9FFL, 0xFF6F8CFFL, 0xFF8E7CFFL,
    0xFFC792EAL, 0xFFFF4F9AL, 0xFFFF6B6BL, 0xFFFF9F6EL, 0xFFFFB547L, 0xFFE6D36AL,
)

/** Groups shown in the category list, expenses first. */
private val BUCKET_ORDER = listOf(Bucket.VARIABLE, Bucket.FIXED, Bucket.DEBT, Bucket.SAVINGS, Bucket.INCOME)

@Composable
internal fun CategoriesCard(categories: List<Category>, onSave: (Category) -> Unit, onDelete: (String) -> Unit) {
    var editing by remember { mutableStateOf<Category?>(null) }
    var creating by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }

    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle(
            stringResource(Res.string.categories),
            trailing = { PillButton(stringResource(Res.string.action_add), { creating = true }, filled = false, minHeight = 36.dp) },
        )
        val grouped = BUCKET_ORDER.mapNotNull { bucket -> categories.filter { it.bucket == bucket }.takeIf { it.isNotEmpty() }?.let { bucket to it } }
        val visibleGroups = if (expanded) grouped else grouped.take(1)
        visibleGroups.forEach { (bucket, list) ->
            Text(bucket.title(), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim, modifier = Modifier.padding(top = 6.dp))
            list.forEach { category ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { editing = category }.padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(Color(category.colorArgb)))
                    Text(
                        category.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = 12.dp).weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (grouped.size > 1) {
            Text(
                stringResource(if (expanded) Res.string.show_less else Res.string.show_all),
                style = MaterialTheme.typography.labelLarge,
                color = OneUi.Accent,
                modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 8.dp),
            )
        }
    }

    if (creating || editing != null) {
        CategoryDialog(
            category = editing,
            onDismiss = {
                creating = false
                editing = null
            },
            onSave = {
                onSave(it)
                creating = false
                editing = null
            },
            onDelete = { id ->
                onDelete(id)
                editing = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(category: Category?, onDismiss: () -> Unit, onSave: (Category) -> Unit, onDelete: (String) -> Unit) {
    val nameLabel = stringResource(Res.string.field_name)
    val name = remember(category) { FormField(nameLabel, category?.name.orEmpty()) }
    var bucket by remember(category) { mutableStateOf(category?.bucket ?: Bucket.VARIABLE) }
    var color by remember(category) { mutableStateOf(category?.colorArgb ?: CATEGORY_COLORS.first()) }
    val bucketNames = BUCKET_ORDER.associateWith { it.title() }

    FormDialog(
        title = stringResource(if (category == null) Res.string.new_category else Res.string.edit_category),
        fields = listOf(name),
        onDismiss = onDismiss,
        confirmEnabled = name.text.isNotEmpty(),
        onDelete = category?.let { { onDelete(it.id) } },
        onConfirm = {
            onSave(
                Category(
                    id = category?.id ?: "cat-" + UUID.randomUUID().toString(),
                    name = name.text,
                    bucket = bucket,
                    colorArgb = color,
                    sortOrder = category?.sortOrder ?: 0,
                ),
            )
        },
    ) {
        ChoiceRow(stringResource(Res.string.field_bucket), BUCKET_ORDER, bucket, { bucketNames.getValue(it) }) { bucket = it }
        Text(stringResource(Res.string.field_color), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CATEGORY_COLORS.forEach { option ->
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(option))
                        .border(3.dp, if (option == color) OneUi.OnSurface else Color.Transparent, CircleShape)
                        .clickable { color = option },
                )
            }
        }
        if (category != null) {
            Text(stringResource(Res.string.category_delete_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
    }
}
