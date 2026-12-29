// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown

@Composable internal fun Group(
    title: String,
    summary: String,
    initial: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initial) }
    ListItem(
        headlineContent = {
            Text(title, color = if (expanded) MaterialTheme.colorScheme.primary else LocalContentColor.current)
        },
        supportingContent = { Text(summary, style = MaterialTheme.typography.bodySmall) },
        trailingContent = {
            Icon(
                MaterialSymbols.Rounded.KeyboardArrowDown,
                null,
                Modifier.graphicsLayer {
                    rotationZ =
                        if (expanded) 180f else 0f
                },
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.semantics { stateDescription = if (expanded) rojLabel("مفتوح") else rojLabel("مغلق") }.clickable {
            expanded =
                !expanded
        },
    )
    if (expanded) Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), content = content)
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable internal fun <T> Choices(title: String, value: T, choices: Map<T, String>, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Text(title, Modifier.weight(1f))
            Text(choices[value] ?: rojLabel("اختر"), style = MaterialTheme.typography.labelLarge)
            Icon(MaterialSymbols.Rounded.KeyboardArrowDown, null)
        }
        DropdownMenu(open, { open = false }) {
            choices.forEach { (key, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    trailingIcon = { if (key == value) Icon(MaterialSymbols.Rounded.Check, rojLabel("محدد")) },
                    onClick = {
                        open = false
                        select(key)
                    },
                )
            }
        }
    }
}

internal fun List<String>.indexed() = indices.associateWith { this[it] }

@Composable internal fun SortMenu(v: GalleryState, onSelect: () -> Unit) {
    val f = v.filter
    val sources = v.shelf.selected(f, v.hide)
    val hasQuery = f.terms(v.shelf.aliases).isNotEmpty()
    val choices = sortOptions(sources, hasQuery)
    Choices(rojLabel("الترتيب"), f.order, choices) {
        v.filter = f.copy(sort = it.id)
        onSelect()
    }
    if (f.order != Sort.DEFAULT && f.order in choices && sources.any { it.command(f.order, hasQuery) == null }) Note(rojLabel("يُرتّب التطبيق الصور التي جُلبت حتى الآن."))
    if (f.order !in choices) Note(rojLabel("الترتيب السابق غير متاح هنا. اختر ترتيبًا جديدًا."))
}
