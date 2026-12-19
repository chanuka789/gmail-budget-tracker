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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import com.chanuka.tally.ui.components.GlassBackground
import com.chanuka.tally.ui.components.ScreenEntrance
import com.chanuka.tally.ui.components.glass
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Brush
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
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

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", com.chanuka.tally.ui.theme.Lucide.House),
    Transactions("transactions", "Activity", com.chanuka.tally.ui.theme.Lucide.ReceiptText),
    Chat("chat", "Chat", com.chanuka.tally.ui.theme.Lucide.Sparkles),
    Subscriptions("subscriptions", "Subs", com.chanuka.tally.ui.theme.Lucide.Repeat2),
    Settings("settings", "Settings", com.chanuka.tally.ui.theme.Lucide.Settings),
}

/** Space that screens leave at the bottom so content can scroll above the floating bar. */
val BottomBarSpace = 112.dp

/** Opens the "Add a cash spend" sheet from anywhere. */
val LocalAddSpend = staticCompositionLocalOf<() -> Unit> { {} }

/** One place to show short messages from any screen. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

/**
 * The app's own scope, alive as long as Tally is open. Saves run here, not in the sheet or screen that asked for
 * them: a sheet closes the moment you press Save, and work started in its own scope was cancelled with it, so a
 * change or a new account sometimes didn't stick and had to be done again.
 */
val LocalAppScope = staticCompositionLocalOf<kotlinx.coroutines.CoroutineScope> { kotlinx.coroutines.MainScope() }

@androidx.compose.runtime.Composable
fun rememberAppScope(): kotlinx.coroutines.CoroutineScope = LocalAppScope.current

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TallyApp(openPage: String? = null, onOpened: () -> Unit = {}) {
    val nav = rememberNavController()
    // A notification can ask for a page (the Sunday summary opens the chat).
    LaunchedEffect(openPage) {
        if (openPage == "chat") {
            nav.navigate(Tab.Chat.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true }
            onOpened()
        }
    }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    val current = YearMonth.now()
    var period by rememberSaveable(stateSaver = PeriodSaver) { mutableStateOf(Period(current)) }
    // On the chat, the bar steps aside while the keyboard is up, so the message box sits right above it.
    val keyboard = WindowInsets.isImeVisible
    val showBar = Tab.entries.any { it.route == route } && !(route == Tab.Chat.route && keyboard)

    // Real receipts from Gmail once connected; sample data until then.
    val context = LocalContext.current
    val repo = remember { TallyRepository.get(context) }
    val stored by repo.purchases.collectAsState(initial = emptyList())
    val gmail by repo.gmail.collectAsState()
    val ai by repo.ai.collectAsState()
    val prefs by repo.prefs.collectAsState()
    val allBudgets by repo.allBudgets.collectAsState(initial = emptyMap())
    val book by repo.book.collectAsState()
    val company by repo.company.collectAsState()
    val bills by repo.bills.collectAsState(initial = emptyList())
    val accounts by repo.accounts.collectAsState(initial = emptyList())
    val setAside by repo.setAside.collectAsState(initial = emptyList())
    val blocks by repo.blocks.collectAsState(initial = emptyList())
    val lessons by repo.lessons.collectAsState(initial = emptyList())
    val deposits by repo.deposits.collectAsState(initial = emptyList())
    val incomes by repo.incomes.collectAsState(initial = emptyList())
    val subscriptions by repo.subscriptions.collectAsState(initial = emptyList())
    val monthly by repo.monthlyGoals.collectAsState()
    val rates by repo.rates.collectAsState()
    val ignoredPairs by repo.ignoredPairs.collectAsState()
    val goal by repo.goal.collectAsState()
    val categories by repo.customCategories.collectAsState()
    // Looking for payments saved twice reads every purchase, so it runs off the main thread
    // and the screens keep their last result until the new one is ready.
    LaunchedEffect(Unit) { repo.cleanUpOnce() }
    val matched by androidx.compose.runtime.produceState(emptyList<com.chanuka.tally.domain.Purchase>() to emptyList<com.chanuka.tally.domain.Duplicates.Pair>(), stored, ignoredPairs) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val spent = stored.filter { it.kind == com.chanuka.tally.domain.MoveKind.Spend }
            spent to com.chanuka.tally.domain.Duplicates.find(stored, ignoredPairs).filter { it.level == com.chanuka.tally.domain.Duplicates.Level.Maybe }
        }
    }
    // Ask once for permission to send notifications (Android 13 and newer), after Gmail is connected.
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val sourceMode by repo.imports.mode.collectAsState()
    val notifyReady = sourceMode == com.chanuka.tally.work.ImportMode.SMS ||
        (sourceMode == com.chanuka.tally.work.ImportMode.Email && gmail is com.chanuka.tally.data.GmailState.Connected)
    LaunchedEffect(notifyReady) {
        val sp = context.getSharedPreferences("tally", android.content.Context.MODE_PRIVATE)
        if (android.os.Build.VERSION.SDK_INT >= 33 && notifyReady && !sp.getBoolean("asked_notify", false)) {
            sp.edit().putBoolean("asked_notify", true).apply()
            askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val scope = rememberCoroutineScope()
    val approval = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        when (val r = GoogleAuth.fromIntent(context, res.data)) {
            is GoogleAuth.Result.Token -> repo.syncSoon(r.accessToken)
            is GoogleAuth.Result.Failed -> scope.launch { snackbar.showSnackbar(r.message) }
            is GoogleAuth.Result.NeedsApproval -> Unit
        }
    }
    val connect: () -> Unit = remember {
        {
          scope.launch {
            if (!repo.imports.email) return@launch
            when (val r = GoogleAuth.authorize(context)) {
                is GoogleAuth.Result.Token -> repo.syncSoon(r.accessToken)
                is GoogleAuth.Result.NeedsApproval -> approval.launch(IntentSenderRequest.Builder(r.intent.intentSender).build())
                is GoogleAuth.Result.Failed -> snackbar.showSnackbar(r.message)
            }
          }
          Unit
        }
    }
    val checkNow: () -> Unit = remember { { if (repo.isConnected()) repo.syncSoon() else connect() } }
    LaunchedEffect(Unit) {
        if (repo.imports.email && repo.isConnected()) { repo.syncSoon(); repo.resumeScan() } else repo.refreshRatesIfOld()
    }
    val tally = remember(matched, stored, book, company, bills, gmail, ai, prefs, allBudgets, accounts, deposits, incomes, subscriptions, rates, goal, categories, setAside, blocks, lessons, monthly) {
        val companySide = book == com.chanuka.tally.domain.Book.Company
        TallyState(
            // While "Same payment?" waits, the notification copy is left out so the payment counts once.
            // Cash you split into what you spent shows as those parts; the withdrawal itself stays in balances only.
            purchases = run {
                val splitCash = stored.mapNotNullTo(HashSet()) { it.splitFrom }
                matched.first.filter { it.company == companySide && !(it.isWithdrawal && it.id in splitCash) }
            },
            allPurchases = stored,
            moves = stored.filter { it.kind != com.chanuka.tally.domain.MoveKind.Spend && it.company == companySide },
            book = book,
            company = company,
            bills = bills.filter { it.company == companySide },
            duplicates = matched.second.filter { it.keep.company == companySide || it.drop.company == companySide },
            gmail = gmail,
            ai = ai,
            prefs = prefs,
            budgets = allBudgets[book].orEmpty(),
            accounts = accounts.filter { it.company == companySide || (companySide.not() && it.kind == com.chanuka.tally.domain.AccountKind.Cash) },
            deposits = if (companySide) emptyList() else deposits,
            depositsAll = deposits,
            monthlyGoal = monthly[book],
            incomes = incomes.filter { it.company == companySide },
            incomesAll = incomes,
            accountsAll = accounts,
            setAside = setAside,
            blocks = blocks,
            lessons = lessons,
            subscriptions = subscriptions.filter { it.company == companySide },
            goal = if (companySide) null else goal,
            categories = categories,
            rates = rates,
            repo = repo,
            connectGmail = connect,
            checkNow = checkNow,
        )
    }
    var addSheet by remember { mutableStateOf(false) }

    val openAddSpend: () -> Unit = remember { { addSheet = true } }
    CompositionLocalProvider(LocalSnackbar provides snackbar, LocalAppScope provides scope, LocalTally provides tally, LocalAddSpend provides openAddSpend) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
          Box(Modifier.fillMaxSize()) {
            GlassBackground()
            val reduce = com.chanuka.tally.ui.theme.LocalReduceMotion.current
            val tabRoutes = Tab.entries.map { it.route }
            // Changing between Personal and Company dips the page and brings the other side up.
            val sideFade = remember { androidx.compose.animation.core.Animatable(1f) }
            // The layer exists only while the fade plays, so the screens draw straight to the window the rest of the time.
            val fading by remember { androidx.compose.runtime.derivedStateOf { sideFade.value < 1f } }
            var lastBook by remember { mutableStateOf(book) }
            LaunchedEffect(book) {
                if (book != lastBook && !reduce) {
                    sideFade.snapTo(0.35f)
                    sideFade.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
                }
                lastBook = book
            }
            NavHost(
                navController = nav,
                startDestination = Tab.Home.route,
                modifier = Modifier.fillMaxSize().statusBarsPadding().let { m -> if (fading) m.graphicsLayer { alpha = sideFade.value; translationY = (1f - sideFade.value) * 18f } else m },
                // Tabs cross-fade with a slight lift; pages like Accounts slide in from the side.
                enterTransition = {
                    if (reduce) fadeIn(tween(0))
                    else if (targetState.destination.route in tabRoutes && initialState.destination.route in tabRoutes)
                        fadeIn(tween(260, delayMillis = 40)) + androidx.compose.animation.scaleIn(tween(300, easing = FastOutSlowInEasing), initialScale = 0.985f)
                    else androidx.compose.animation.slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(260))
                },
                exitTransition = {
                    if (reduce) fadeOut(tween(0))
                    else if (targetState.destination.route in tabRoutes && initialState.destination.route in tabRoutes) fadeOut(tween(140))
                    else androidx.compose.animation.slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it / 6 } + fadeOut(tween(200))
                },
                popEnterTransition = {
                    if (reduce) fadeIn(tween(0))
                    else androidx.compose.animation.slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it / 6 } + fadeIn(tween(260))
                },
                popExitTransition = {
                    if (reduce) fadeOut(tween(0))
                    else androidx.compose.animation.slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 3 } + fadeOut(tween(200))
                },
            ) {
                composable(Tab.Home.route) { ScreenEntrance {
                    HomeScreen(
                        period = period,
                        onPeriod = { period = it },
                        onSeeAll = {
                            nav.navigate(Tab.Transactions.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                            }
                        },
                        onOpen = { nav.navigate(it) },
                        onAccounts = { nav.navigate("accounts") },
                        onReview = { nav.navigate("review") },
                    )
                } }
                composable(Tab.Transactions.route) { ScreenEntrance {
                    TransactionsScreen(period = period, onDuplicates = { nav.navigate("duplicates") }, onPeriod = { period = it })
                } }
                composable(Tab.Chat.route) { ScreenEntrance {
                    com.chanuka.tally.ui.chat.ChatScreen(onOpenSettings = {
                        nav.navigate(Tab.Settings.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true }
                    })
                } }
                composable(Tab.Subscriptions.route) { ScreenEntrance { SubscriptionsScreen() } }
                composable(Tab.Settings.route) { ScreenEntrance { SettingsScreen(onOpen = { nav.navigate(it) }, onDesignPreview = { nav.navigate("design") }) } }
                composable("sources") { ScreenEntrance {
                    com.chanuka.tally.ui.settings.ImportScreen({ nav.popBackStack() }, { nav.navigate("messages") })
                } }
                composable("messages") { ScreenEntrance {
                    com.chanuka.tally.ui.settings.MessagesScreen { nav.popBackStack() }
                } }
                composable("vacation") { ScreenEntrance { com.chanuka.tally.ui.home.VacationScreen { nav.popBackStack() } } }
                composable("accounts") { ScreenEntrance { AccountsScreen(onBack = { nav.popBackStack() }) } }
                composable("review") { ScreenEntrance {
                    com.chanuka.tally.ui.transactions.ReviewScreen(onBack = { nav.popBackStack() },
                        onDuplicates = { nav.navigate("duplicates") }, onAccounts = { nav.navigate("accounts") })
                } }
                composable("duplicates") { ScreenEntrance { com.chanuka.tally.ui.transactions.DuplicatesScreen(onBack = { nav.popBackStack() }) } }
                composable("year") { ScreenEntrance { com.chanuka.tally.ui.home.YearScreen(year = period.month.year, onBack = { nav.popBackStack() }) } }
                composable("places") { ScreenEntrance { com.chanuka.tally.ui.home.PlacesScreen(onBack = { nav.popBackStack() }) } }
                composable("design") { DesignPreviewScreen(onBack = { nav.popBackStack() }) }
            }
          }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                TallySnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp))
                AnimatedVisibility(
                    visible = showBar,
                    enter = slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it } + fadeIn(),
                    exit = slideOutVertically(tween(240)) { it } + fadeOut(),
                ) {
                    Dock(
                        selected = Tab.entries.indexOfFirst { it.route == route }.coerceAtLeast(0),
                        showAdd = route == Tab.Home.route,
                        onAdd = { addSheet = true },
                        onSelect = { tab ->
                            if (tab == Tab.Home) {
                                // Home is where the app starts, so going back to it is a pop, never a new copy.
                                // (Saving and restoring the start page's own state is what sometimes left the Home tab doing nothing.)
                                if (!nav.popBackStack(Tab.Home.route, inclusive = false)) nav.navigate(Tab.Home.route) { launchSingleTop = true }
                            } else nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
            }
            if (addSheet) com.chanuka.tally.ui.sheets.AddSpendSheet { addSheet = false }
        }
    }
}

private val PeriodSaver = androidx.compose.runtime.saveable.Saver<Period, String>(
    save = { "${it.month}|${it.wholeYear}" },
    restore = { s -> s.split("|").let { Period(YearMonth.parse(it[0]), it[1].toBoolean()) } },
)

/**
 * The design's dock: a glass capsule with five labelled tabs (Chat in the middle) and a soft peach pill that slides
 * to the chosen one, plus the round + button beside it on Home.
 */
@Composable
private fun Dock(selected: Int, showAdd: Boolean, onAdd: () -> Unit, onSelect: (Tab) -> Unit) {
    val c = com.chanuka.tally.ui.theme.LocalTallyColors.current
    val reduce = com.chanuka.tally.ui.theme.LocalReduceMotion.current
    val shape = RoundedCornerShape(40.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, c.page.copy(alpha = 0.8f))))
            .navigationBarsPadding()
            .padding(start = 13.dp, end = 13.dp, top = 18.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .widthIn(max = 460.dp)
                .height(64.dp)
                .shadow(if (c.isDark) 0.dp else 22.dp, shape, ambientColor = Color(0x285A3929), spotColor = Color(0x285A3929))
                .clip(shape)
                // A frosted, nearly solid fill. (A live blur of the whole screen made every frame slow.)
                .background(Brush.verticalGradient(
                    if (c.isDark) listOf(Color(0xF0241C16), Color(0xF51E1712)) else listOf(Color(0xF2FFFCF9), Color(0xF7FFF8F3)),
                ))
                .border(1.dp, c.cardEdge, shape)
                .padding(5.dp),
        ) {
            val count = Tab.entries.size
            val itemWidth = maxWidth / count
            val x by animateDpAsState(itemWidth * selected, if (reduce) tween(0) else androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 420f), label = "pill")
            Box(
                Modifier
                    .offset(x = x)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .shadow(if (c.isDark) 0.dp else 3.dp, RoundedCornerShape(32.dp), ambientColor = Color(0x1F93421F), spotColor = Color(0x1F93421F))
                    .background(Brush.verticalGradient(listOf(c.navActiveTop, c.navActiveBottom)), RoundedCornerShape(32.dp)),
            )
            Row(Modifier.fillMaxSize()) {
                Tab.entries.forEachIndexed { i, tab ->
                    val isSelected = i == selected
                    val tint by androidx.compose.animation.animateColorAsState(if (isSelected) c.navActiveInk else c.soft, tween(220), label = "tab")
                    Column(
                        Modifier.width(itemWidth).fillMaxHeight().clip(RoundedCornerShape(32.dp)).pressable { onSelect(tab) }
                            .then(Modifier.semantics { role = androidx.compose.ui.semantics.Role.Tab; this.selected = isSelected }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Icon(tab.icon, contentDescription = if (tab == Tab.Subscriptions) "Subscriptions" else null, tint = tint, modifier = Modifier.size(21.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(tab.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showAdd,
            enter = androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 500f)) + fadeIn(),
            exit = androidx.compose.animation.scaleOut(tween(160)) + fadeOut(tween(160)),
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .shadow(if (c.isDark) 0.dp else 14.dp, androidx.compose.foundation.shape.CircleShape, ambientColor = Color(0x33A34A24), spotColor = Color(0x55A34A24))
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Brush.linearGradient(listOf(c.emberLight, c.ember)))
                    .border(1.dp, Color.White.copy(alpha = 0.6f), androidx.compose.foundation.shape.CircleShape)
                    .pressable(onAdd),
                contentAlignment = Alignment.Center,
            ) { Icon(com.chanuka.tally.ui.theme.Lucide.Plus, "Add a cash spend", tint = Color.White, modifier = Modifier.size(26.dp)) }
        }
    }
}
