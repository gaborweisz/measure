package com.trainig.measure.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.trainig.measure.ui.camera.CameraScreen
import com.trainig.measure.ui.history.HistoryScreen
import com.trainig.measure.ui.home.HomeScreen
import com.trainig.measure.ui.home.HomeViewModel
import com.trainig.measure.ui.result.ResultScreen
import com.trainig.measure.ui.settings.SettingsScreen
import com.trainig.measure.ui.tutorial.TutorialScreen
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val TUTORIAL = "tutorial"
    const val CAMERA = "camera"
    const val RESULT = "result"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
}

@Composable
fun MeasureNavHost() {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            val vm: HomeViewModel = hiltViewModel()
            HomeScreen(
                vm = vm,
                onMeasure = {
                    scope.launch {
                        nav.navigate(if (vm.tutorialSeen()) Routes.CAMERA else "${Routes.TUTORIAL}?next=camera")
                    }
                },
                onOpenItem = { id -> scope.launch { if (vm.open(id)) nav.navigate(Routes.RESULT) } },
                onHistory = { nav.navigate(Routes.HISTORY) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable("${Routes.TUTORIAL}?next={next}") { entry ->
            val toCamera = entry.arguments?.getString("next") == "camera"
            TutorialScreen(onDone = {
                if (toCamera) nav.navigate(Routes.CAMERA) { popUpTo(Routes.HOME) } else nav.popBackStack()
            })
        }
        composable(Routes.CAMERA) {
            CameraScreen(
                onBack = { nav.popBackStack() },
                onHelp = { nav.navigate("${Routes.TUTORIAL}?next=back") },
                onResult = { nav.navigate(Routes.RESULT) { popUpTo(Routes.HOME) } },
            )
        }
        composable(Routes.RESULT) {
            ResultScreen(
                onBack = { nav.popBackStack(Routes.HOME, inclusive = false) },
                onRetake = { nav.navigate(Routes.CAMERA) { popUpTo(Routes.HOME) } },
            )
        }
        composable(Routes.HISTORY) {
            HistoryScreen(
                onBack = { nav.popBackStack() },
                onOpened = { nav.navigate(Routes.RESULT) },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onTutorial = { nav.navigate("${Routes.TUTORIAL}?next=back") },
            )
        }
    }
}
