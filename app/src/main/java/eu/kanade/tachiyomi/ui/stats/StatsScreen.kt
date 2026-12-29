package eu.kanade.tachiyomi.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.screen.SecretStatsPinAndEditorDialog
import eu.kanade.presentation.more.stats.StatsScreenContent
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginManager
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginStatsBridge
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

class StatsScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        LaunchedEffect(context) {
            RojPluginManager.init(context)
        }

        val viewModel = metroViewModel<StatsViewModel>()
        val state by viewModel.state.collectAsState()
        val activeStatsPlugin by RojPluginManager.activeStatsOverridePlugin.collectAsState()

        // Completely invisible 5-tap secret trigger on the "إحصائيات" title when a STATS_OVERRIDE plugin is enabled
        var secretTapCount by remember { mutableIntStateOf(0) }
        var showSecretEditor by remember { mutableStateOf(false) }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    titleContent = {
                        Text(
                            text = stringResource(MR.strings.label_stats),
                            modifier = if (activeStatsPlugin != null) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    secretTapCount++
                                    if (secretTapCount >= 5) {
                                        secretTapCount = 0
                                        showSecretEditor = true
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                    },
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            if (state is StatsScreenState.Loading) {
                LoadingScreen()
                return@Scaffold
            }

            val realSuccess = state as StatsScreenState.Success
            val effectiveState = remember(realSuccess, activeStatsPlugin) {
                RojPluginStatsBridge.applyOverrides(realSuccess, activeStatsPlugin)
            }

            StatsScreenContent(
                state = effectiveState,
                paddingValues = paddingValues,
            )
        }

        val editorPlugin = activeStatsPlugin
        if (showSecretEditor && editorPlugin != null) {
            SecretStatsPinAndEditorDialog(
                plugin = editorPlugin,
                onDismiss = { showSecretEditor = false },
            )
        }
    }
}
