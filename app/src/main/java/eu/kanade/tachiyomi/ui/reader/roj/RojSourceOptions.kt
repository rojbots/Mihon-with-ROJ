// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import mihon.app.di.appGraph
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable internal fun SourceOptions(id: Long, source: Source?) {
    val host =
        remember(source) { runCatching { (source as? HttpSource)?.baseUrl?.toHttpUrlOrNull()?.host }.getOrNull() }
    if (host == null) return
    if (source !is eu.kanade.tachiyomi.source.ConfigurableSource) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(host, style = MaterialTheme.typography.titleMedium)
            RouteOptions(host)
        }
        return
    }
    var open by remember(id) { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(rojLabel("اتصال المصدر")) },
        supportingContent = { Text(host) },
        modifier = Modifier.clickable { open = true },
    )
    HorizontalDivider()
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(host) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { RouteOptions(host) } },
            confirmButton = { TextButton({ open = false }) { Text(rojLabel("تم")) } },
        )
    }
}

@Composable internal fun RouteOptions(key: String, onChange: () -> Unit = {}) {
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("roj.routes", Context.MODE_PRIVATE) }
    var selected by remember(key) { mutableIntStateOf(prefs.getInt("dns." + key, -2)) }
    var show by remember { mutableStateOf(false) }
    val options =
        linkedMapOf(
            -2 to rojLabel("إعداد التطبيق"),
            -1 to rojLabel("الشبكة الحالية"),
            1 to "Cloudflare",
            2 to "Google",
            3 to "AdGuard",
            4 to "Quad9",
            9 to "Mullvad",
        )
    var changed by remember(key) { mutableStateOf(false) }
    fun refresh() {
        changed = true
        if (!key.startsWith("feed.")) {
            val app = c.applicationContext
            Dispatchers.IO.dispatch(
                kotlin.coroutines.EmptyCoroutineContext,
                Runnable {
                    runCatching { app.appGraph.networkHelper.client.connectionPool.evictAll() }
                },
            )
        }
        onChange()
    }
    Text(rojLabel("DNS عبر HTTPS"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
    Box {
        OutlinedButton({ show = true }) { Text(options[selected] ?: rojLabel("إعداد التطبيق")) }
        DropdownMenu(show, { show = false }) {
            options.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    selected = id
                    prefs.edit().putInt("dns." + key, id).putInt("offset." + key, 0).apply()
                    show = false
                    refresh()
                })
            }
        }
    }
    TextButton({
        prefs.edit().putInt("offset." + key, prefs.getInt("offset." + key, 0) + 1).apply()
        refresh()
    }) { Text(rojLabel("تجربة عنوان خادم آخر")) }
    Text(
        rojLabel("يُغيّر ترتيب عناوين الموقع المتاحة للاتصال التالي. لا يغيّر عنوانك العام."),
        style = MaterialTheme.typography.bodySmall,
    )
    if (changed) Text(rojLabel("حُفظ التغيير. أعد فتح المصدر."), color = MaterialTheme.colorScheme.primary)
    TextButton({
        runCatching { c.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }.onFailure {
            runCatching { c.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        }
    }) { Text(rojLabel("إعدادات VPN للجهاز")) }
}
