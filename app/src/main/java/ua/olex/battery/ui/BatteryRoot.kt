@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.battery.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import ua.olex.family.ChoicePage
import ua.olex.family.FamilyNavBar
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.LocalPageEnter
import ua.olex.family.LocalPowerSave
import ua.olex.family.MessageHost
import ua.olex.family.Messages
import ua.olex.family.NavItem
import ua.olex.family.PageEnter
import ua.olex.family.PageHost
import ua.olex.family.PageScaffold
import ua.olex.family.Surfaces

internal enum class Page(val title: String) {
    NOW("Now"), CHARGING("Charging"), HEALTH("Health"), SESSION("Session"),
    CHARGERS("Charger check"), DRAIN("Drain"), SETTINGS("Settings"), TEMPERATURE("Temperature unit"),
    RETENTION("Keep history"), CAPACITY("Design capacity"), NOTIFICATION("Charge notification"), CHARGER_NAME("Name charger"),
}

@Composable
internal fun BatteryRoot(modifier: Modifier = Modifier, vm: BatteryViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var overlay by rememberSaveable { mutableStateOf<Page?>(null) }
    var session by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingLevel by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingHot by rememberSaveable { mutableStateOf(false) }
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
    val messages = remember { Messages() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(vm::export) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) {
            if (pendingHot) vm.setHotWarning(true) else vm.setNotification(pendingLevel)
        } else vm.feedback.value = "Notification permission was declined"
        pendingLevel = null
        pendingHot = false
    }
    val shown = overlay ?: topPages[tab]
    LaunchedEffect(shown, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (shown == Page.NOW) vm.observeNow()
            else if (shown == Page.HEALTH) vm.refreshStatus()
        }
    }
    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        messages.show(text)
        vm.feedback.value = null
    }
    // Every page opens from the tabs and Back returns along the way it came.
    fun backFrom(o: Page?): Page? = when (o) {
        Page.CHARGER_NAME -> Page.SESSION
        Page.TEMPERATURE, Page.RETENTION, Page.CAPACITY, Page.NOTIFICATION -> Page.SETTINGS
        else -> null
    }
    fun depth(o: Page?) = when (o) { null -> 0; Page.SESSION, Page.CHARGERS, Page.DRAIN, Page.SETTINGS -> 1; Page.CHARGER_NAME, Page.TEMPERATURE, Page.RETENTION, Page.CAPACITY, Page.NOTIFICATION -> 2; else -> 1 }
    val back = { overlay = backFrom(overlay) }
    val systemBattery = {
        if (!openSettings(context, Intent.ACTION_POWER_USAGE_SUMMARY) &&
            !openSettings(context, Settings.ACTION_BATTERY_SAVER_SETTINGS) &&
            !openSettings(context, Settings.ACTION_SETTINGS)
        ) vm.feedback.value = "Battery settings are unavailable"
    }
    val still = LocalPowerSave.current
    val decelerate = remember { CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f) }
    val accelerate = remember { CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f) }
    Box(modifier.fillMaxSize()) {
        PageHost(overlay, ::backFrom, ::depth, back) { place ->
            val screen: @Composable (Page) -> Unit = { target ->
                BatteryPage(
                    page = target, live = live, reading = reading, history = history, settings = settings, screenDrain = screenDrain,
                    selected = history.entries.firstOrNull { it.row.id == session }, points = points,
                    go = { overlay = it }, back = back,
                    open = { session = it; overlay = Page.SESSION },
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
                    systemBattery = systemBattery,
                    setHotWarning = { on ->
                        if (on && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            pendingHot = true
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else vm.setHotWarning(on)
                    },
                )
            }
            if (place != null) screen(place)
            else CompositionLocalProvider(LocalPageEnter provides PageEnter.NONE) {
                // One bar under every tab, outside the pages: a tab fades through (the old one out in 90 ms, the new one in over 210 ms
                // as it grows from 92 %) while the bar stays, so its pill and icon gestures play.
                Column(Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = tab,
                        modifier = Modifier.weight(1f).background(Surfaces.page).consumeWindowInsets(WindowInsets.navigationBars),
                        transitionSpec = {
                            if (still) EnterTransition.None togetherWith ExitTransition.None
                            else (fadeIn(tween(210, 90, decelerate)) + scaleIn(tween(210, 90, decelerate), initialScale = 0.92f)) togetherWith
                                fadeOut(tween(90, 0, accelerate))
                        },
                        label = "tab",
                    ) { index -> screen(topPages[index]) }
                    FamilyNavBar(tabs, tab, { tab = it })
                }
            }
        }
        MessageHost(messages, if (overlay == null) 64.dp + 8.dp else 8.dp, Modifier.fillMaxSize().navigationBarsPadding())
    }
}

private fun openSettings(context: Context, action: String): Boolean = try {
    context.startActivity(Intent(action))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** One page of the app, without the bottom bar (the host draws that), so the page and the page under it in Predictive Back are the same code. */
@Composable
internal fun BatteryPage(
    page: Page,
    modifier: Modifier = Modifier,
    live: Live = Live(),
    reading: Reading? = null,
    screenDrain: ScreenDrain? = null,
    history: History = History(),
    settings: BatterySettings = BatterySettings(),
    selected: HistoryEntry? = null,
    points: List<Sample> = emptyList(),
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
    setHotWarning: (Boolean) -> Unit = {},
) {
    val haptics = ua.olex.family.rememberHaptics()
    if (page == Page.TEMPERATURE || page == Page.RETENTION) {
        val temperaturePage = page == Page.TEMPERATURE
        val labels = if (temperaturePage) listOf("Celsius", "Fahrenheit") else listOf("3 months", "12 months", "Forever")
        val selectedOption = if (temperaturePage) settings.temperature.ordinal else settings.retention.ordinal
        ChoicePage(page.title, labels, selectedOption, back) { option ->
            if (temperaturePage) chooseTemperature(ua.olex.battery.data.TemperatureUnit.entries[option])
            else chooseRetention(ua.olex.battery.data.Retention.entries[option])
        }
        return
    }
    val top = page in topPages
    PageScaffold(
        title = page.title,
        onBack = if (top) null else back,
        modifier = modifier,
        scroll = page != Page.CHARGING,
        actions = {
            if (page == Page.NOW) HeaderAction(Glyph.SETTINGS, "Settings", { go(Page.SETTINGS) })
        },
    ) {
        when (page) {
            Page.NOW -> NowPage(live, settings, { haptics.tick(); go(Page.DRAIN) }, systemBattery)
            Page.CHARGING -> ChargingPage(history, settings, { haptics.tick(); open(it) }) { haptics.tick(); go(Page.CHARGERS) }
            Page.HEALTH -> HealthPage(history, reading ?: live.reading, settings) { go(Page.CAPACITY) }
            Page.SESSION -> SessionPage(selected, points, settings) { go(Page.CHARGER_NAME) }
            Page.CHARGERS -> ChargersPage(history)
            Page.DRAIN -> DrainPage(history, screenDrain, systemBattery)
            Page.SETTINGS -> SettingsPage(settings, { haptics.tick(); go(it) }, export, systemBattery, setHotWarning)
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

/** A page for the design gallery and tests: the page, and under a tab page the bar the host draws in the app. */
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
) {
    val inner: @Composable (Modifier) -> Unit = {
        BatteryPage(page, it, live, reading, screenDrain, history, settings, selected, points)
    }
    if (page in topPages) Column(modifier.fillMaxSize()) {
        inner(Modifier.weight(1f))
        FamilyNavBar(tabs, topPages.indexOf(page), {})
    } else inner(modifier)
}

internal val topPages = listOf(Page.NOW, Page.CHARGING, Page.HEALTH)

private val tabs = listOf(NavItem("Now", "home"), NavItem("Charging", "download"), NavItem("Health", "explore"))
