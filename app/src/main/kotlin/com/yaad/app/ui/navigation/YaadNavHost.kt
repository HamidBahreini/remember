package com.yaad.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.yaad.app.settings.AppLanguage
import com.yaad.app.ui.screens.deck.DeckIntroDestination
import com.yaad.app.ui.screens.deckoptions.DeckOptionsDestination
import com.yaad.app.ui.screens.home.HomeDestination
import com.yaad.app.ui.screens.review.ReviewDestination
import com.yaad.app.ui.screens.settings.SettingsDestination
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

/** The app's settings. */
@Serializable
data object SettingsRoute

@Composable
fun YaadNavHost(
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    versionName: String,
    mediaDirectory: File,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(navController = navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeDestination(
                language = language,
                onLanguageChange = onLanguageChange,
                versionName = versionName,
                onOpenDeckOptions = { deckId -> navController.navigate(DeckOptionsRoute(deckId)) },
                onOpenSettings = { navController.navigate(SettingsRoute) },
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
            ReviewDestination(mediaDirectory = mediaDirectory, onBack = { navController.popBackStack() })
        }
        composable<DeckOptionsRoute> {
            DeckOptionsDestination(onBack = { navController.popBackStack() })
        }
        composable<SettingsRoute> {
            SettingsDestination(onBack = { navController.popBackStack() })
        }
    }
}
