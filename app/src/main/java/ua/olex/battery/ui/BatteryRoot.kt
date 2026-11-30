@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.battery.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.map
import ua.olex.battery.charging.ScreenDrain
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.data.Reading
import ua.olex.battery.model.Sample

internal enum class Page(val title: String) {
    NOW("Now"), CHARGING("Charging"), HEALTH("Health"), SESSION("Session"),
    CHARGERS("Charger check"), DRAIN("Drain"), SETTINGS("Settings"), TEMPERATURE("Temperature unit"),
    RETENTION("Keep history"), CAPACITY("Design capacity"), NOTIFICATION("Charge notification"), CHARGER_NAME("Name charger"),
}

@Composable
internal fun BatteryRoot(vm: BatteryViewModel = viewModel()) {
    var page by rememberSaveable { mutableStateOf(Page.NOW) }
    var session by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingLevel by rememberSaveable { mutableStateOf<Int?>(null) }
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val history by vm.history.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val screenDrain by vm.screenDrain.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val message by vm.feedback.collectAsStateWithLifecycle()
    val points by remember(session) { vm.samples(session).map { rows -> rows.map { it.toSample() } } }
        .collectAsStateWithLifecycle(emptyList())
    val snackbar = remember { SnackbarHostState() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(vm::export) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) vm.setNotification(pendingLevel) else vm.feedback.value = "Notification permission was declined"
        pendingLevel = null
    }
    LaunchedEffect(page, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (page == Page.NOW) vm.observeNow()
            else if (page == Page.HEALTH) vm.refreshStatus()
        }
    }
    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        vm.feedback.value = null
    }
    val onBack = {
        page = when (page) {
            Page.SESSION, Page.CHARGERS -> Page.CHARGING
            Page.CHARGER_NAME -> Page.SESSION
            Page.TEMPERATURE, Page.RETENTION, Page.CAPACITY, Page.NOTIFICATION -> Page.SETTINGS
            else -> Page.NOW
        }
    }
    BackHandler(page != Page.NOW, onBack = onBack)
    BatteryScreen(
        page = page, live = live, reading = reading, history = history, settings = settings, screenDrain = screenDrain,
        selected = history.entries.firstOrNull { it.row.id == session }, points = points,
        notice = snackbar, go = { page = it }, back = onBack,
        open = { session = it; page = Page.SESSION },
        chooseTemperature = vm::setTemperature,
        chooseRetention = vm::setRetention,
        saveCapacity = vm::setCapacity,
        saveCharger = { name -> session?.let { vm.saveCharger(it, name) } },
        setNotification = { level ->
            if (level != null && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                pendingLevel = level
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else vm.setNotification(level)
        },
        export = { export.launch("battery-history.csv") },
        systemBattery = {
            if (!openSettings(context, Intent.ACTION_POWER_USAGE_SUMMARY) &&
                !openSettings(context, Settings.ACTION_BATTERY_SAVER_SETTINGS) &&
                !openSettings(context, Settings.ACTION_SETTINGS)
            ) vm.feedback.value = "Battery settings are unavailable"
        },
    )
}

private fun openSettings(context: Context, action: String): Boolean = try {
    context.startActivity(Intent(action))
    true
} catch (_: ActivityNotFoundException) {
    false
}

@Composable
internal fun BatteryScreen(
    page: Page,
    live: Live = Live(),
    reading: Reading? = null,
    screenDrain: ScreenDrain? = null,
    history: History = History(),
    settings: BatterySettings = BatterySettings(),
    selected: HistoryEntry? = null,
    points: List<Sample> = emptyList(),
    notice: SnackbarHostState = remember { SnackbarHostState() },
    go: (Page) -> Unit = {},
    back: () -> Unit = {},
    open: (Long) -> Unit = {},
    chooseTemperature: (ua.olex.battery.data.TemperatureUnit) -> Unit = {},
    chooseRetention: (ua.olex.battery.data.Retention) -> Unit = {},
    saveCapacity: (Int?) -> Unit = {},
    saveCharger: (String) -> Unit = {},
    setNotification: (Int?) -> Unit = {},
    export: () -> Unit = {},
    systemBattery: () -> Unit = {},
) {
    val top = page in topPages
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        snackbarHost = { SnackbarHost(notice) },
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!top) HeaderIcon(Glyph.BACK, "Back", back)
                Text(page.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                if (page == Page.NOW) {
                    HeaderIcon(Glyph.ENERGY, "Drain") { go(Page.DRAIN) }
                    HeaderIcon(Glyph.SETTINGS, "Settings") { go(Page.SETTINGS) }
                }
            }
        },
        bottomBar = {
            if (top) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                topPages.forEach { tab ->
                    val icon = when (tab) {
                        Page.NOW -> Glyph.HOME
                        Page.CHARGING -> Glyph.ENERGY
                        else -> Glyph.FAVOURITE
                    }
                    NavigationBarItem(
                        selected = tab == page,
                        onClick = { go(tab) },
                        icon = { Symbol(icon, filled = tab == page) },
                        label = { Text(tab.title, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (page) {
                Page.NOW -> NowPage(live, settings, systemBattery)
                Page.CHARGING -> ChargingPage(history, settings, open) { go(Page.CHARGERS) }
                Page.HEALTH -> HealthPage(history, reading ?: live.reading, settings) { go(Page.CAPACITY) }
                Page.SESSION -> SessionPage(selected, points, settings) { go(Page.CHARGER_NAME) }
                Page.CHARGERS -> ChargersPage(history)
                Page.DRAIN -> DrainPage(history, screenDrain, systemBattery)
                Page.SETTINGS -> SettingsPage(settings, go, export, systemBattery)
                Page.TEMPERATURE, Page.RETENTION -> PreferencePage(page, settings, back, chooseTemperature, chooseRetention)
                Page.CAPACITY -> InputPage("Capacity (mAh)", settings.designMah?.toString().orEmpty(), 6,
                    numeric = true, valid = { it.isBlank() || it.toIntOrNull()?.let { n -> n in 1..100_000 } == true }) {
                    saveCapacity(it.toIntOrNull()); back()
                }
                Page.NOTIFICATION -> InputPage("Battery level in percent", settings.notificationLevel?.toString().orEmpty(), 3,
                    numeric = true, valid = { it.isBlank() || it.toIntOrNull()?.let { n -> n in 1..100 } == true }, clearLabel = "Turn off") {
                    setNotification(it.toIntOrNull()); back()
                }
                Page.CHARGER_NAME -> InputPage("Charger or cable name", selected?.charger.orEmpty(), 80, clearLabel = "Remove name") {
                    saveCharger(it); back()
                }
            }
        }
    }
}

private val topPages = listOf(Page.NOW, Page.CHARGING, Page.HEALTH)

@Composable
private fun HeaderIcon(glyph: Glyph, label: String, click: () -> Unit) {
    FilledTonalIconButton(
        onClick = click,
        modifier = Modifier.size(48.dp).semantics { contentDescription = label },
        shapes = IconButtonDefaults.shapes(),
    ) {
        Symbol(glyph)
    }
}
