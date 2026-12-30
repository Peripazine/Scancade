package com.scancade.scanner.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.scancade.scanner.ui.document.DocumentScreen
import com.scancade.scanner.ui.expenses.ExpensesScreen
import com.scancade.scanner.ui.idphoto.IdPhotoScreen
import com.scancade.scanner.ui.library.LibraryScreen
import com.scancade.scanner.ui.licenses.LicensesScreen
import com.scancade.scanner.ui.page.PageScreen
import com.scancade.scanner.ui.reminders.RemindersScreen
import com.scancade.scanner.ui.settings.SettingsScreen
import com.scancade.scanner.ui.sign.ManageSignaturesScreen
import com.scancade.scanner.ui.sign.SignScreen

private object Routes {
    const val LIBRARY = "library"
    const val DOCUMENT = "document/{docId}"
    const val PAGE = "page/{docId}/{pageId}"
    const val REMINDERS = "reminders"
    const val SETTINGS = "settings"
    const val LICENSES = "licenses"
    const val ID_PHOTOS = "id-photos"
    const val EXPENSES = "expenses"
    const val SIGN = "sign/{docId}/{pageId}"
    const val SIGNATURES = "signatures"

    fun document(id: Long) = "document/$id"
    fun page(docId: Long, pageId: Long) = "page/$docId/$pageId"
    fun sign(docId: Long, pageId: Long) = "sign/$docId/$pageId"
}

// A screen stays tappable for a moment while the next one fades in. A second tap then must not
// open a screen twice, or go back twice: that would leave the app blank.

private fun NavController.openFrom(entry: NavBackStackEntry, route: String) {
    if (currentBackStackEntry?.id == entry.id) navigate(route)
}

private fun NavController.backFrom(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}

@Composable
fun ScancadeNavHost(openDocumentRequest: Long?, onOpenDocumentHandled: () -> Unit) {
    val nav = rememberNavController()

    // Quick cuts between screens, which also keeps the see-through screens from overlapping.
    NavHost(
        navController = nav,
        startDestination = Routes.LIBRARY,
        enterTransition = { fadeIn(tween(140, delayMillis = 60)) },
        exitTransition = { fadeOut(tween(60)) },
    ) {
        composable(Routes.LIBRARY) { entry ->
            LibraryScreen(
                onOpenDocument = { nav.openFrom(entry, Routes.document(it)) },
                onOpenReminders = { nav.openFrom(entry, Routes.REMINDERS) },
                onOpenSettings = { nav.openFrom(entry, Routes.SETTINGS) },
                onOpenIdPhotos = { nav.openFrom(entry, Routes.ID_PHOTOS) },
                onOpenSignatures = { nav.openFrom(entry, Routes.SIGNATURES) },
                onOpenExpenses = { nav.openFrom(entry, Routes.EXPENSES) },
            )
        }
        composable(
            Routes.DOCUMENT,
            arguments = listOf(navArgument("docId") { type = NavType.LongType }),
        ) { entry ->
            val docId = entry.arguments?.getLong("docId") ?: return@composable
            // A reminder can replace the open document with another one; nothing of the first may stay.
            key(docId) {
                DocumentScreen(
                    documentId = docId,
                    onBack = { nav.backFrom(entry) },
                    onOpenPage = { pageId -> nav.openFrom(entry, Routes.page(docId, pageId)) },
                    onSign = { pageId -> nav.openFrom(entry, Routes.sign(docId, pageId)) },
                )
            }
        }
        composable(
            Routes.PAGE,
            arguments = listOf(
                navArgument("docId") { type = NavType.LongType },
                navArgument("pageId") { type = NavType.LongType },
            ),
        ) { entry ->
            val docId = entry.arguments?.getLong("docId") ?: return@composable
            val pageId = entry.arguments?.getLong("pageId") ?: return@composable
            PageScreen(
                documentId = docId, initialPageId = pageId, onBack = { nav.backFrom(entry) },
                onSign = { nav.openFrom(entry, Routes.sign(docId, it)) },
            )
        }
        composable(
            Routes.SIGN,
            arguments = listOf(
                navArgument("docId") { type = NavType.LongType },
                navArgument("pageId") { type = NavType.LongType },
            ),
        ) { entry ->
            val docId = entry.arguments?.getLong("docId") ?: return@composable
            val pageId = entry.arguments?.getLong("pageId") ?: return@composable
            SignScreen(documentId = docId, initialPageId = pageId, onBack = { nav.backFrom(entry) })
        }
        composable(Routes.SIGNATURES) { entry ->
            ManageSignaturesScreen(onBack = { nav.backFrom(entry) })
        }
        composable(Routes.REMINDERS) { entry ->
            RemindersScreen(
                onBack = { nav.backFrom(entry) },
                onOpenDocument = { nav.openFrom(entry, Routes.document(it)) },
            )
        }
        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(onBack = { nav.backFrom(entry) }, onOpenLicenses = { nav.openFrom(entry, Routes.LICENSES) }, onOpenSignatures = { nav.openFrom(entry, Routes.SIGNATURES) })
        }
        composable(Routes.LICENSES) { entry ->
            LicensesScreen(onBack = { nav.backFrom(entry) })
        }
        composable(Routes.ID_PHOTOS) { entry ->
            IdPhotoScreen(onBack = { nav.backFrom(entry) })
        }
        composable(Routes.EXPENSES) { entry ->
            ExpensesScreen(onBack = { nav.backFrom(entry) })
        }
    }

    LaunchedEffect(openDocumentRequest) {
        if (openDocumentRequest != null) {
            nav.navigate(Routes.document(openDocumentRequest)) { launchSingleTop = true }
            onOpenDocumentHandled()
        }
    }
}
