package io.github.hamidbahreini.remember.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.hamidbahreini.remember.settings.AppLanguage
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsDestination
import io.github.hamidbahreini.remember.ui.screens.ai.AiUsageDestination
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiChatDestination
import io.github.hamidbahreini.remember.ui.screens.ai.AskAiThreadsDestination
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseDestination
import io.github.hamidbahreini.remember.ui.screens.deck.DeckIntroDestination
import io.github.hamidbahreini.remember.ui.screens.deckoptions.DeckOptionsDestination
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorDestination
import io.github.hamidbahreini.remember.ui.screens.home.HomeDestination
import io.github.hamidbahreini.remember.ui.screens.importcards.AddCardsDestination
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypeEditorDestination
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypesDestination
import io.github.hamidbahreini.remember.ui.screens.review.ReviewDestination
import io.github.hamidbahreini.remember.ui.screens.backup.BackupDestination
import io.github.hamidbahreini.remember.ui.screens.settings.SettingsDestination
import io.github.hamidbahreini.remember.ui.screens.stats.StatsDestination
import java.io.File
import kotlinx.serialization.Serializable

/** Navigation destinations. Each screen gets one route object or class here. */
@Serializable
data object HomeRoute

/** The study options of one deck. The view model reads `deckId` from the route. */
@Serializable
data class DeckOptionsRoute(val deckId: Long)

/** The introduction of a deck (a lesson's explanation), shown before studying. */
@Serializable
data class DeckIntroRoute(val deckId: Long)

/** Studying a deck. */
@Serializable
data class ReviewRoute(val deckId: Long)

/** Adding a note ([noteId] 0, optionally into [deckId]) or editing one. 0 means "none". */
@Serializable
data class NoteEditorRoute(val noteId: Long = 0, val deckId: Long = 0)

/** Adding cards to [deckId] from text a chatbot wrote (SPEC §9.2). The view model reads `deckId`. */
@Serializable
data class AddCardsRoute(val deckId: Long)

/** The app's settings. */
@Serializable
data object SettingsRoute

/** Settings → AI: the Gemini key, models, budget and prices (SPEC §6.1). */
@Serializable
data object AiSettingsRoute

@Serializable
data object AiUsageRoute

/** Ask AI's saved chats (SPEC §6.4). */
@Serializable
data object AskAiThreadsRoute

/**
 * An Ask AI chat: the thread [threadId], or with 0 a new chat; about the note [noteId] when it isn't 0 (then the chat
 * about it used last opens, if there is one).
 */
@Serializable
data class AskAiChatRoute(val threadId: Long = 0, val noteId: Long = 0)

/**
 * Backup and restore (SPEC §9). Opened from Home: [reconnect] for "Reconnect" (Google's screen comes at once);
 * [restoreFromDrive] and [restoreFromFile] for the offer on a new installation (the list of backups in Drive, or the
 * system file picker, at once).
 */
@Serializable
data class BackupRoute(val reconnect: Boolean = false, val restoreFromDrive: Boolean = false, val restoreFromFile: Boolean = false)

/** The list of note types. */
@Serializable
data object NoteTypesRoute

/** Editing one of my own note types. The view model reads `typeId`. */
@Serializable
data class NoteTypeEditorRoute(val typeId: Long)

/** Statistics, with today's goal and the streak. */
@Serializable
data object StatsRoute

/** Browse: all notes ([deckId] 0), or those of one deck and its sub-decks. The view model reads `deckId`. */
@Serializable
data class BrowseRoute(val deckId: Long = 0)

@Composable
fun RememberNavHost(
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    versionName: String,
    mediaDirectory: File,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(navController = navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeDestination(
                versionName = versionName,
                onOpenDeckOptions = { deckId -> navController.navigate(DeckOptionsRoute(deckId)) },
                onOpenSettings = { navController.navigate(SettingsRoute) },
                onOpenBackup = { reconnect -> navController.navigate(BackupRoute(reconnect)) },
                onRestore = { fromDrive -> navController.navigate(BackupRoute(restoreFromDrive = fromDrive, restoreFromFile = !fromDrive)) },
                onOpenNoteTypes = { navController.navigate(NoteTypesRoute) },
                onOpenStats = { navController.navigate(StatsRoute) },
                onOpenAskAi = { navController.navigate(AskAiThreadsRoute) },
                onAddNote = { deckId -> navController.navigate(NoteEditorRoute(deckId = deckId)) },
                onAddCardsFromText = { deckId -> navController.navigate(AddCardsRoute(deckId)) },
                onBrowse = { deckId -> navController.navigate(BrowseRoute(deckId ?: 0)) },
                // A deck with an introduction (a lesson) shows it first; any other deck starts studying at once.
                onOpenDeck = { deckId, hasIntro -> navController.navigate(if (hasIntro) DeckIntroRoute(deckId) else ReviewRoute(deckId)) },
            )
        }
        composable<DeckIntroRoute> { entry ->
            val deckId = entry.toRoute<DeckIntroRoute>().deckId
            DeckIntroDestination(
                mediaDirectory = mediaDirectory,
                onStudy = { navController.navigate(ReviewRoute(deckId)) },
                onBack = { navController.popBackStack() },
            )
        }
        composable<ReviewRoute> {
            ReviewDestination(
                mediaDirectory = mediaDirectory,
                onEditNote = { noteId -> navController.navigate(NoteEditorRoute(noteId = noteId)) },
                onAskAi = { noteId -> navController.navigate(AskAiChatRoute(noteId = noteId)) },
                onBack = { navController.popBackStack() },
            )
        }
        composable<AddCardsRoute> {
            AddCardsDestination(onBack = { navController.popBackStack() })
        }
        composable<DeckOptionsRoute> {
            DeckOptionsDestination(onBack = { navController.popBackStack() })
        }
        composable<NoteEditorRoute> {
            NoteEditorDestination(
                mediaDirectory = mediaDirectory,
                onDone = { navController.popBackStack() },
                onAskAi = { noteId -> navController.navigate(AskAiChatRoute(noteId = noteId)) },
            )
        }
        composable<BrowseRoute> {
            BrowseDestination(
                onOpenNote = { noteId -> navController.navigate(NoteEditorRoute(noteId = noteId)) },
                onBack = { navController.popBackStack() },
            )
        }
        composable<NoteTypesRoute> {
            NoteTypesDestination(onEdit = { typeId -> navController.navigate(NoteTypeEditorRoute(typeId)) }, onBack = { navController.popBackStack() })
        }
        composable<NoteTypeEditorRoute> {
            NoteTypeEditorDestination(mediaDirectory = mediaDirectory, onBack = { navController.popBackStack() })
        }
        composable<StatsRoute> {
            StatsDestination(onBack = { navController.popBackStack() })
        }
        composable<SettingsRoute> {
            SettingsDestination(
                language = language,
                onLanguageChange = onLanguageChange,
                onOpenAi = { navController.navigate(AiSettingsRoute) },
                onBack = { navController.popBackStack() },
            )
        }
        composable<AiSettingsRoute> {
            AiSettingsDestination(onBack = { navController.popBackStack() }, onOpenUsage = { navController.navigate(AiUsageRoute) })
        }
        composable<AiUsageRoute> {
            AiUsageDestination(onBack = { navController.popBackStack() })
        }
        composable<AskAiThreadsRoute> {
            AskAiThreadsDestination(
                onOpen = { threadId -> navController.navigate(AskAiChatRoute(threadId = threadId)) },
                onNewChat = { navController.navigate(AskAiChatRoute()) },
                onBack = { navController.popBackStack() },
            )
        }
        composable<AskAiChatRoute> {
            AskAiChatDestination(onBack = { navController.popBackStack() }, onOpenAiSettings = { navController.navigate(AiSettingsRoute) })
        }
        composable<BackupRoute> {
            BackupDestination(onBack = { navController.popBackStack() })
        }
    }
}
