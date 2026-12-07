package io.github.hamidbahreini.remember.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

// The AI tables of SPEC §4, added in database version 4 (Phase 3, SPEC §6.1–6.4).
//
// Before changing anything here, read CLAUDE.md rule 1: every schema change needs a Migration,
// a migration test and a version bump in RememberDatabase.

/** An AI provider (SPEC §6.1). Gemini is the only one for now; Claude comes later. */
enum class AiProvider(override val code: String) : Coded {
    Gemini("gemini"),
    Claude("claude"),
}

/** What an AI call was for. Each feature has its own model and thinking level in Settings, and its own line in the usage. */
enum class AiFeature(override val code: String) : Coded {
    /** Ask AI: a question in a chat, or one of its quick actions. */
    AskAi("ask_ai"),

    /** Ask AI's "Is my sentence correct?": a hint first, the corrected sentence on "Show answer". */
    CheckSentence("check_sentence"),

    /** The summary of a long thread's older part. */
    ThreadSummary("thread_summary"),

    /** "Test connection" in Settings. */
    TestConnection("test_connection"),
}

/** Who wrote a chat message. */
enum class ChatRole(override val code: String) : Coded {
    User("user"),
    Model("model"),
}

/** How an AI answer, or the call behind a usage record, ended. */
enum class AiOutcome(override val code: String) : Coded {
    Complete("complete"),

    /** Stopped by me before the end; the part that came is kept. */
    Stopped("stopped"),

    /** Ended by an error or a block; nothing usable came, or only a part. */
    Failed("failed"),
}

/** What a chat thread is about. */
enum class ChatContext(override val code: String) : Coded {
    /** A note (asked from a card or the note editor); its fields are sent with each question. */
    Note("note"),
    General("general"),
}

/**
 * One conversation in Ask AI (SPEC §6.4). It stays when its note is deleted: [noteId] becomes null.
 *
 * @property summary a summary of the thread's older part, sent instead of those messages once a thread is long;
 *   null until then
 * @property summaryThroughId the last message [summary] covers
 */
@Entity(
    tableName = "chat_thread",
    indices = [Index("noteId"), Index("updatedAt")],
    foreignKeys = [
        ForeignKey(entity = NoteEntity::class, parentColumns = ["id"], childColumns = ["noteId"], onDelete = ForeignKey.SET_NULL),
    ],
)
data class ChatThreadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val context: ChatContext,
    val noteId: Long? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
    val summary: String? = null,
    val summaryThroughId: Long? = null,
)

/**
 * A call to an AI provider, with the provider's own token counts (SPEC §6.2). Kept when the chat it served is deleted,
 * so this month's usage doesn't change afterwards.
 *
 * @property tokensOut the answer's tokens, thinking included (providers bill thinking as output)
 * @property tokensThinking the part of [tokensOut] spent on thinking
 * @property tokensCached the part of [tokensIn] the provider read from its cache
 * @property estCostMicroUsd the estimated cost at the price of the call's date, in millionths of a US dollar
 * @property paidTier whether the key was marked as paid; on the free tier nothing is charged
 */
@Entity(tableName = "usage_record", indices = [Index("at")])
data class UsageRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val provider: AiProvider,
    val model: String,
    val feature: AiFeature,
    val tokensIn: Long,
    val tokensOut: Long,
    val tokensThinking: Long = 0,
    val tokensCached: Long = 0,
    val images: Int = 0,
    val audioSeconds: Int = 0,
    val estCostMicroUsd: Long,
    val paidTier: Boolean,
    val outcome: AiOutcome,
    val at: Instant,
)

/**
 * One message of a chat thread.
 *
 * @property text what is shown; for "Is my sentence correct?" the whole answer, of which the app shows the hint first
 * @property feature what the question asked for; set on both the question and its answer
 * @property model the model that answered (as the provider reports it)
 * @property providerData the provider's own record of the answer (for Gemini: its steps, thinking included), sent back
 *   unchanged with the next question, as the provider's docs require; never shown
 * @property usageId the call that produced this answer
 */
@Entity(
    tableName = "chat_message",
    indices = [Index("threadId"), Index("usageId")],
    foreignKeys = [
        ForeignKey(entity = ChatThreadEntity::class, parentColumns = ["id"], childColumns = ["threadId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = UsageRecordEntity::class, parentColumns = ["id"], childColumns = ["usageId"], onDelete = ForeignKey.SET_NULL),
    ],
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadId: Long,
    val role: ChatRole,
    val text: String,
    val feature: AiFeature = AiFeature.AskAi,
    val provider: AiProvider? = null,
    val model: String? = null,
    val providerData: String? = null,
    @ColumnInfo(defaultValue = "complete") val outcome: AiOutcome = AiOutcome.Complete,
    val usageId: Long? = null,
    val createdAt: Instant,
)

/**
 * My own version of a built-in prompt template (SPEC §6.3). Without a row, the template in `assets/prompts/` is used.
 *
 * @property name the template's name, for example "ask_ai"
 * @property baseVersion the version of the built-in template this one was made from, so the app can say when the
 *   built-in one has changed since
 */
@Entity(tableName = "prompt_override")
data class PromptOverrideEntity(
    @PrimaryKey val name: String,
    val baseVersion: Int,
    val content: String,
    val updatedAt: Instant,
)
