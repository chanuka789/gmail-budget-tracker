package com.chanuka.tally.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.data.auth.GoogleAuth
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import com.chanuka.tally.ui.components.GlassBackground
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.theme.LocalGlass
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.ui.accounts.AccountsScreen
import com.chanuka.tally.ui.components.Period
import com.chanuka.tally.ui.components.TallySnackbarHost
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.home.HomeScreen
import com.chanuka.tally.ui.settings.DesignPreviewScreen
import com.chanuka.tally.ui.settings.SettingsScreen
import com.chanuka.tally.ui.subscriptions.SubscriptionsScreen
import com.chanuka.tally.ui.transactions.TransactionsScreen
import java.time.YearMonth

private enum class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home("home", "Home", Icons.Outlined.Home, Icons.Filled.Home),
    Transactions("transactions", "Activity", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Filled.ReceiptLong),
    Subscriptions("subscriptions", "Subscriptions", Icons.Outlined.Autorenew, Icons.Filled.Autorenew),
    Settings("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
}

/** Space that screens leave at the bottom so content can scroll above the floating bar. */
val BottomBarSpace = 112.dp

/** One place to show short messages from any screen. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

@Composable
fun TallyApp() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    val current = YearMonth.from(SampleData.today)
    var period by rememberSaveable(stateSaver = PeriodSaver) { mutableStateOf(Period(current)) }
    val showBar = Tab.entries.any { it.route == route }

    // Real receipts from Gmail once connected; sample data until then.
    val context = LocalContext.current
    val repo = remember { TallyRepository.get(context) }
    val stored by repo.purchases.collectAsState(initial = emptyList())
    val gmail by repo.gmail.collectAsState()
    val ai by repo.ai.collectAsState()
    val prefs by repo.prefs.collectAsState()
    val budgets by repo.budgets.collectAsState(initial = emptyMap())
    val accounts by repo.accounts.collectAsState(initial = emptyList())
    val deposits by repo.deposits.collectAsState(initial = emptyList())
    val incomes by repo.incomes.collectAsState(initial = emptyList())
    val subscriptions by repo.subscriptions.collectAsState(initial = emptyList())
    val rates by repo.rates.collectAsState()
    val ignoredPairs by repo.ignoredPairs.collectAsState()
    val pending = remember(stored, ignoredPairs) {
        com.chanuka.tally.domain.Matcher.pairs(stored, ignoredPairs)
            .filter { it.third == com.chanuka.tally.domain.Match.Maybe }
            .map { it.first to it.second }
    }
    // Ask once for permission to send notifications (Android 13 and newer), after Gmail is connected.
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(gmail is com.chanuka.tally.data.GmailState.Connected) {
        val sp = context.getSharedPreferences("tally", android.content.Context.MODE_PRIVATE)
        if (android.os.Build.VERSION.SDK_INT >= 33 && gmail is com.chanuka.tally.data.GmailState.Connected && !sp.getBoolean("asked_notify", false)) {
            sp.edit().putBoolean("asked_notify", true).apply()
            askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val scope = rememberCoroutineScope()
    val approval = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        when (val r = GoogleAuth.fromIntent(context, res.data)) {
            is GoogleAuth.Result.Token -> scope.launch { repo.sync(r.accessToken) }
            is GoogleAuth.Result.Failed -> scope.launch { snackbar.showSnackbar(r.message) }
            is GoogleAuth.Result.NeedsApproval -> Unit
        }
    }
    val connect: () -> Unit = {
        scope.launch {
            when (val r = GoogleAuth.authorize(context)) {
                is GoogleAuth.Result.Token -> repo.sync(r.accessToken)
                is GoogleAuth.Result.NeedsApproval -> approval.launch(IntentSenderRequest.Builder(r.intent.intentSender).build())
                is GoogleAuth.Result.Failed -> snackbar.showSnackbar(r.message)
            }
        }
    }
    LaunchedEffect(Unit) {
        if (repo.isConnected()) repo.sync() else repo.refreshRatesIfOld()
    }
    // Sample data shows only before anything real exists, so the design can be seen on first open.
    // Only your own data shows: sample data is for design previews, never the real app.
    val sample = false
    val userAccounts = accounts.any { it.kind != com.chanuka.tally.domain.AccountKind.Cash || it.openingBalance != 0.0 }
    val tally = TallyState(
        // While "Same payment?" waits, the notification copy is left out so the payment counts once.
        purchases = if (sample) SampleData.purchases else stored.filter { p -> pending.none { it.first.id == p.id } },
        duplicates = pending,
        isSample = sample,
        gmail = gmail,
        ai = ai,
        prefs = prefs,
        budgets = if (sample && budgets.isEmpty()) SampleData.budgets else budgets,
        accounts = if (sample && !userAccounts) SampleData.accounts else accounts,
        deposits = if (sample && deposits.isEmpty()) SampleData.deposits else deposits,
        incomes = if (sample && incomes.isEmpty()) SampleData.incomes else incomes,
        subscriptions = if (sample && subscriptions.isEmpty()) SampleData.subscriptions else subscriptions,
        rates = rates,
        repo = repo,
        connectGmail = connect,
        checkNow = { if (repo.isConnected()) scope.launch { repo.sync() } else connect() },
    )
    val haze = remember { HazeState() }

    CompositionLocalProvider(LocalSnackbar provides snackbar, LocalTally provides tally) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
          Box(Modifier.fillMaxSize().hazeSource(haze)) {
            GlassBackground()
            NavHost(
                navController = nav,
                startDestination = Tab.Home.route,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                enterTransition = { fadeIn(tween(240)) },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(240)) },
                popExitTransition = { fadeOut(tween(160)) },
            ) {
                composable(Tab.Home.route) {
                    HomeScreen(
                        period = period,
                        onPeriod = { period = it },
                        onSeeAll = { nav.navigate(Tab.Transactions.route) },
                        onAccounts = { nav.navigate("accounts") },
                    )
                }
                composable(Tab.Transactions.route) {
                    TransactionsScreen(period = period, onPeriod = { period = it })
                }
                composable(Tab.Subscriptions.route) { SubscriptionsScreen() }
                composable(Tab.Settings.route) { SettingsScreen(onDesignPreview = { nav.navigate("design") }) }
                composable("accounts") { AccountsScreen(onBack = { nav.popBackStack() }) }
                composable("design") { DesignPreviewScreen(onBack = { nav.popBackStack() }) }
            }
          }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                TallySnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally))
                AnimatedVisibility(
                    visible = showBar,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    FloatingNavBar(
                        haze = haze,
                        selected = Tab.entries.indexOfFirst { it.route == route }.coerceAtLeast(0),
                        onSelect = { tab ->
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
            }
        }
    }
}

private val PeriodSaver = androidx.compose.runtime.saveable.Saver<Period, String>(
    save = { "${it.month}|${it.wholeYear}" },
    restore = { s -> s.split("|").let { Period(YearMonth.parse(it[0]), it[1].toBoolean()) } },
)

/** Floating capsule bar with a sliding Crail pill behind the selected tab. */
@Composable
private fun FloatingNavBar(haze: HazeState, selected: Int, onSelect: (Tab) -> Unit) {
    val shape = RoundedCornerShape(32.dp)
    val glass = LocalGlass.current
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .height(66.dp)
                .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.08f), spotColor = Color.Black.copy(alpha = 0.14f))
                .clip(shape)
                // Real frosted blur of whatever scrolls underneath (Android 12+), translucent fill on older phones.
                .hazeEffect(
                    state = haze,
                    style = HazeStyle(
                        backgroundColor = MaterialTheme.colorScheme.background,
                        tints = listOf(HazeTint(glass.fill)),
                        blurRadius = 24.dp,
                        noiseFactor = 0.04f,
                        fallbackTint = HazeTint(glass.fillStrong),
                    ),
                )
                .glass(shape)
                .padding(6.dp),
        ) {
            val count = Tab.entries.size
            val itemWidth = maxWidth / count
            val x by animateDpAsState(itemWidth * selected, tween(320, easing = FastOutSlowInEasing), label = "pill")
            Box(
                Modifier
                    .offset(x = x)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(26.dp)),
            )
            Row(Modifier.fillMaxSize()) {
                Tab.entries.forEachIndexed { i, tab ->
                    val isSelected = i == selected
                    Column(
                        Modifier.width(itemWidth).fillMaxHeight().pressable { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Icon(
                            if (isSelected) tab.selectedIcon else tab.icon,
                            contentDescription = tab.label,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(23.dp),
                        )
                        AnimatedVisibility(isSelected) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Spacer(Modifier.height(2.dp))
                                Text(tab.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
