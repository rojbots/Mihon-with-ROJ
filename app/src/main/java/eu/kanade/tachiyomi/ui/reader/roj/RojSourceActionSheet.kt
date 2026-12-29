// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import mihon.icons.materialsymbols.rounded.Schedule
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.ArrowUpward
import mihon.icons.materialsymbols.rounded.Block
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Delete
import mihon.icons.materialsymbols.rounded.Keep
import mihon.icons.materialsymbols.rounded.TravelExplore
import mihon.icons.materialsymbols.rounded.Public
import mihon.icons.materialsymbols.rounded.Settings
import mihon.icons.materialsymbols.rounded.Palette
import mihon.icons.materialsymbols.rounded.SwapCalls
import mihon.icons.materialsymbols.rounded.Verified
import mihon.icons.materialsymbols.roundedfilled.Favorite
import mihon.icons.materialsymbols.roundedfilled.Keep
import tachiyomi.domain.source.model.Pin
import tachiyomi.domain.source.model.Source
import tachiyomi.source.local.isLocal

@Composable
fun RojSourceActionSheet(
    source: Source,
    versionName: String?,
    sourceCount:Int,
    onRemove:()->Unit,
    hasWebView: Boolean,
    hasExtensionDetails: Boolean,
    onOpenSettings: () -> Unit,
    onOpenLatest: () -> Unit,
    onOpenPopular: () -> Unit,
    onOpenWebView: () -> Unit,
    onClearCookies: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveToTop: () -> Unit,
    onOpenExtensionDetails: () -> Unit,
    onDisable: () -> Unit,
    onDismiss: () -> Unit,
) {
    var editCard by remember(source.id) { mutableStateOf(false) }
    if (editCard) {
        WallEditor("card." + source.id, (rojLabel("بطاقة") + " ") + source.name, { editCard = false })
        return
    }
    val isPinned = Pin.Pinned in source.pin
    var confirm by remember(source.id){mutableIntStateOf(0)}
    if(confirm!=0) AlertDialog(
        onDismissRequest={confirm=0},
        title={Text(if(confirm==1)rojLabel("حذف الإضافة؟") else rojLabel("مسح جلسة الموقع؟"))},
        text={Text(if(confirm==1)(rojLabel("سيُزال من الجهاز ملحق") + " ")+source.name+(" " + rojLabel("بكل مصادره ("))+sourceCount+rojLabel("). لإخفاء مصدر واحد فقط اختر تعطيل المصدر.") else rojLabel("قد تحتاج إلى تسجيل الدخول مجددًا."))},
        confirmButton={TextButton({val action=confirm;confirm=0;if(action==1)onRemove() else onClearCookies()}){Text(if(confirm==1)rojLabel("حذف الإضافة") else rojLabel("مسح"),color=MaterialTheme.colorScheme.error)}},
        dismissButton={TextButton({confirm=0}){Text(rojLabel("إلغاء"))}}
    )
    if(confirm!=0)return

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = source.visualName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!versionName.isNullOrBlank()) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الإصدار") + " " + "$versionName"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val health = RojSourceHealthStore.get(source.id)
                if (health != null && health.status != RojSourceHealthStatus.UNKNOWN) {
                    val healthColor = when (health.status) {
                        RojSourceHealthStatus.HEALTHY -> Color(0xFF4ADE80)
                        RojSourceHealthStatus.SLOW -> Color(0xFFFBBF24)
                        RojSourceHealthStatus.CLOUDFLARE -> Color(0xFFC084FC)
                        RojSourceHealthStatus.ERROR -> Color(0xFFFB7185)
                        RojSourceHealthStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val latencyNote = if (health.lastLatencyMs > 0L) " (${health.lastLatencyMs} ms)" else ""
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الحالة:") + " " + "${health.status.labelAr}" + "$latencyNote"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = healthColor,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SourceActionRow(
                    icon = MaterialSymbols.Rounded.Palette,
                    title = rojLabel("تخصيص البطاقة"),
                    subtitle = rojLabel("مظهرها في قائمة المصادر"),
                    onClick = { editCard = true },
                )
                if (!source.isLocal()) {
                    SourceActionRow(
                        icon = MaterialSymbols.Rounded.Settings,
                        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات المصدر")),
                        subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خيارات الإضافة والاتصال")),
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = onOpenSettings,
                    )
                }

                if (source.supportsLatest) {
                    SourceActionRow(
                        icon = MaterialSymbols.Rounded.Schedule,
                        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح الأحدث مباشرة")),
                        subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الانتقال السريع لأحدث الأعمال المضافة")),
                        onClick = onOpenLatest,
                    )
                }

                SourceActionRow(
                    icon = MaterialSymbols.RoundedFilled.Favorite,
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح الأكثر شعبية")),
                    subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تصفح الأعمال الأعلى تقييماً في هذا المصدر")),
                    onClick = onOpenPopular,
                )

                if (hasWebView) {
                    SourceActionRow(
                        icon = MaterialSymbols.Rounded.Public,
                        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح في المتصفح (WebView)")),
                        subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح الموقع وتسجيل الدخول")),
                        onClick = onOpenWebView,
                    )
                    SourceActionRow(
                        icon = MaterialSymbols.Rounded.Delete,
                        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مسح الكوكيز لهذا المصدر فقط")),
                        subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تسجيل الخروج ومسح بيانات الجلسة")),
                        onClick = {confirm=2},
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                SourceActionRow(
                    icon = if (isPinned) MaterialSymbols.RoundedFilled.Keep else MaterialSymbols.Rounded.Keep,
                    title = if (isPinned) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء التثبيت")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تثبيت المصدر في الأعلى")),
                    subtitle = if (isPinned) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إزالة من قسم المصادر المثبتة")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة إلى قسم المثبتة للوصول السريع")),
                    onClick = onTogglePin,
                )

                SourceActionRow(
                    icon = MaterialSymbols.Rounded.ArrowUpward,
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("رفع للقمة (ترتيب مخصص)")),
                    subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("وضع هذا المصدر في أول القائمة وتفعيل الترتيب المخصص")),
                    onClick = onMoveToTop,
                )

                if (hasExtensionDetails) {
                    SourceActionRow(
                        icon = MaterialSymbols.Rounded.TravelExplore,
                        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تفاصيل الإضافة والتحديث")),
                        subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إدارة الإضافة، الثقة، والتحديثات")),
                        onClick = onOpenExtensionDetails,
                    )
                }

                if(hasExtensionDetails && !source.isLocal()) SourceActionRow(
                    icon=MaterialSymbols.Rounded.Delete,
                    title=if(sourceCount>1)rojLabel("حذف الإضافة بكل مصادرها") else rojLabel("حذف المصدر"),
                    subtitle=rojLabel("إلغاء تثبيت الإضافة من الجهاز"),
                    accent=MaterialTheme.colorScheme.error,
                    onClick={confirm=1}
                )
                if (!source.isLocal()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    SourceActionRow(
                        icon = MaterialSymbols.Rounded.Block,
                        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعطيل المصدر")),
                        subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إخفاء هذا المصدر من قائمة التصفح")),
                        accent = MaterialTheme.colorScheme.error,
                        onClick = onDisable,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق")))
            }
        },
    )
}

@Composable
private fun SourceActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if(accent!=MaterialTheme.colorScheme.onSurface) Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun RojSourceSortDialog(
    currentMode: RojSourceSortMode,
    onSelectMode: (RojSourceSortMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.SwapCalls,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فرز وترتيب المصادر")), fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RojSourceSortMode.entries.forEach { mode ->
                    val selected = mode == currentMode
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            Color.Transparent
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectMode(mode)
                                onDismiss()
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = mode.labelAr,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            if (selected) {
                                Icon(
                                    imageVector = MaterialSymbols.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ملاحظة: عند اختيار «ترتيب مخصص» ستظهر لك أسهم ▲ ▼ بجانب كل مصدر لترتيب مصادرك بحرية تامة.")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق")))
            }
        },
    )
}
