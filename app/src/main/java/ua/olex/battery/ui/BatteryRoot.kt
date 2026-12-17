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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import ua.olex.family.InstrumentSurfaces
import ua.olex.family.Load
import ua.olex.family.LoadHost
import ua.olex.battery.NotificationAccess
import ua.olex.battery.openNotificationSettings
import ua.olex.battery.charging.ScreenDrain
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.data.Reading
import ua.olex.battery.model.Sample
import ua.olex.family.ChoicePage
import ua.olex.family.FamilyNavBar
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.LocalPageEnter
import ua.olex.family.MessageHost
import ua.olex.family.Messages
import ua.olex.family.NavItem
import ua.olex.family.PageEnter
import ua.olex.family.PageHost
import ua.olex.family.PageScaffold
import ua.olex.family.Surfaces

internal enum class Page(val title: String) {
    NOW("Battery"), INSIGHTS("Battery insights"), CHARGING("Charging"), HEALTH("Health"), SESSION("Session"),
    CHARGERS("Charger check"), DRAIN("Drain"), SETTINGS("Settings"),
    CHARGE_SETTINGS("Charging"), UNITS("Units and capacity"), HISTORY_SETTINGS("History"), ABOUT("About"),
    TEMPERATURE("Temperature unit"), RETENTION("Keep history"), NOTIFICATION("Charge alert"),
}

/** A value typed in a dialog over its page, as Settings renames a device: the design capacity, a charger's name. */
internal enum class Edit { CAPACITY, CHARGER }

@Composable
internal fun BatteryRoot(modifier: Modifier = Modifier, initialTab: String? = null, vm: BatteryViewModel = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(topPages.indexOfFirst { it.name == initialTab }.coerceAtLeast(0)) }
    var overlay by rememberSaveable { mutableStateOf<Page?>(null) }
    var session by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingLevel by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingHot by rememberSaveable { mutableStateOf(false) }
    var pendingLive by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<Edit?>(null) }
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val tabStates = rememberSaveableStateHolder()
    // Predictive Back can reveal the last frame while Now's sampler is stopped.
    // Never use this snapshot as a current reading after a return or process restart.
    var nowPreview by remember { mutableStateOf(Live()) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val screenDrain by vm.screenDrain.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val message by vm.feedback.collectAsStateWithLifecycle()
    var chargerDraft by rememberSaveable { mutableStateOf<String?>(null) }
    val messages = remember { Messages() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(vm::export) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) {
            if (pendingHot) vm.setHotWarning(true) else if (pendingLive) vm.setLiveCharging(true) else vm.setNotification(pendingLevel)
        } else vm.feedback.value = "Notification permission was declined"
        pendingLevel = null
        pendingHot = false
        pendingLive = false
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
        Page.CHARGE_SETTINGS, Page.UNITS, Page.HISTORY_SETTINGS, Page.ABOUT -> Page.SETTINGS
        Page.NOTIFICATION -> Page.CHARGE_SETTINGS
        Page.TEMPERATURE -> Page.UNITS
        Page.RETENTION -> Page.HISTORY_SETTINGS
        else -> null
    }
    fun depth(o: Page?) = when (o) { null -> 0; Page.SESSION, Page.CHARGERS, Page.DRAIN, Page.SETTINGS -> 1
        Page.CHARGE_SETTINGS, Page.UNITS, Page.HISTORY_SETTINGS, Page.ABOUT -> 2; Page.TEMPERATURE, Page.RETENTION, Page.NOTIFICATION -> 3; else -> 1 }
    val back = { overlay = backFrom(overlay) }
    val systemBattery = {
        if (!openSettings(context, Intent.ACTION_POWER_USAGE_SUMMARY) &&
            !openSettings(context, Settings.ACTION_BATTERY_SAVER_SETTINGS) &&
            !openSettings(context, Settings.ACTION_SETTINGS)
        ) vm.feedback.value = "Battery settings are unavailable"
    }
    Box(modifier.fillMaxSize()) {
        PageHost(overlay, ::backFrom, ::depth, back) { place ->
            val screen: @Composable (Page) -> Unit = { target ->
                val render: @Composable (History) -> Unit = { history ->
                    val live = when {
                        target != Page.NOW -> Live()
                        shown != Page.NOW -> nowPreview
                        else -> vm.live.collectAsStateWithLifecycle().value
                    }
                    val id = session
                    val selected = if (target == Page.SESSION) history.entries.firstOrNull { it.row.id == id } else null
                    val points = if (target == Page.SESSION && id != null) androidx.compose.runtime.key(id) {
                        remember(id) { vm.samples(id) }.collectAsStateWithLifecycle(null).value
                    } else null
                    BatteryPage(
                        page = target, live = live, reading = reading, history = history, settings = settings, screenDrain = screenDrain,
                        selected = selected, points = points.orEmpty(),
                        go = {
                            if (target == Page.NOW) nowPreview = live
                            overlay = it
                        },
                        back = back, edit = { chargerDraft = selected?.charger; editing = it },
                        open = { session = it; overlay = Page.SESSION },
                        chooseTemperature = vm::setTemperature,
                        chooseRetention = vm::setRetention,
                        setNotification = { level ->
                            if (level != null && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                pendingLevel = level
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else vm.setNotification(level)
                        },
                        export = { export.launch("battery-history.csv") },
                        systemBattery = systemBattery,
                        openNotifications = { access ->
                            if (!context.openNotificationSettings(access)) vm.feedback.value = "Notification settings are unavailable"
                        },
                        setHotWarning = { on ->
                            if (on && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                pendingHot = true
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else vm.setHotWarning(on)
                        },
                        setLiveCharging = { on ->
                            if (on && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                pendingLive = true
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else vm.setLiveCharging(on)
                        },
                    )
                }
                if (target == Page.INSIGHTS) {
                    val report by vm.report.collectAsStateWithLifecycle()
                    LoadHost(report, messages, Modifier.fillMaxSize(),
                        skeleton = { PageScaffold(target.title, back) { ReadingSkeleton() } },
                        empty = { render(History()) },
                        content = { BatteryPage(target, settings = settings, back = back, report = it) })
                } else if (target in historyPages) {
                    val data by vm.history.collectAsStateWithLifecycle()
                    LoadHost(data, messages, Modifier.fillMaxSize(),
                        skeleton = { PageScaffold(target.title, if (target in topPages) null else back) { ReadingSkeleton() } },
                        empty = { render(History()) }, content = render)
                } else render(History())
            }
            if (place != null) screen(place)
            else CompositionLocalProvider(LocalPageEnter provides PageEnter.NONE) {
                // One bar under every tab, outside the pages. As in Clock, a tab's content changes at once (a cut) and the motion is the
                // bar's: the ink, the pill and the icon's own gesture (FAMILY-STYLE 5, "Destination changes").
                Column(Modifier.fillMaxSize()) {
                    tabStates.SaveableStateProvider(tab) {
                        Box(Modifier.weight(1f).background(Surfaces.page).consumeWindowInsets(WindowInsets.navigationBars)) { screen(topPages[tab]) }
                    }
                    FamilyNavBar(tabs, tab, { tab = it })
                }
            }
        }
        MessageHost(messages, if (overlay == null) 64.dp + 8.dp else 8.dp, Modifier.fillMaxSize().navigationBarsPadding())
        EditDialog(editing, settings, chargerDraft, { editing = null },
            saveCapacity = vm::setCapacity, saveCharger = { name -> session?.let { vm.saveCharger(it, name) } })
    }
}

private fun openSettings(context: Context, action: String): Boolean = try {
    context.startActivity(Intent(action))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

@Composable
private fun ReadingSkeleton() {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (height in listOf(180, 84, 84)) {
            Spacer(Modifier.fillMaxWidth().height(height.dp).background(Surfaces.card, RoundedCornerShape(28.dp)))
        }
    }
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
    edit: (Edit) -> Unit = {},
    open: (Long) -> Unit = {},
    chooseTemperature: (ua.olex.battery.data.TemperatureUnit) -> Unit = {},
    chooseRetention: (ua.olex.battery.data.Retention) -> Unit = {},
    setNotification: (Int?) -> Unit = {},
    export: () -> Unit = {},
    systemBattery: () -> Unit = {},
    setHotWarning: (Boolean) -> Unit = {},
    setLiveCharging: (Boolean) -> Unit = {},
    openNotifications: (NotificationAccess) -> Unit = {},
    report: ua.olex.battery.model.BatteryReport? = null,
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
    val body: @Composable () -> Unit = {
        PageScaffold(
            title = page.title,
            onBack = if (top) null else back,
            modifier = modifier,
            scroll = page != Page.CHARGING && page != Page.DRAIN,
            actions = {
                if (page == Page.NOW) HeaderAction(Glyph.SETTINGS, "Settings", { go(Page.SETTINGS) })
            },
        ) {
            when (page) {
                Page.NOW -> if (live.reading == null) ReadingSkeleton() else NowPage(live, settings,
                    { haptics.tick(); go(Page.INSIGHTS) }, { haptics.tick(); go(Page.DRAIN) }, systemBattery)
                Page.INSIGHTS -> InsightsPage(report ?: ua.olex.battery.model.batteryReport(emptyList(), 0), settings.temperature)
                Page.CHARGING -> ChargingPage(history, settings, { haptics.tick(); open(it) }) { haptics.tick(); go(Page.CHARGERS) }
                Page.HEALTH -> HealthPage(history, reading ?: live.reading, settings) { edit(Edit.CAPACITY) }
                Page.SESSION -> SessionPage(selected, points, settings) { edit(Edit.CHARGER) }
                Page.CHARGERS -> ChargersPage(history)
                Page.DRAIN -> DrainPage(history, screenDrain, systemBattery)
                Page.SETTINGS -> SettingsPage(settings) { haptics.tick(); go(it) }
                Page.CHARGE_SETTINGS -> ChargeSettingsPage(settings, { haptics.tick(); go(it) }, systemBattery, setHotWarning, setLiveCharging, openNotifications)
                Page.UNITS -> UnitsPage(settings, { haptics.tick(); go(it) }) { haptics.tick(); edit(it) }
                Page.HISTORY_SETTINGS -> HistorySettingsPage(settings, { haptics.tick(); go(it) }, export)
                Page.ABOUT -> AboutPage()
                Page.TEMPERATURE, Page.RETENTION -> Unit
                Page.NOTIFICATION -> AlertLevelPage(settings.notificationLevel, setNotification)
            }
        }
    }
    if (page == Page.NOW || page == Page.INSIGHTS || page in historyPages) InstrumentSurfaces(content = body) else body()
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
    editing: Edit? = null,
    report: ua.olex.battery.model.BatteryReport? = null,
) {
    val inner: @Composable (Modifier) -> Unit = {
        BatteryPage(page, it, live, reading, screenDrain, history, settings, selected, points, report = report)
    }
    Box(modifier.fillMaxSize()) {
        if (page in topPages) Column(Modifier.fillMaxSize()) {
            inner(Modifier.weight(1f))
            FamilyNavBar(tabs, topPages.indexOf(page), {})
        } else inner(Modifier)
        EditDialog(editing, settings, selected?.charger, {})
    }
}

private val historyPages = setOf(Page.CHARGING, Page.SESSION, Page.CHARGERS, Page.HEALTH, Page.DRAIN)
internal val topPages = listOf(Page.NOW, Page.CHARGING, Page.HEALTH)

// The battery itself, the charger's bolt, and a shield for its long-term wear: each says its page at a glance.
private val tabs = listOf(NavItem("Now", "battery_android_0"), NavItem("Charging", "bolt"), NavItem("Health", "shield"))
