package eu.kanade.presentation.browse

import eu.kanade.tachiyomi.ui.reader.roj.wallCard
import eu.kanade.tachiyomi.ui.reader.roj.WallTheme
import eu.kanade.tachiyomi.ui.reader.roj.WallIcon
import eu.kanade.tachiyomi.ui.reader.roj.LocalWallDesign
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceHealthStatus
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceHealthStore
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.browse.components.BaseSourceItem
import eu.kanade.tachiyomi.ui.browse.source.SourcesViewModel
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceViewModel.Listing
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceSortMode
import eu.kanade.tachiyomi.util.system.LocaleHelper
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.ArrowDownward
import mihon.icons.materialsymbols.rounded.ArrowUpward
import mihon.icons.materialsymbols.rounded.Keep
import mihon.icons.materialsymbols.rounded.SwapCalls
import mihon.icons.materialsymbols.roundedfilled.Keep
import tachiyomi.domain.source.model.Pin
import tachiyomi.domain.source.model.Source
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.ScrollbarLazyColumn
import tachiyomi.presentation.core.components.material.SECONDARY_ALPHA
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.theme.header
import tachiyomi.presentation.core.util.plus
import tachiyomi.source.local.isLocal

@Composable
fun SourcesScreen(
    state: SourcesViewModel.State,
    contentPadding: PaddingValues,
    onClickItem: (Source, Listing) -> Unit,
    onClickPin: (Source) -> Unit,
    onLongClickItem: (Source) -> Unit,
    onOpenSortDialog: () -> Unit = {},
    onToggleReorderMode: () -> Unit = {},
    onMoveUp: (Long) -> Unit = {},
    onMoveDown: (Long) -> Unit = {},
) {
    when {
        state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))
        state.isEmpty -> EmptyScreen(
            stringRes = MR.strings.source_empty_screen,
            modifier = Modifier.padding(contentPadding),
        )
        else -> {
            Box {
            eu.kanade.tachiyomi.ui.reader.roj.RojBackdrop("sources", Modifier.matchParentSize().padding(contentPadding))
            WallTheme("sources") {
            ScrollbarLazyColumn(
                contentPadding = contentPadding + topSmallPaddingValues,
            ) {
                if (state.sortMode != RojSourceSortMode.DEFAULT) {
                    item(key = "roj-sort-status-bar") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.clickable(onClick = onOpenSortDialog),
                                ) {
                                    Icon(
                                        imageVector = MaterialSymbols.Rounded.SwapCalls,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الفرز:") + " " + "${state.sortMode.labelAr}"),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (state.sortMode == RojSourceSortMode.CUSTOM) {
                                    FilledTonalButton(
                                        onClick = onToggleReorderMode,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = if (state.isReorderMode) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل الترتيب")),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                items(
                    items = state.items,
                    contentType = {
                        when (it) {
                            is SourceUiModel.Header -> "header"
                            is SourceUiModel.Item -> "item"
                        }
                    },
                    key = {
                        when (it) {
                            is SourceUiModel.Header -> it.hashCode()
                            is SourceUiModel.Item -> "source-${it.source.key()}"
                        }
                    },
                ) { model ->
                    when (model) {
                        is SourceUiModel.Header -> {
                            SourceHeader(
                                modifier = Modifier.animateItem(),
                                language = model.language,
                            )
                        }
                        is SourceUiModel.Item -> SourceItem(
                            modifier = Modifier.animateItem(),
                            source = model.source,
                            isReorderMode = state.isReorderMode,
                            onClickItem = onClickItem,
                            onLongClickItem = onLongClickItem,
                            onClickPin = onClickPin,
                            onMoveUp = { onMoveUp(model.source.id) },
                            onMoveDown = { onMoveDown(model.source.id) },
                        )
                    }
                }
            }
        }
    }
} } }

@Composable
private fun SourceHeader(
    language: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Text(
        text = LocaleHelper.getSourceDisplayName(language, context),
        modifier = modifier
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        style = MaterialTheme.typography.header,
    )
}

@Composable
private fun SourceItem(
    source: Source,
    isReorderMode: Boolean,
    onClickItem: (Source, Listing) -> Unit,
    onLongClickItem: (Source) -> Unit,
    onClickPin: (Source) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WallTheme("card." + source.id) {
    Box(modifier.fillMaxWidth().wallCard().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))){
    eu.kanade.tachiyomi.ui.reader.roj.RojBackdrop("card."+source.id,Modifier.matchParentSize())
    BaseSourceItem(
        modifier = Modifier.fillMaxWidth(),
        source = source,
        onClickItem = { onClickItem(source, Listing.Popular) },
        onLongClickItem = { onLongClickItem(source) },
        action = {
            val healthMap by RojSourceHealthStore.healthMap.collectAsState()
            val healthStatus = healthMap[source.id]?.status
            if (healthStatus != null && healthStatus != RojSourceHealthStatus.UNKNOWN) {
                val dotColor = when (healthStatus) {
                    RojSourceHealthStatus.HEALTHY -> Color(0xFF4ADE80)
                    RojSourceHealthStatus.SLOW -> Color(0xFFFBBF24)
                    RojSourceHealthStatus.CLOUDFLARE -> Color(0xFFC084FC)
                    RojSourceHealthStatus.ERROR -> Color(0xFFFB7185)
                    RojSourceHealthStatus.UNKNOWN -> Color.Transparent
                }
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(8.dp)
                        .background(dotColor, CircleShape),
                )
            }
            if (isReorderMode) {
                IconButton(onClick = onMoveUp) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.ArrowUpward,
                        contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("رفع لأعلى")),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onMoveDown) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.ArrowDownward,
                        contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خفض لأسفل")),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                if (source.supportsLatest) {
                    TextButton(
                        onClick = { onClickItem(source, Listing.Latest) },
                        shape = if (LocalWallDesign.current == null) CircleShape else MaterialTheme.shapes.small,
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            containerColor = if (LocalWallDesign.current != null) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        ),
                    ) {
                        Text(
                            text = stringResource(MR.strings.latest),
                            style = LocalTextStyle.current.copy(
                                color = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }
                SourcePinButton(
                    isPinned = Pin.Pinned in source.pin,
                    onClick = { onClickPin(source) },
                )
            }
        },
    )
    }
    }
}

@Composable
private fun SourcePinButton(
    isPinned: Boolean,
    onClick: () -> Unit,
) {
    val icon = if (isPinned) MaterialSymbols.RoundedFilled.Keep else MaterialSymbols.Rounded.Keep
    val tint = if (isPinned) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onBackground.copy(
            alpha = SECONDARY_ALPHA,
        )
    }
    val description = if (isPinned) MR.strings.action_unpin else MR.strings.action_pin
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            tint = tint,
            contentDescription = stringResource(description),
        )
    }
}

@Composable
fun SourceOptionsDialog(
    source: Source,
    onClickPin: () -> Unit,
    onClickDisable: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        title = {
            Text(text = source.visualName)
        },
        text = {
            Column {
                val textId = if (Pin.Pinned in source.pin) MR.strings.action_unpin else MR.strings.action_pin
                Text(
                    text = stringResource(textId),
                    modifier = Modifier
                        .clickable(onClick = onClickPin)
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                )
                if (!source.isLocal()) {
                    Text(
                        text = stringResource(MR.strings.action_disable),
                        modifier = Modifier
                            .clickable(onClick = onClickDisable)
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    )
                }
            }
        },
        onDismissRequest = onDismiss,
        confirmButton = {},
    )
}

sealed interface SourceUiModel {
    data class Item(val source: Source) : SourceUiModel
    data class Header(val language: String) : SourceUiModel
}
