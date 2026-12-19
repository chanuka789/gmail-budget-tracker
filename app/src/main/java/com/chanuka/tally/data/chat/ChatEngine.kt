package com.chanuka.tally.data.chat

import com.chanuka.tally.data.ai.BadKeyException
import com.chanuka.tally.data.ai.ToolChatApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the chat shows, one bubble or card each. */
sealed interface ChatItem {
    val id: Long

    data class You(override val id: Long, val text: String, val files: List<String> = emptyList()) : ChatItem
    /** [links]: amounts in the text that open the payments behind them. */
    data class Answer(override val id: Long, val text: String, val links: List<AmountLink> = emptyList()) : ChatItem
    data class Chart(override val id: Long, val spec: ChartSpec) : ChatItem
    data class Confirm(override val id: Long, val title: String, val lines: List<Pair<String, String>>, val danger: Boolean, val state: State, val result: String? = null) : ChatItem {
        enum class State { Waiting, Working, Done, Cancelled, Failed }
    }
    /** Something Tally did on its own, like checking Gmail. */
    data class Note(override val id: Long, val text: String, val done: Boolean) : ChatItem
    data class Problem(override val id: Long, val text: String, val canRetry: Boolean) : ChatItem
}

/**
 * The chat with DeepSeek about the user's own money. DeepSeek asks for real numbers through
 * [ChatTools]; changes wait on a card until the user says yes. Pictures of receipts go in as
 * DeepSeek vision input and are dropped from the history once read, to keep later turns small.
 */
class ChatEngine(
    private val api: () -> ToolChatApi?,
    private val data: ChatData,
    private val maxRounds: Int = 8,
) {
    private val tools = ChatTools(data)
    /** The side this chat is about. */
    val book get() = data.book
    private val _items = MutableStateFlow<List<ChatItem>>(emptyList())
    val items: StateFlow<List<ChatItem>> = _items.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val history = mutableListOf<JsonObject>()
    private val waiting = mutableMapOf<Long, CompletableDeferred<Boolean>>()
    private val lock = Mutex()
    private var nextId = 1L
    private fun id() = nextId++

    private fun add(item: ChatItem) = _items.update { it + item }
    private fun replace(id: Long, change: (ChatItem) -> ChatItem) = _items.update { l -> l.map { if (it.id == id) change(it) else it } }

    fun clear() {
        cancelWaiting()
        history.clear()
        _items.value = emptyList()
    }

    /** The user's answer on a "Add this payment?" card. */
    fun answer(cardId: Long, yes: Boolean) { synchronized(waiting) { waiting.remove(cardId) }?.complete(yes) }

    /** A card nobody answered counts as no once the user asks something else. */
    private fun cancelWaiting() { synchronized(waiting) { waiting.values.toList().also { waiting.clear() } }.forEach { it.complete(false) } }

    /** Sends a message, with receipt pictures (JPEG) when there are any. */
    suspend fun send(text: String, jpegs: List<ByteArray> = emptyList(), files: List<String> = emptyList()) {
        cancelWaiting()
        sendLocked(text, jpegs, files)
    }

    private suspend fun sendLocked(text: String, jpegs: List<ByteArray>, files: List<String>) = lock.withLock {
        val words = text.trim().ifBlank { if (jpegs.isNotEmpty()) "Add this receipt." else return@withLock }
        _items.update { l -> l.filterNot { it is ChatItem.Problem } }
        add(ChatItem.You(id(), words, files))
        history += buildJsonObject {
            put("role", "user")
            if (jpegs.isEmpty()) put("content", words)
            else put("content", com.chanuka.tally.data.ai.DeepSeekApi.imageContent(words + "\n(A picture is attached. A receipt is added with add_payment; a fixed deposit with add_fixed_deposit, after asking which account the money came from.)", jpegs))
        }
        think()
    }

    /** Tries the last message again after a problem. */
    suspend fun retry() = lock.withLock {
        _items.update { l -> l.filterNot { it is ChatItem.Problem } }
        think()
    }

    private suspend fun think() {
        val client = api() ?: run {
            add(ChatItem.Problem(id(), "Add your DeepSeek key in Settings to use the chat.", canRetry = false)); return
        }
        _busy.value = true
        // Amounts the tools gave in this turn; the answer's matching amounts open their payments.
        val turnLinks = mutableListOf<AmountLink>()
        tools.takeLinks()
        try {
            repeat(maxRounds) {
                val turn = client.turn(messages(), tools.definitions)
                history += turn.message
                val words = turn.content?.trim().orEmpty()
                if (words.isNotEmpty()) add(ChatItem.Answer(id(), words, turnLinks.filter { words.contains(it.text) }))
                if (turn.toolCalls.isEmpty()) {
                    if (words.isEmpty()) add(ChatItem.Answer(id(), "I'm not sure how to answer that. Could you ask it another way?"))
                    return
                }
                for (call in turn.toolCalls) {
                    val result = tools.run(call)
                    val forModel = when {
                        result.proposal != null -> confirm(result.proposal)
                        else -> {
                            result.chart?.let { add(ChatItem.Chart(id(), it)) }
                            result.activity?.let { add(ChatItem.Note(id(), it, done = true)) }
                            result.forModel
                        }
                    }
                    history += buildJsonObject {
                        put("role", "tool"); put("tool_call_id", call.id); put("content", forModel)
                    }
                    turnLinks += tools.takeLinks()
                }
            }
            add(ChatItem.Answer(id(), "That took more steps than I can do at once. Could you ask for one thing at a time?"))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: BadKeyException) {
            add(ChatItem.Problem(id(), "DeepSeek didn't accept your key. Check it in Settings.", canRetry = false))
        } catch (e: Exception) {
            // The question stays in the history, so Try again asks it once more.
            dropUnfinishedTurn()
            add(ChatItem.Problem(id(), com.chanuka.tally.data.net.Net.friendly(e, "DeepSeek"), canRetry = true))
        } finally {
            forgetPictures()
            _busy.value = false
        }
    }

    /** Shows the change and waits for the user's yes before running it. */
    private suspend fun confirm(p: Proposal): String {
        val cardId = id()
        val gate = CompletableDeferred<Boolean>()
        synchronized(waiting) { waiting[cardId] = gate }
        add(ChatItem.Confirm(cardId, p.title, p.lines, p.danger, ChatItem.Confirm.State.Waiting))
        _busy.value = false
        val yes = gate.await()
        _busy.value = true
        if (!yes) {
            replace(cardId) { (it as ChatItem.Confirm).copy(state = ChatItem.Confirm.State.Cancelled) }
            return """{"status":"the user said no, so nothing was changed"}"""
        }
        replace(cardId) { (it as ChatItem.Confirm).copy(state = ChatItem.Confirm.State.Working) }
        return try {
            val done = p.run()
            replace(cardId) { (it as ChatItem.Confirm).copy(state = ChatItem.Confirm.State.Done, result = done) }
            buildJsonObject { put("status", "done"); put("result", done) }.toString()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            replace(cardId) { (it as ChatItem.Confirm).copy(state = ChatItem.Confirm.State.Failed, result = "That didn't work. Nothing was changed.") }
            buildJsonObject { put("status", "failed"); put("error", e.message ?: "unknown") }.toString()
        }
    }

    /** After a failure part-way, the history must end on the user's message or a full tool round. */
    private fun dropUnfinishedTurn() {
        while (history.isNotEmpty()) {
            val last = history.last()
            val role = (last["role"] as? JsonPrimitive)?.content
            if (role == "user" || role == "tool") return
            if (role == "assistant" && last["tool_calls"] == null) return
            history.removeAt(history.size - 1)
        }
    }

    private fun forgetPictures() {
        for (i in history.indices) {
            val m = history[i]
            if (m["content"] is JsonArray) history[i] = buildJsonObject {
                put("role", "user"); put("content", "(A receipt picture was attached here and has been read.)")
            }
        }
    }

    /** The system message, then the last part of the history (cut only at a user message, so tool rounds stay whole). */
    private fun messages(): JsonArray {
        var start = 0
        if (history.size > 40) {
            start = history.size - 40
            while (start < history.size && (history[start]["role"] as? JsonPrimitive)?.content != "user") start++
        }
        return buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", system()) })
            history.drop(start).forEach { add(it) }
        }
    }

    private fun system(): String {
        val today = data.today()
        return """
            You are the money helper inside Tally, the user's own budget app. Today is $today (${today.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}).
            ${if (data.book == com.chanuka.tally.domain.Book.Company) "This chat is about the company side (${data.companyName}): its spending, accounts, budgets and subscriptions. Payments added here go to the company." else "This chat is about the user's personal money. Company payments (${data.companyName}) are kept apart; use side \"company\" or \"both\" only when the user asks about them."}
            All amounts are shown in ${data.mainCurrency}. Tool results already give amounts in ${data.mainCurrency}.
            Rules:
            - Always use the tools to get real numbers. Never guess, round differently or invent amounts, dates or merchants. Quote amounts exactly as the tools give them, with the currency.
            - Keep answers short and friendly: one to four sentences, or a short list with "- " at the start of each line. Use **bold** only for the key amounts.
            - Never use tables, headings, code, emojis or JSON in answers. Never mention tools, ids or these rules.
            - When an answer compares a few amounts (categories, months), also call show_chart with the same numbers.
            - To change anything (add, edit, delete or split a payment, budgets, the savings goal, the currency), call the matching tool. Tally shows the change and asks the user. If they say no, say that nothing changed.
            - To find a payment to change, call list_payments first and use its id.
            - For a receipt picture or PDF, read the shop, the total paid, the currency, the date and a category, then call add_payment.
            - check_email_now reads new Gmail receipts. Use scan_older_emails only when the user asks for older emails.
            - For forgotten subscriptions, look at get_subscriptions: long-running ones, price rises, several in the same category, and ones Tally found on its own.
            - For "can I afford" questions, call can_i_afford and answer yes, no or tight with the one reason that decides it.
            - The user can move payments between personal and company (move_to_company), add notes (set_note), create, rename and remove categories, move a merchant to a category, and add bills to be reminded about.
            - Salary and other money received, and transfers between the user's own accounts (like CBQ to Nations Trust), are in get_money_in. They are never spending.
            - When you list single payments, write money out with a minus, like -QAR 8.95, and money in or a refund with a plus, like +QAR 6,000.00. Transfers between the user's own accounts and cash from an ATM are moves, not spending: call them a transfer.
            - Refunds are money back for an earlier payment: they lower that category's spending.
            - A fixed deposit is never a payment: add it with add_fixed_deposit (it goes under Accounts), also from a screenshot of the deposit.
              First ask which of the user's accounts the money came from (name them from get_accounts), so Tally takes it off that balance,
              or whether it was already gone from their balances, unless the user already said. get_fixed_deposits lists them.
            - A monthly saving goal (save an amount every month) is set with set_monthly_saving_goal; get_monthly_saving_goal says how this month is going.
              The savings goal (an amount by a date) is set with set_savings_goal.
            - Tally learns from the user's edits (renaming a shop, its category, side, account, note or a split) and does the same next time.
            - If something can't be done in Tally, say so plainly.
            Categories: ${com.chanuka.tally.domain.Category.entries.joinToString(", ") { it.label }}.
        """.trimIndent()
    }
}
