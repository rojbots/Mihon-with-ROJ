// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package mihon.feature.support

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.updater.PROJECT_URL
import eu.kanade.tachiyomi.data.updater.SUPPORT_ADDRESS
import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as label
import java.security.MessageDigest

@Suppress("DEPRECATION")
internal fun signingFingerprint(context: Context): String {
    val manager = context.packageManager
    val cert = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo?.apkContentsSigners?.firstOrNull()
    } else {
        manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
    } ?: return label("غير متوفر")
    return MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString(":") { "%02X".format(it) }
}

private fun Context.copyReport(text: String, feedback: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("ROJ", text))
    Toast.makeText(this, feedback, Toast.LENGTH_SHORT).show()
}

// Only explicit diagnostic fields can leave this screen, after review in the user's mail app.
internal fun reportSummary(withDevice: Boolean) = buildString {
    append("Mihon with ROJ v").append(BuildConfig.VERSION_NAME)
    if (withDevice) {
        append("\nAndroid ").append(Build.VERSION.RELEASE)
        append(" · ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
    }
}

class SupportUsScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        Scaffold(topBar = {
            AppBar(title = label("الدعم والتواصل"), navigateUp = navigator::pop)
        }) { padding ->
            ContactPanel(Modifier.padding(padding))
        }
    }
}

@Composable
internal fun ContactPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val categories = listOf(
        label("الإبلاغ عن مشكلة"), label("مشكلة في الترجمة"), label("مشكلة في مصدر"),
        label("تصحيح لغة الواجهة"), label("اقتراح ميزة"), label("رسالة عامة"),
    )
    var index by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    val summary = reportSummary(diagnostics)
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Mihon with ROJ", style = MaterialTheme.typography.headlineSmall)
        Text(label("تطوير إضافات روج") + " · @rojbots", color = MaterialTheme.colorScheme.primary)
        Card {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label("تواصل مع المطوّر"), style = MaterialTheme.typography.titleMedium)
                TextButton({ context.copyReport(SUPPORT_ADDRESS, label("تم النسخ")) }) { Text(SUPPORT_ADDRESS) }
                androidx.compose.foundation.layout.Box {
                    OutlinedButton({ expanded = true }, Modifier.fillMaxWidth()) { Text(categories[index] + "  ▾") }
                    DropdownMenu(expanded, { expanded = false }) {
                        categories.forEachIndexed { i, title ->
                            DropdownMenuItem({ Text(title) }, { index = i; expanded = false })
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().toggleable(diagnostics, role = Role.Checkbox) { diagnostics = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(diagnostics, null)
                    Text(label("إرفاق إصدار أندرويد وطراز الجهاز"), Modifier.padding(10.dp))
                }
                Text(summary, style = MaterialTheme.typography.bodySmall)
                TextButton({ context.copyReport(summary, label("تم النسخ")) }) {
                    Text(label("نسخ ملخص التشخيص"))
                }
                Text(label("يمكنك تعديل الرسالة قبل إرسالها. لا ترفق مفاتيح أو بيانات خاصة."), style = MaterialTheme.typography.bodySmall)
                Button({
                    val body = if (index < 3) {
                        listOf(label("ماذا حدث؟"), label("خطوات تكرار المشكلة"), label("ما الذي توقّعته؟"), summary)
                            .joinToString("\n\n")
                    } else "\n\n$summary"
                    val subject = Uri.encode("[ROJ] " + categories[index])
                    val link = Uri.parse("mailto:$SUPPORT_ADDRESS?subject=$subject&body=${Uri.encode(body)}")
                    try {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, link))
                    } catch (_: ActivityNotFoundException) {
                        context.copyReport(SUPPORT_ADDRESS, label("لا يوجد تطبيق بريد. نُسخ العنوان."))
                    }
                }, Modifier.fillMaxWidth()) { Text(label("فتح البريد")) }
            }
        }
        OutlinedButton({ openRojGuide(context, "support") }, Modifier.fillMaxWidth()) { Text(label("دعم تطوير روج")) }
        TextButton({ openRojGuide(context) }) { Text(label("دليل الاستخدام")) }
        TextButton({ links.openUri(PROJECT_URL) }) { Text(label("عرض المشروع على GitHub")) }
    }
}
