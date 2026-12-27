package com.inkrest.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.ui.about.AboutScreen
import com.inkrest.app.ui.advanced.AdvancedScreen
import com.inkrest.app.ui.batch.BatchScreen
import com.inkrest.app.ui.batch.PagePrepareScreen
import com.inkrest.app.ui.capture.CaptureScreen
import com.inkrest.app.ui.diagnosis.DiagnosisScreen
import com.inkrest.app.ui.editor.EditorScreen
import com.inkrest.app.ui.home.HomeScreen
import com.inkrest.app.ui.library.LibraryScreen
import com.inkrest.app.ui.premium.PremiumScreen
import com.inkrest.app.ui.recognition.RecognitionScreen
import com.inkrest.app.ui.settings.SettingsScreen

private object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val PREMIUM = "premium"
    const val ABOUT = "about"
    const val CAPTURE = "capture"
    const val DIAGNOSIS = "diagnosis/{docId}"
    const val EDITOR = "editor/{docId}?prefer={prefer}"
    const val BATCH = "batch/{batchId}"
    const val PREPARE_PAGE = "prepare/{docId}"
    const val RECOGNITION = "recognition/{docId}"
    const val ADVANCED = "advanced/{docId}"

    fun diagnosis(documentId: String): String = "diagnosis/$documentId"
    fun editor(documentId: String, preferredVariant: RecoveryVariant? = null): String =
        "editor/$documentId?prefer=${preferredVariant?.name.orEmpty()}"
    fun batch(batchId: String): String = "batch/$batchId"
    fun preparePage(documentId: String): String = "prepare/$documentId"
    fun recognition(documentId: String): String = "recognition/$documentId"
    fun advanced(documentId: String): String = "advanced/$documentId"
}

@Composable
fun InkrestApp() {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                onCaptureDocument = { navController.navigate(Routes.CAPTURE) },
                onOpenLibrary = {
                    navController.navigate(Routes.LIBRARY) {
                        launchSingleTop = true
                    }
                },
                onOpenDocument = { documentId, hasVersions ->
                    val route = if (hasVersions) {
                        Routes.editor(documentId)
                    } else {
                        Routes.diagnosis(documentId)
                    }
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                },
                onOpenBatch = { batchId ->
                    navController.navigate(Routes.batch(batchId)) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(Routes.LIBRARY) {
            LibraryScreen(
                onHome = {
                    val popped = navController.popBackStack(Routes.HOME, inclusive = false)
                    if (!popped) {
                        navController.navigate(Routes.HOME) {
                            popUpTo(0)
                        }
                    }
                },
                onOpenSettings = {
                    navController.navigate(Routes.SETTINGS) {
                        launchSingleTop = true
                    }
                },
                onOpenPremium = {
                    navController.navigate(Routes.PREMIUM) {
                        launchSingleTop = true
                    }
                },
                onOpenAbout = {
                    navController.navigate(Routes.ABOUT) {
                        launchSingleTop = true
                    }
                },
                onOpenDocument = { documentId, hasVersions ->
                    val route = if (hasVersions) {
                        Routes.editor(documentId)
                    } else {
                        Routes.diagnosis(documentId)
                    }
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen()
        }
        composable(Routes.PREMIUM) {
            PremiumScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.CAPTURE) {
            CaptureScreen(
                onBack = { navController.popBackStack() },
                onOpenDocument = { documentId ->
                    navController.navigate(Routes.diagnosis(documentId)) {
                        popUpTo(Routes.HOME)
                    }
                },
            )
        }
        composable(
            route = Routes.DIAGNOSIS,
            arguments = listOf(navArgument("docId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val documentId = backStackEntry.arguments?.getString("docId").orEmpty()
            DiagnosisScreen(
                documentId = documentId,
                onBack = { navController.popBackStack() },
                onOpenEditor = { id, preferredVariant ->
                    navController.navigate(Routes.editor(id, preferredVariant)) {
                        popUpTo(Routes.HOME)
                    }
                },
                onOpenAdvanced = { id ->
                    navController.navigate(Routes.advanced(id)) {
                        popUpTo(Routes.HOME)
                    }
                },
            )
        }
        composable(
            route = Routes.EDITOR,
            arguments = listOf(
                navArgument("docId") { type = NavType.StringType },
                navArgument("prefer") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            val documentId = backStackEntry.arguments?.getString("docId").orEmpty()
            val preferredVariant = backStackEntry.arguments
                ?.getString("prefer")
                ?.let { stored -> RecoveryVariant.fromStored(stored) }
            EditorScreen(
                documentId = documentId,
                preferredVariant = preferredVariant,
                onBack = { navController.popBackStack() },
                onOpenBatch = { batchId ->
                    navController.navigate(Routes.batch(batchId)) {
                        launchSingleTop = true
                    }
                },
                onOpenRecognition = { id ->
                    navController.navigate(Routes.recognition(id)) {
                        launchSingleTop = true
                    }
                },
                onOpenAdvanced = { id ->
                    navController.navigate(Routes.advanced(id)) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(
            route = Routes.BATCH,
            arguments = listOf(navArgument("batchId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val batchId = backStackEntry.arguments?.getString("batchId").orEmpty()
            BatchScreen(
                batchId = batchId,
                onBack = { navController.popBackStack() },
                onOpenPage = { documentId, hasVersions ->
                    val route = if (hasVersions) {
                        Routes.editor(documentId)
                    } else {
                        Routes.preparePage(documentId)
                    }
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(
            route = Routes.PREPARE_PAGE,
            arguments = listOf(navArgument("docId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val documentId = backStackEntry.arguments?.getString("docId").orEmpty()
            PagePrepareScreen(
                documentId = documentId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.RECOGNITION,
            arguments = listOf(navArgument("docId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val documentId = backStackEntry.arguments?.getString("docId").orEmpty()
            RecognitionScreen(
                documentId = documentId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.ADVANCED,
            arguments = listOf(navArgument("docId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val documentId = backStackEntry.arguments?.getString("docId").orEmpty()
            AdvancedScreen(
                documentId = documentId,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
