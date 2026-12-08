package io.github.hamidbahreini.remember.screenshots

import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.hamidbahreini.remember.ai.AiProblem
import io.github.hamidbahreini.remember.ai.Budget
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiChatActions
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiChatDialog
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiChatScreen
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiChatUiState
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiThreadsScreen
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiThreadsUiState
import io.github.hamidbahreini.remember.ui.screens.ai.ChatLine
import io.github.hamidbahreini.remember.ui.screens.ai.ChatProblem
import io.github.hamidbahreini.remember.ui.screens.ai.ModelSwitch
import io.github.hamidbahreini.remember.ui.screens.ai.ThreadLine
import java.time.Instant
import java.util.TimeZone
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ask AI (SPEC §6.4): the saved chats, a chat about a card, a sentence check, an answer arriving, the problems. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class AskAiScreenshotTest(private val variant: ScreenshotVariant) {

    @Before
    fun zone() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC")) // times are shown in the phone's time zone
    }

    private fun chat(name: String, state: AskAiChatUiState, dialog: AskAiChatDialog? = null) = captureScreen(name, variant) {
        AskAiChatScreen(state = state, actions = object : AskAiChatActions {}, onBack = {}, onOpenAiSettings = {}, onCopy = {}, initialDialog = dialog)
    }

    private val at = Instant.parse("2026-12-07T15:00:00Z")

    private val cardChat = AskAiChatUiState(
        loaded = true,
        title = "bref",
        aboutCard = true,
        hasThread = true,
        hasKey = true,
        paidTier = true,
        comparePersian = true,
        messages = listOf(
            ChatLine(1, fromMe = true, text = "Explain this card: what it means, how it is used, and one or two example sentences."),
            ChatLine(
                2,
                fromMe = false,
                text = "**bref, brève** means *short* or *brief*.\n\n- *un bref séjour*: a short stay\n- **en bref**: in short\n\n" +
                    "False friend: in English *a brief* is also a noun (a lawyer's brief); French says *un dossier*.",
                model = "gemini-3.8-flash",
                costMicroUsd = 1_800,
                paidTier = true,
            ),
            ChatLine(3, fromMe = true, text = "Compare this card with Persian."),
            ChatLine(4, fromMe = false, text = "در فارسی می‌گوییم «کوتاه» یا «مختصر».\n\nIn Persian, «به‌طور خلاصه» is the closest to *en bref*.", model = "gemini-3.5-flash-lite", costMicroUsd = 600, paidTier = true),
        ),
    )

    private val check = AskAiChatUiState(
        loaded = true,
        title = "Hier, je suis allé au magasin",
        hasThread = true,
        hasKey = true,
        messages = listOf(
            ChatLine(1, fromMe = true, check = true, text = "Hier, je suis allé au magasin et j'ai acheté des pommes rouge."),
            ChatLine(
                2,
                fromMe = false,
                check = true,
                text = "There is one mistake near the end: an **agreement** mistake. Hint: look at the colour word.\n===ANSWER===\n" +
                    "Hier, je suis allé au magasin et j'ai acheté des pommes **rouges**.\n\nAn adjective agrees with its noun: *pommes* is feminine plural.",
                model = "gemini-3.8-flash",
                paidTier = false,
            ),
        ),
    )

    @Test
    fun `the saved chats`() = captureScreen("ask_ai_threads", variant) {
        AskAiThreadsScreen(
            state = AskAiThreadsUiState(
                loaded = true,
                threads = listOf(
                    ThreadLine(3, "bref", aboutCard = true, updatedAt = at),
                    ThreadLine(2, "Hier, je suis allé au magasin", aboutCard = false, updatedAt = at.minusSeconds(3_600)),
                    ThreadLine(1, "What's the difference between « savoir » and « connaître » ?", aboutCard = false, updatedAt = at.minusSeconds(90_000)),
                ),
            ),
            onOpen = {},
            onNewChat = {},
            onBack = {},
        )
    }

    @Test
    fun `no chats yet`() = captureScreen("ask_ai_threads_empty", variant) {
        AskAiThreadsScreen(state = AskAiThreadsUiState(loaded = true), onOpen = {}, onNewChat = {}, onBack = {})
    }

    @Test
    fun `a chat about a card, with its costs and quick actions`() = chat("ask_ai_card", cardChat)

    @Test
    fun `a new chat about a card`() = chat("ask_ai_card_new", AskAiChatUiState(loaded = true, title = "bref", aboutCard = true, hasKey = true))

    @Test
    fun `a sentence check shows its hint first`() = chat("ask_ai_check_hint", check)

    @Test
    fun `"Show answer" opens the corrected sentence`() = chat("ask_ai_check_answer", check.copy(revealed = setOf(2L)))

    @Test
    fun `an answer arriving, with Stop`() = chat(
        "ask_ai_arriving",
        AskAiChatUiState(
            loaded = true,
            title = "savoir, connaître",
            hasThread = true,
            hasKey = true,
            messages = listOf(ChatLine(1, fromMe = true, text = "What's the difference between « savoir » and « connaître » ?")),
            streaming = "**Savoir** is for facts and skills: *je sais nager*.\n\n**Connaître** is for",
        ),
    )

    @Test
    fun `the second model is asked when the first gives no answer`() = chat(
        "ask_ai_switched",
        AskAiChatUiState(
            loaded = true,
            title = "deadline",
            hasThread = true,
            hasKey = true,
            messages = listOf(ChatLine(1, fromMe = true, text = "Comment dit-on « deadline » ?")),
            streaming = "",
            switched = ModelSwitch("gemini-3.8-flash", "gemini-3.5-flash-lite"),
        ),
    )

    @Test
    fun `the second model is asked while the first one's daily limit is used up`() = chat(
        "ask_ai_switched_limit",
        AskAiChatUiState(
            loaded = true,
            title = "deadline",
            hasThread = true,
            hasKey = true,
            messages = listOf(ChatLine(1, fromMe = true, text = "Comment dit-on « deadline » ?")),
            streaming = "",
            switched = ModelSwitch("gemini-3.8-flash", "gemini-3.5-flash-lite", limitUntil = Instant.parse("2026-12-08T08:00:00Z")),
        ),
    )

    @Test
    fun `the free daily limit is used up`() = chat(
        "ask_ai_daily_limit",
        AskAiChatUiState(
            loaded = true,
            title = "Bonjour",
            hasThread = true,
            hasKey = true,
            messages = listOf(
                ChatLine(1, fromMe = true, text = "Bonjour !"),
                ChatLine(2, fromMe = false, text = "Bonjour ! Comment", outcome = AiOutcome.Failed, model = "gemini-3.8-flash", paidTier = false),
                ChatLine(3, fromMe = true, text = "Comment dit-on « deadline » ?"),
            ),
            problem = ChatProblem(AiProblem.DailyLimit, "gemini-3.8-flash", "You exceeded your current quota.", at),
        ),
    )

    @Test
    fun `a wrong key sends me to Settings`() = chat(
        "ask_ai_wrong_key",
        AskAiChatUiState(
            loaded = true,
            hasThread = true,
            title = "Bonjour",
            hasKey = true,
            messages = listOf(ChatLine(1, fromMe = true, text = "Bonjour !")),
            problem = ChatProblem(AiProblem.WrongKey, "gemini-3.8-flash", "API key not valid. Please pass a valid API key.", at),
        ),
    )

    @Test
    fun `a chat opened again after its last question got no answer`() = chat(
        "ask_ai_unanswered",
        AskAiChatUiState(
            loaded = true,
            title = "Bonjour",
            hasThread = true,
            hasKey = true,
            messages = listOf(
                ChatLine(1, fromMe = true, text = "Bonjour !"),
                ChatLine(2, fromMe = false, text = "Bonjour ! Comment puis-je t'aider ?", model = "gemini-3.8-flash", paidTier = false),
                ChatLine(3, fromMe = true, text = "Comment dit-on « deadline » ?"),
            ),
        ),
    )

    @Test
    fun `without a key`() = chat("ask_ai_no_key", AskAiChatUiState(loaded = true, hasKey = false))

    @Test
    fun `on the paid tier, 80 percent of the budget is used`() = chat("ask_ai_budget_warning", cardChat.copy(budget = Budget(paidTier = true, usd = 10, spentMicroUsd = 8_420_000)))

    private val budgetUsedUp = AskAiChatUiState(
        loaded = true,
        title = "deadline",
        hasThread = true,
        hasKey = true,
        paidTier = true,
        messages = listOf(ChatLine(1, fromMe = true, text = "Comment dit-on « deadline » ?")),
        problem = ChatProblem(AiProblem.BudgetUsedUp, "gemini-3.8-flash", null, at),
        budget = Budget(paidTier = true, usd = 10, spentMicroUsd = 10_120_000),
    )

    @Test
    fun `the budget is used up`() = chat("ask_ai_budget_used_up", budgetUsedUp)

    @Test
    fun `asking anyway`() = chat("ask_ai_ask_anyway", budgetUsedUp, AskAiChatDialog.AskAnyway)

    @Test
    fun `renaming a chat`() = chat("ask_ai_rename", cardChat, AskAiChatDialog.Rename)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
