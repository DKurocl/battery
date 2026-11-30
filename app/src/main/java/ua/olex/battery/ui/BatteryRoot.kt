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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import ua.olex.family.ChoicePage
import ua.olex.family.FamilyNavBar
import ua.olex.family.FamilyTopBar
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.LocalInline
import ua.olex.family.NavItem
import ua.olex.family.Surfaces
import androidx.compose.runtime.CompositionLocalProvider

internal enum class Page(val title: String) {
    NOW("Now"), CHARGING("Charging"), HEALTH("Health"), SESSION("Session"),
    CHARGERS("Charger check"), DRAIN("Drain"), SETTINGS("Settings"), TEMPERATURE("Temperature unit"),
    RETENTION("Keep history"), CAPACITY("Design capacity"), NOTIFICATION("Charge notification"), CHARGER_NAME("Name charger"),
}

@Composable
internal fun BatteryRoot(modifier: Modifier = Modifier, vm: BatteryViewModel = viewModel()) {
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
        modifier = modifier, page = page, live = live, reading = reading, history = history, settings = settings, screenDrain = screenDrain,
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
    modifier: Modifier = Modifier,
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
    if (page == Page.TEMPERATURE || page == Page.RETENTION) {
        val temperaturePage = page == Page.TEMPERATURE
        val labels = if (temperaturePage) listOf("Celsius", "Fahrenheit") else listOf("3 months", "12 months", "Forever")
        val selectedOption = if (temperaturePage) settings.temperature.ordinal else settings.retention.ordinal
        CompositionLocalProvider(LocalInline provides true) {
            ChoicePage(page.title, labels, selectedOption, back) { option ->
                if (temperaturePage) chooseTemperature(ua.olex.battery.data.TemperatureUnit.entries[option])
                else chooseRetention(ua.olex.battery.data.Retention.entries[option])
            }
        }
        return
    }
    val top = page in topPages
    Scaffold(
        modifier = modifier,
        containerColor = Surfaces.page,
        snackbarHost = { SnackbarHost(notice) },
        topBar = {
            FamilyTopBar(
                title = page.title,
                onBack = if (top) null else back,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                actions = {
                    if (page == Page.NOW) {
                        HeaderAction(Glyph.BOLT, "Drain", { go(Page.DRAIN) })
                        HeaderAction(Glyph.SETTINGS, "Settings", { go(Page.SETTINGS) })
                    }
                },
            )
        },
        bottomBar = {
            if (top) FamilyNavBar(tabs, topPages.indexOf(page), { go(topPages[it]) })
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
                Page.TEMPERATURE, Page.RETENTION -> Unit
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

private val tabs = listOf(NavItem("Now", "home"), NavItem("Charging", "download"), NavItem("Health", "explore"))
