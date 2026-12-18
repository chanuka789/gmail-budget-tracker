package com.chanuka.tally.ui.chat

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.chanuka.tally.data.AiState
import com.chanuka.tally.data.chat.ChatItem
import com.chanuka.tally.domain.Display
import com.chanuka.tally.domain.budgetUse
import com.chanuka.tally.domain.chat.ChatText
import com.chanuka.tally.domain.summarize
import com.chanuka.tally.ui.BottomBarSpace
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.CircleButton
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.components.shown
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth

/** A receipt the user is about to send: its name, a small preview, and the pictures DeepSeek reads. */
private class Attachment(val name: String, val preview: Bitmap?, val jpegs: List<ByteArray>, val isPdf: Boolean)

private data class QuickAsk(val label: String, val ask: String, val icon: ImageVector)

/** On the company side the questions are about the company. */
private val companyAsks = listOf(
    QuickAsk("Company spending", "How much did the company spend this month, and on what?", Lucide.Building2),
    QuickAsk("Compare with last month", "Compare the company's spending this month with last month.", Lucide.ArrowDownUp),
    QuickAsk("Company subscriptions", "Which subscriptions is the company paying for, and are any forgotten?", Lucide.Repeat2),
    QuickAsk("Top places", "Where does the company's money go most this year?", Lucide.MapPin),
    QuickAsk("Bills coming up", "Which company bills are due soon?", Lucide.ReceiptText),
    QuickAsk("Both sides", "Compare my personal and company spending this month.", Lucide.ChartPie),
)

private val quickAsks = listOf(
    QuickAsk("This month's spending", "How much did I spend this month, and on what?", Lucide.Wallet),
    QuickAsk("Compare with last month", "Compare this month with last month.", Lucide.ArrowDownUp),
    QuickAsk("Forgotten subscriptions", "Are there any subscriptions I may have forgotten about?", Lucide.Repeat2),
    QuickAsk("Budgets on track?", "Am I on track with my budgets this month?", Lucide.ChartPie),
    QuickAsk("Savings goal pace", "Am I on pace for my savings goal?", Lucide.PiggyBank),
    QuickAsk("Can I afford it?", "Can I afford a QAR 500 purchase this month?", Lucide.HandCoins),
    QuickAsk("Top places", "Where does my money go most this year?", Lucide.MapPin),
    QuickAsk("Money from home", "Show the money I sent home and received this month, with the rates.", Lucide.ArrowLeftRight),
    QuickAsk("Check my email", "Check my email for new receipts.", Lucide.MailSearch),
)

/**
 * The DeepSeek chat: ask about your spending, add or change payments, and send receipt photos or
 * PDFs. Answers use your real data, read through Tally; any change waits for your yes on a card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(onOpenSettings: () -> Unit, preview: List<ChatItem>? = null) {
    val tally = LocalTally.current
    val repo = tally.repo
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    // Screen pictures in tests pass a made-up conversation; the app always shows the real one.
    // Each side has its own chat: changing side at the top changes the conversation too.
    val engine = remember(repo, tally.book) { repo?.chatFor(tally.book) }
    val items by (engine?.items ?: remember { kotlinx.coroutines.flow.MutableStateFlow(preview ?: emptyList()) }).collectAsState()
    val busy by (engine?.busy ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsState()
    val week by (remember(repo) { repo?.latestWeek() } ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsState(null)
    var linkSheet by remember { mutableStateOf<com.chanuka.tally.data.chat.AmountLink?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    val attachments = remember { mutableStateListOf<Attachment>() }
    var attachMenu by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val hasKey = tally.ai !is AiState.NoKey

    fun send(words: String) {
        val files = attachments.toList()
        if (words.isBlank() && files.isEmpty()) return
        repo?.chatSend(words, files.flatMap { it.jpegs }, files.map { it.name })
        text = ""
        attachments.clear()
        focus.clearFocus()
    }

    // Receipt photos and PDFs become JPEG pictures on the phone first.
    fun add(uri: Uri, pdf: Boolean) {
        reading = true
        scope.launch {
            val a = withContext(Dispatchers.IO) { runCatching { readAttachment(context, uri, pdf) }.getOrNull() }
            reading = false
            if (a == null) snackbar.showSnackbar(if (pdf) "Tally couldn't open that PDF" else "Tally couldn't open that picture")
            else if (attachments.size < 4) attachments += a
        }
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { add(it, false) } }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { add(it, true) } }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let { add(it, false) } }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { said ->
            text = if (text.isBlank()) said.replaceFirstChar { it.uppercase() } else "$text $said"
        }
    }
    fun startVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Tally about your money")
        runCatching { voice.launch(intent) }.onFailure { scope.launch { snackbar.showSnackbar("This phone has no voice typing app") } }
    }
    fun startCamera() {
        val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
        val file = File(dir, "receipt-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        cameraUri = uri
        runCatching { camera.launch(uri) }.onFailure { scope.launch { snackbar.showSnackbar("This phone has no camera app") } }
    }

    // New messages scroll into view.
    LaunchedEffect(items.size, busy) { if (items.isNotEmpty()) list.animateScrollToItem(list.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1) }

    val keyboard = WindowInsets.isImeVisible
    // When the keyboard opens, the list gets shorter: keep the newest message just above the box you type in,
    // following the keyboard as it slides up, so nothing stays hidden behind it.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottom) {
        val n = list.layoutInfo.totalItemsCount
        if (n > 0 && keyboard) list.scrollToItem(n - 1, scrollOffset = Int.MAX_VALUE / 2)
    }
    Box(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth).align(Alignment.TopCenter)) {
            ScreenTitle("Chat", eyebrow = if (tally.isCompany) "Ask about ${tally.company.shownName}" else "Ask about your money", modifier = Modifier.padding(start = Tally.ScreenPadding, end = Tally.ScreenPadding, top = 23.dp)) {
                com.chanuka.tally.ui.components.SideChip()
                if (items.isNotEmpty()) CircleButton(Lucide.RotateCcw, "Start a new chat", { engine?.clear() })
            }
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = Tally.ScreenPadding, end = Tally.ScreenPadding, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                week?.let { w -> item(key = "week") { Box(Modifier.animateItem()) { WeekCard(w) } } }
                if (items.isEmpty()) {
                    item(key = "welcome") { Welcome(hasKey, onOpenSettings) { send(it) } }
                }
                items(items, key = { it.id }) { item ->
                    Box(Modifier.animateItem(fadeInSpec = tween(320), placementSpec = spring(stiffness = 500f))) {
                        Appear { ChatRow(item, onAnswer = { id, yes -> engine?.answer(id, yes) }, onRetry = { repo?.chatRetry() }, onSettings = onOpenSettings, onLink = { linkSheet = it }) }
                    }
                }
                // The dots only fade in; they never slide, and they leave at once when the answer comes,
                // so they can't drift behind the new message.
                if (busy) item(key = "typing") { Box(Modifier.zIndex(1f).animateItem(fadeInSpec = tween(220), placementSpec = null, fadeOutSpec = null)) { Typing() } }
            }
            Composer(
                text = text, onText = { text = it }, attachments = attachments, reading = reading, busy = busy, enabled = hasKey,
                onSend = { send(text) }, onAttach = { attachMenu = true }, onVoice = ::startVoice,
                onRemove = { attachments.remove(it) },
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = if (keyboard) 10.dp else BottomBarSpace - 4.dp),
            )
        }
    }
    linkSheet?.let { l -> LinkedPaymentsSheet(l) { linkSheet = null } }
    if (attachMenu) TallySheet(
        onDismiss = { attachMenu = false }, title = "Add a receipt",
        subtitle = "DeepSeek reads it, and Tally shows the payment for your OK before adding it.",
    ) {
        AttachOption(Lucide.Camera, "Take a photo", "Use the camera") { attachMenu = false; startCamera() }
        AttachOption(Lucide.ImageIcon, "Choose a photo", "From your gallery") { attachMenu = false; photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        AttachOption(Lucide.FileText, "Choose a PDF", "A receipt or invoice file") { attachMenu = false; pdf.launch(arrayOf("application/pdf")) }
    }
}

/** Each new bubble rises and fades in once. */
@Composable
private fun Appear(content: @Composable () -> Unit) {
    val reduce = LocalReduceMotion.current
    var shown by remember { mutableStateOf(reduce) }
    LaunchedEffect(Unit) { shown = true }
    AnimatedVisibility(
        shown,
        enter = if (reduce) fadeIn(tween(0)) else fadeIn(tween(280)) + androidx.compose.animation.slideInVertically(tween(360, easing = FastOutSlowInEasing)) { it / 4 } + scaleIn(tween(360), initialScale = 0.97f),
    ) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Welcome(hasKey: Boolean, onSettings: () -> Unit, onAsk: (String) -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val month = YearMonth.now()
    // Budgets at 80% or more this month, as gentle warnings to ask about.
    val warnings = remember(tally.purchases, tally.budgets) { budgetUse(summarize(tally.purchases, month), tally.budgets).filter { it.fraction >= 0.8f } }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Orb()
        Spacer(Modifier.height(18.dp))
        Text("What would you like to know?", style = MaterialTheme.typography.headlineMedium, color = c.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            if (hasKey && tally.isCompany) "Ask about ${tally.company.shownName}'s spending, add a company payment or send a receipt. Tally checks with you before changing anything."
            else if (hasKey) "Ask about your spending, add a payment or send a receipt. Tap an amount in an answer to see its payments. Tally checks with you before changing anything."
            else "The chat uses your own DeepSeek key. Add it in Settings to start.",
            style = MaterialTheme.typography.bodyLarge, color = c.soft, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(18.dp))
        if (!hasKey) {
            PrimaryButton("Add DeepSeek key", onSettings, icon = Lucide.KeyRound)
            return@Column
        }
        warnings.forEach { w ->
            val over = w.fraction >= 1f
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(18.dp)).background(if (over) c.dangerBg else c.warnBg)
                    .pressable { onAsk("My ${w.category.label} budget is at ${(w.fraction * 100).toInt()}%. How can I stay within it for the rest of the month?") }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.BellRing, null, tint = if (over) c.dangerInk else c.warnInk, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (over) "${w.category.label} budget used up: ${shown(w.spent)} of ${shown(w.limit)}"
                    else "${w.category.label} at ${(w.fraction * 100).toInt()}%: ${shown((w.limit - w.spent).coerceAtLeast(0.0))} left",
                    style = MaterialTheme.typography.labelMedium, color = if (over) c.dangerInk else c.warnInk, modifier = Modifier.weight(1f),
                )
                Icon(Lucide.ChevronRight, null, tint = if (over) c.dangerInk else c.warnInk, modifier = Modifier.size(16.dp))
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
            (if (tally.isCompany) companyAsks else quickAsks).forEachIndexed { i, q ->
                QuickChip(q, Modifier.weight(1f).com_chanuka_enter(i)) { onAsk(q.ask) }
            }
        }
    }
}

/** Staggered rise for the quick-ask chips. */
@Composable
private fun Modifier.com_chanuka_enter(i: Int): Modifier {
    val reduce = LocalReduceMotion.current
    val a = remember { androidx.compose.animation.core.Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduce) { kotlinx.coroutines.delay(90L + i * 55L); a.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) } }
    return this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 18.dp.toPx() }
}

@Composable
private fun QuickChip(q: QuickAsk, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    Row(
        modifier.heightIn(min = 54.dp).pressable(onClick).glass(RoundedCornerShape(20.dp), elevation = 0.dp).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(c.iconTint), contentAlignment = Alignment.Center) {
            Icon(q.icon, null, tint = c.iconInk, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(9.dp))
        Text(q.label, style = MaterialTheme.typography.labelMedium, color = c.ink, maxLines = 2)
    }
}

/** A softly breathing glow in Tally's orange, with the sparkle in the middle. */
@Composable
private fun Orb(size: androidx.compose.ui.unit.Dp = 74.dp) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val t = rememberInfiniteTransition(label = "orb")
    val breathe by t.animateFloat(0.94f, 1.06f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b")
    val glow by t.animateFloat(0.35f, 0.7f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "g")
    Box(Modifier.size(size * 1.6f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size * 1.5f).scale(if (reduce) 1f else breathe).alpha(if (reduce) 0.5f else glow)
            .background(Brush.radialGradient(listOf(c.emberLight.copy(alpha = 0.55f), Color.Transparent)), CircleShape))
        Box(
            Modifier.size(size).shadow(if (c.isDark) 0.dp else 16.dp, CircleShape, ambientColor = Color(0x55A34A24), spotColor = Color(0x55A34A24))
                .clip(CircleShape).background(Brush.linearGradient(listOf(c.emberLight, c.ember))).border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Lucide.Sparkles, null, tint = Color.White, modifier = Modifier.size(size * 0.42f)) }
    }
}

@Composable
private fun ChatRow(item: ChatItem, onAnswer: (Long, Boolean) -> Unit, onRetry: () -> Unit, onSettings: () -> Unit, onLink: (com.chanuka.tally.data.chat.AmountLink) -> Unit = {}) {
    when (item) {
        is ChatItem.You -> YouBubble(item)
        is ChatItem.Answer -> AnswerBubble(item.text, item.links, onLink)
        is ChatItem.Chart -> Row { Spacer(Modifier.width(34.dp)); ChatChart(item.spec, Modifier.weight(1f)) }
        is ChatItem.Confirm -> Row { Spacer(Modifier.width(34.dp)); ConfirmCard(item, Modifier.weight(1f), onAnswer) }
        is ChatItem.Note -> NoteLine(item.text)
        is ChatItem.Problem -> ProblemCard(item, onRetry, onSettings)
    }
}

@Composable
private fun YouBubble(m: ChatItem.You) {
    val c = LocalTallyColors.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (m.files.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 5.dp)) {
                m.files.forEach { f ->
                    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(c.iconTint).padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (f.endsWith(".pdf", true)) Lucide.FileText else Lucide.ImageIcon, null, tint = c.iconInk, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(f, style = MaterialTheme.typography.bodySmall, color = c.ink, maxLines = 1)
                    }
                }
            }
        }
        Box(
            Modifier.widthIn(max = 300.dp)
                .shadow(if (c.isDark) 0.dp else 8.dp, RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp), ambientColor = Color(0x33A34A24), spotColor = Color(0x33A34A24))
                .clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp))
                .background(Brush.linearGradient(listOf(c.emberLight, c.ember)))
                .padding(horizontal = 15.dp, vertical = 10.dp),
        ) { Text(m.text, style = MaterialTheme.typography.bodyLarge, color = Color.White) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AnswerBubble(raw: String, links: List<com.chanuka.tally.data.chat.AmountLink> = emptyList(), onLink: (com.chanuka.tally.data.chat.AmountLink) -> Unit = {}) {
    val c = LocalTallyColors.current
    val clipboard = LocalClipboardManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val blocks = remember(raw) { ChatText.parse(raw) }
    val plain = remember(raw) { ChatText.plainText(raw) }
    val view = androidx.compose.ui.platform.LocalView.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(26.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.emberLight, c.ember))), contentAlignment = Alignment.Center) {
            Icon(Lucide.Sparkles, null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column(
            Modifier.weight(1f, fill = false)
                .glass(RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp), elevation = 8.dp)
                .combinedClickable(onClick = {}, onLongClick = {
                    com.chanuka.tally.ui.components.Haptics.play(view, com.chanuka.tally.ui.components.Haptics.Kind.LongPress)
                    clipboard.setText(AnnotatedString(plain)); scope.launch { snackbar.showSnackbar("Answer copied") }
                })
                .padding(horizontal = 15.dp, vertical = 11.dp)
                .semantics { contentDescription = plain },
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            blocks.forEach { b ->
                when (b) {
                    is ChatText.Block.Para -> Text(styled(b.spans, c.ink, links, c.accent, onLink), style = MaterialTheme.typography.bodyLarge, color = c.ink)
                    is ChatText.Block.Bullet -> Row {
                        if (b.number != null) Text("${b.number}.", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = c.accent, modifier = Modifier.width(20.dp))
                        else Box(Modifier.padding(top = 9.dp, end = 10.dp).size(6.dp).clip(CircleShape).background(c.accent))
                        Text(styled(b.spans, c.ink, links, c.accent, onLink), style = MaterialTheme.typography.bodyLarge, color = c.ink)
                    }
                }
            }
        }
    }
}

/**
 * The answer's text with **bold** kept, and each amount that stands for real payments underlined in the accent
 * colour: tapping it opens those payments.
 */
private fun styled(
    spans: List<ChatText.Span>, ink: Color,
    links: List<com.chanuka.tally.data.chat.AmountLink> = emptyList(), accent: Color = ink,
    onLink: (com.chanuka.tally.data.chat.AmountLink) -> Unit = {},
) = buildAnnotatedString {
    spans.forEach { s -> if (s.bold) withStyle(SpanStyle(fontWeight = FontWeight(700), color = ink)) { append(s.text) } else append(s.text) }
    val all = toString()
    links.sortedByDescending { it.text.length }.forEach { l ->
        var from = 0
        while (true) {
            val at = all.indexOf(l.text, from).takeIf { it >= 0 } ?: break
            addLink(
                androidx.compose.ui.text.LinkAnnotation.Clickable(
                    "pay:" + l.text,
                    androidx.compose.ui.text.TextLinkStyles(SpanStyle(color = accent, fontWeight = FontWeight(700), textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)),
                ) { onLink(l) },
                at, at + l.text.length,
            )
            from = at + l.text.length
        }
    }
}

@Composable
private fun ConfirmCard(card: ChatItem.Confirm, modifier: Modifier, onAnswer: (Long, Boolean) -> Unit) {
    val c = LocalTallyColors.current
    val view = androidx.compose.ui.platform.LocalView.current
    // A change that's done gives a firm tick; one that failed gives the phone's "no" buzz.
    var lastState by remember { mutableStateOf(card.state) }
    LaunchedEffect(card.state) {
        if (card.state != lastState) when (card.state) {
            ChatItem.Confirm.State.Done -> com.chanuka.tally.ui.components.Haptics.play(view, com.chanuka.tally.ui.components.Haptics.Kind.Confirm)
            ChatItem.Confirm.State.Failed -> com.chanuka.tally.ui.components.Haptics.play(view, com.chanuka.tally.ui.components.Haptics.Kind.Reject)
            else -> Unit
        }
        lastState = card.state
    }
    val edge by animateColorAsState(
        when (card.state) {
            ChatItem.Confirm.State.Done -> c.goodInk.copy(alpha = 0.45f)
            ChatItem.Confirm.State.Failed -> c.dangerInk.copy(alpha = 0.45f)
            else -> c.accent.copy(alpha = 0.35f)
        }, tween(300), label = "edge",
    )
    Column(modifier.fillMaxWidth().glass(Tally.CardShape, strong = true).border(1.5.dp, edge, Tally.CardShape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (card.danger) Lucide.Trash else Lucide.PencilLine, null, tint = if (card.danger) c.dangerInk else c.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(card.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
        }
        Spacer(Modifier.height(10.dp))
        card.lines.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(k, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft, modifier = Modifier.width(110.dp))
                Text(v, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = c.ink, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        androidx.compose.animation.AnimatedContent(card.state, label = "state") { state ->
            when (state) {
                ChatItem.Confirm.State.Waiting -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("No", { onAnswer(card.id, false) }, Modifier.weight(1f))
                    if (card.danger) SecondaryButton("Delete", { onAnswer(card.id, true) }, Modifier.weight(1f), danger = true)
                    else PrimaryButton("Yes, do it", { onAnswer(card.id, true) }, Modifier.weight(1f))
                }
                ChatItem.Confirm.State.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = c.accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Saving…", style = MaterialTheme.typography.labelMedium, color = c.soft)
                }
                ChatItem.Confirm.State.Done -> StateLine(Lucide.CircleCheck, card.result ?: "Done", c.goodInk)
                ChatItem.Confirm.State.Cancelled -> StateLine(Lucide.X, "Left as it was", c.soft)
                ChatItem.Confirm.State.Failed -> StateLine(Lucide.Info, card.result ?: "That didn't work. Nothing was changed.", c.dangerInk)
            }
        }
    }
}

@Composable
private fun StateLine(icon: ImageVector, text: String, color: Color) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = color, modifier = Modifier.size(17.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.labelMedium, color = color)
}

@Composable
private fun NoteLine(text: String) {
    val c = LocalTallyColors.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(Modifier.clip(RoundedCornerShape(14.dp)).background(c.goodBg).padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.CircleCheck, null, tint = c.goodInk, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = c.goodInk)
        }
    }
}

@Composable
private fun ProblemCard(p: ChatItem.Problem, onRetry: () -> Unit, onSettings: () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(p.id) { com.chanuka.tally.ui.components.Haptics.play(view, com.chanuka.tally.ui.components.Haptics.Kind.Reject) }
    val c = LocalTallyColors.current
    Column(Modifier.fillMaxWidth().clip(Tally.CardShape).background(c.warnBg).padding(15.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Lucide.Info, null, tint = c.warnInk, modifier = Modifier.size(18.dp).padding(top = 1.dp))
            Spacer(Modifier.width(9.dp))
            Text(p.text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.warnInk)
        }
        Spacer(Modifier.height(10.dp))
        if (p.canRetry) SecondaryButton("Try again", onRetry) else SecondaryButton("Open Settings", onSettings)
    }
}

/** Three dots that rise in turn while DeepSeek is answering. */
@Composable
private fun Typing() {
    val c = LocalTallyColors.current
    val t = rememberInfiniteTransition(label = "dots")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { contentDescription = "Tally is answering" }) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.emberLight, c.ember))), contentAlignment = Alignment.Center) {
            Icon(Lucide.Sparkles, null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(8.dp))
        Row(Modifier.glass(RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp), elevation = 6.dp).padding(horizontal = 16.dp, vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(3) { i ->
                val y by t.animateFloat(0f, 1f, infiniteRepeatable(tween(560, delayMillis = i * 140, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "d$i")
                Box(Modifier.size(7.dp).graphicsLayer { translationY = -y * 5.dp.toPx(); alpha = 0.45f + 0.55f * y }.clip(CircleShape).background(c.accent))
            }
        }
    }
}

@Composable
private fun Composer(
    text: String, onText: (String) -> Unit, attachments: List<Attachment>, reading: Boolean, busy: Boolean, enabled: Boolean,
    onSend: () -> Unit, onAttach: () -> Unit, onVoice: () -> Unit, onRemove: (Attachment) -> Unit, modifier: Modifier = Modifier,
) {
    val c = LocalTallyColors.current
    val canSend = enabled && !busy && (text.isNotBlank() || attachments.isNotEmpty())
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(28.dp), strong = true, elevation = 18.dp).padding(6.dp)) {
        AnimatedVisibility(attachments.isNotEmpty() || reading, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.padding(start = 8.dp, top = 6.dp, end = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                attachments.forEach { a ->
                    Box {
                        Box(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(c.iconTint), contentAlignment = Alignment.Center) {
                            if (a.preview != null) Image(a.preview.asImageBitmap(), a.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Icon(Lucide.FileText, a.name, tint = c.iconInk, modifier = Modifier.size(24.dp))
                            if (a.isPdf) Text("PDF", style = MaterialTheme.typography.labelSmall, color = Color.White,
                                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(5.dp)).background(c.ember).padding(horizontal = 4.dp, vertical = 1.dp))
                        }
                        Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).pressable { onRemove(a) }, contentAlignment = Alignment.Center) {
                            Icon(Lucide.X, "Remove ${a.name}", tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                }
                if (reading) Box(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(c.iconTint), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            CircleButton(Lucide.Paperclip, "Add a receipt photo or PDF", onAttach, size = 44.dp, enabled = enabled)
            Box(Modifier.weight(1f).heightIn(min = 44.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(if (enabled) "Ask about your money…" else "Add your DeepSeek key to chat", style = MaterialTheme.typography.bodyLarge, color = c.soft)
                BasicTextField(
                    value = text, onValueChange = onText, enabled = enabled,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink),
                    cursorBrush = SolidColor(c.accent), maxLines = 5,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp).semantics { contentDescription = "Message" },
                )
            }
            val showSend = text.isNotBlank() || attachments.isNotEmpty()
            androidx.compose.animation.AnimatedContent(showSend, label = "send", transitionSpec = {
                (scaleIn(spring(dampingRatio = 0.6f, stiffness = 600f)) + fadeIn()).togetherWith(scaleOut(tween(120)) + fadeOut(tween(120)))
            }) { send ->
                if (send) Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(if (canSend) Brush.linearGradient(listOf(c.emberLight, c.ember)) else Brush.linearGradient(listOf(c.track, c.track)))
                        .pressable(enabled = canSend, onClick = onSend),
                    contentAlignment = Alignment.Center,
                ) { Icon(Lucide.ArrowUp, "Send", tint = if (canSend) Color.White else c.soft, modifier = Modifier.size(20.dp)) }
                else CircleButton(Lucide.Mic, "Speak your question", onVoice, size = 44.dp, enabled = enabled)
            }
        }
    }
}

@Composable
private fun AttachOption(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).pressable(onClick).padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(c.iconTint), contentAlignment = Alignment.Center) { Icon(icon, null, tint = c.iconInk, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.soft)
        }
        Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
    }
}

/** Reads a picked photo or PDF into pictures DeepSeek can read, with a small preview. */
private suspend fun readAttachment(context: android.content.Context, uri: Uri, pdf: Boolean): Attachment {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("empty")
    if (bytes.size > 25_000_000) error("too big")
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
            if (cur.moveToFirst()) cur.getString(0) else null
        }
    }.getOrNull() ?: if (pdf) "receipt.pdf" else "receipt.jpg"
    return if (pdf) {
        val pages = com.chanuka.tally.data.pdf.PdfPages.render(context, bytes)
        if (pages.isEmpty()) error("no pages")
        val preview = BitmapFactory.decodeByteArray(pages[0], 0, pages[0].size)?.let { Bitmap.createScaledBitmap(it, 160, (160f * it.height / it.width).toInt().coerceAtLeast(1), true) }
        Attachment(name, preview, pages, isPdf = true)
    } else {
        // Large photos are made smaller first, so they decode without running out of memory.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("not a picture")
        val bmp = rotateIfNeeded(context, uri, raw)
        val jpeg = com.chanuka.tally.data.pdf.PdfPages.jpeg(bmp)
        val preview = Bitmap.createScaledBitmap(bmp, 160, (160f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
        Attachment(name, preview, listOf(jpeg), isPdf = false)
    }
}

/** Photos from the camera are often stored sideways, with a note saying which way is up. */
private fun rotateIfNeeded(context: android.content.Context, uri: Uri, bmp: Bitmap): Bitmap {
    val degrees = runCatching {
        context.contentResolver.openInputStream(uri)?.use { s ->
            when (androidx.exifinterface.media.ExifInterface(s).getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
    }.getOrNull() ?: 0f
    if (degrees == 0f) return bmp
    val m = android.graphics.Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
}

/** The payments behind a number in an answer. */
@Composable
private fun LinkedPaymentsSheet(link: com.chanuka.tally.data.chat.AmountLink, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val list = remember(link, tally.allPurchases) {
        tally.allPurchases.filter { it.kind == com.chanuka.tally.domain.MoveKind.Spend && link.filter.matches(it) }
            .sortedWith(compareByDescending<com.chanuka.tally.domain.Purchase> { it.date }.thenByDescending { it.time })
    }
    val f = link.filter
    val what = listOfNotNull(f.category?.label, f.merchant).joinToString(" · ").ifBlank { if (f.ids != null) "Payment" else "All spending" }
    TallySheet(onDismiss, title = link.text, subtitle = "$what · ${if (f.from == f.to) f.from.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) else "${f.from.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))} to ${f.to.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))}"} · ${list.size} ${if (list.size == 1) "payment" else "payments"}") {
        com.chanuka.tally.ui.components.ListCard {
            list.take(60).forEachIndexed { i, p ->
                if (i > 0) com.chanuka.tally.ui.components.ThinDivider()
                com.chanuka.tally.ui.home.PurchaseRow(p, onClick = {})
            }
            if (list.isEmpty()) Text("Those payments aren't in Tally any more.", style = MaterialTheme.typography.bodyMedium, color = LocalTallyColors.current.soft, modifier = Modifier.padding(16.dp))
        }
    }
}

/** The Sunday summary, at the top of the chat for the week after it's written. */
@Composable
private fun WeekCard(text: String) {
    val c = LocalTallyColors.current
    val blocks = remember(text) { ChatText.parse(text) }
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp).glass(Tally.CardShape, strong = true).border(1.dp, c.accent.copy(alpha = 0.25f), Tally.CardShape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.emberLight, c.ember))), contentAlignment = Alignment.Center) {
                Icon(Lucide.CalendarDays, null, tint = Color.White, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text("Your week", style = MaterialTheme.typography.titleMedium, color = c.ink)
        }
        Spacer(Modifier.height(8.dp))
        blocks.forEach { b ->
            when (b) {
                is ChatText.Block.Para -> Text(styled(b.spans, c.ink), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
                is ChatText.Block.Bullet -> Row(Modifier.padding(top = 4.dp)) {
                    Box(Modifier.padding(top = 8.dp, end = 9.dp).size(5.dp).clip(CircleShape).background(c.accent))
                    Text(styled(b.spans, c.ink), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.ink)
                }
            }
        }
    }
}
