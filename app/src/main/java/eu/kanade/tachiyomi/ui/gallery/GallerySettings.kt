// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable internal fun Settings(v: GalleryState, connect: () -> Unit) {
    val s = v.shelf
    var block by remember { mutableStateOf(s.block) }
    val profile =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { v.install(it) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
        Group(rojLabel("تخطيط الصور والبطاقات"), rojLabel("الأعمدة والحواف ومعلومات الصور")) {
            Choices(rojLabel("نمط العرض"), s.style, listOf(rojLabel("ذكي"), rojLabel("مربّع"), rojLabel("أفقي"), rojLabel("متفاوت"), rojLabel("كامل العرض")).indexed()) { i ->
                v.edit { it.copy(style = i) }
            }
            if (s.style !=
                4
            ) {
                Choices(
                    rojLabel("الأعمدة"),
                    s.columns,
                    (1..7).associateWith {
                        it.toString()
                    },
                ) { n -> v.edit { it.copy(columns = n) } }
            }
            Choices(
                rojLabel("الفاصل"),
                s.gap,
                listOf(0, 2, 4, 8, 12).associateWith {
                    "$it dp"
                },
            ) { n -> v.edit { it.copy(gap = n) } }
            Setting(rojLabel("إظهار أرقام التفاعل"), s.badges) { b -> v.edit { it.copy(badges = b) } }
            Setting(rojLabel("إظهار الأبعاد"), s.showSize) { b -> v.edit { it.copy(showSize = b) } }
            Setting(rojLabel("زر التنزيل على البطاقة"), s.quickSave) { b -> v.edit { it.copy(quickSave = b) } }
            Setting(rojLabel("نقرتان للتفضيل"), s.doubleTap) { b -> v.edit { it.copy(doubleTap = b) } }
        }
        Group(rojLabel("التصفح وجودة الصور"), rojLabel("الأشرطة واستخدام البيانات والتحميل المسبق")) {
            Setting(rojLabel("إخفاء الأشرطة عند النزول"), s.hideBars) { b -> v.edit { it.copy(hideBars = b) } }
            Setting(rojLabel("شريط بحث صغير"), s.compact) { b -> v.edit { it.copy(compact = b) } }
            Choices("Wi-Fi", s.quality, qualities.indexed()) { i -> v.edit { it.copy(quality = i) } }
            Choices(rojLabel("بيانات محدودة"), s.mobile, qualities.indexed()) { i -> v.edit { it.copy(mobile = i) } }
            Choices(
                rojLabel("الجلب قبل النهاية"),
                s.prefetch,
                listOf(2, 6, 12, 20).associateWith {
                    "$it " + rojLabel("صور")
                },
            ) { n -> v.edit { it.copy(prefetch = n) } }
            Note(rojLabel("تؤثر الجودة في العرض فقط. يبقى ملف التنزيل بدقته الأصلية."))
        }
        Group(rojLabel("التنزيلات"), rojLabel("المجلد والتسمية وقائمة الانتظار"), initial = v.busy.isNotEmpty() || v.failed.isNotEmpty()) {
            Setting(rojLabel("تنزيل عند الإضافة للمفضلة"), s.autoSave) { b -> v.edit { it.copy(autoSave = b) } }
            Line {
                Pick(rojLabel("المجلد والتسمية")) { v.choosing = true }
                Pick((rojLabel("التنزيلات ·") + " ") + s.files.size) { v.tab = 3 }
                if (v.busy.isNotEmpty()) Pick(rojLabel("إيقاف مؤقت")) { v.pauseQueue() }
                if (v.failed.isNotEmpty()) Pick((rojLabel("إعادة المحاولة ·") + " ") + v.failed.size) { v.resumeQueue() }
            }
            Note(
                if (s.folder ==
                    "private"
                ) {
                    rojLabel("المكتبة الخاصة")
                } else {
                    Uri.decode(s.folder.substringAfterLast('/')).ifBlank { rojLabel("سيُطلب المجلد عند أول تنزيل") }
                },
            )
            Note(rojLabel("حذف بيانات التطبيق يزيل الملفات المشفّرة من المكتبة الخاصة."))
        }
        Group(rojLabel("البحث والوسوم"), rojLabel("دمج النتائج والاستبعاد وقاموس الأسماء")) {
            Setting(rojLabel("دمج النسخ المطابقة عند توفر البصمة"), s.mergeCopies) { b -> v.edit { it.copy(mergeCopies = b) } }
            Field(rojLabel("استبعاد هذه الوسوم من كل بحث"), block) { block = it }
            TextButton({ v.edit { it.copy(block = block) } }, enabled = block != s.block) { Text(rojLabel("حفظ الاستبعاد")) }
            Aliases(v)
        }
        Group(rojLabel("الخصوصية والسجل"), rojLabel("إخفاء المصادر وإدارة سجل المشاهدة")) {
            Setting(rojLabel("إخفاء مصادر NSFW"), v.hide) { v.setHidden(it) }
            Setting(rojLabel("سجل المشاهدة المحلي"), s.history) { b ->
                v.edit { it.copy(history = b, seen = if (b) it.seen else emptyList()) }
            }
            if (s.history && s.seen.isNotEmpty()) {
                var confirm by remember { mutableStateOf(false) }
                TextButton({ confirm = true }) { Text(rojLabel("مسح السجل")) }
                if (confirm) {
                    AlertDialog(
                        onDismissRequest = { confirm = false },
                        title = { Text(rojLabel("مسح سجل المشاهدة؟")) },
                        confirmButton = {
                            TextButton({
                                confirm = false
                                v.edit { it.copy(seen = emptyList()) }
                            }) { Text(rojLabel("مسح")) }
                        },
                        dismissButton = { TextButton({ confirm = false }) { Text(rojLabel("إلغاء")) } },
                    )
                }
            }
        }
        Group(rojLabel("حسابات المصادر"), rojLabel("مفاتيح الوصول وملفات الحسابات")) {
            s.visible(v.hide).filter { it.supportsKey }.forEach { source ->
                ListItem(
                    headlineContent = { Text(source.title) },
                    supportingContent = {
                        Text(
                            if (s.account(source).token.isNotBlank()) {
                                rojLabel("مفتاح محفوظ")
                            } else if (source.needsKey) {
                                rojLabel("الربط مطلوب")
                            } else {
                                rojLabel("ربط اختياري")
                            },
                        )
                    },
                    modifier = Modifier.clickable { v.profile = source },
                )
            }
        }
        Group(rojLabel("اتصال مكتبة الصور"), rojLabel("VPN وملف WireGuard"), initial = v.connected) {
            Setting(rojLabel("السماح عبر VPN فقط"), s.protectedOnly) { v.policy(it) }
            Note(
                rojLabel("في الوضع المحمي يرتبط اتصال الصور بشبكة VPN النشطة. لا يعمل تبويب المتصفح فيه. التحقق من مزود VPN مسؤوليتك."),
            )
            Note(
                rojLabel("ملف WireGuard موثوق بوابة واحدة، عنوان IP رقمي، DNS ومسار 0.0.0.0/0. الاتصال يشمل الجهاز وقد يستمر بعد إغلاق المكتبة. لا تستخدم ملفاً مجهولاً."),
            )
            Line {
                Pick(rojLabel("استيراد ‎.conf"), s.wire.isNotBlank()) { profile.launch(arrayOf("*/*")) }
                if (s.wire.isNotBlank()) {
                    if (!v.connected) {
                        Pick(rojLabel("اتصال"), false, connect)
                    } else {
                        Pick(rojLabel("قطع النفق")) { v.disconnect() }
                    }
                    if (!v.connected) Pick(rojLabel("حذف الملف")) { v.edit { it.copy(wire = "") } }
                }
            }
            Line {
                Pick(rojLabel("إيقاف طلبات الصور")) {
                    v.reset()
                    v.msg = rojLabel("توقفت طلبات الصور")
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
