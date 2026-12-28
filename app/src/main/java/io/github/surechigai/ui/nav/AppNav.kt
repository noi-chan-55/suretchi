package io.github.surechigai.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.surechigai.AppContainer
import io.github.surechigai.container
import io.github.surechigai.ui.collection.CollectionScreen
import io.github.surechigai.ui.compose.ComposeScreen
import io.github.surechigai.ui.detail.DetailScreen
import io.github.surechigai.ui.home.HomeScreen
import io.github.surechigai.ui.settings.SettingsScreen
import io.github.surechigai.ui.setup.SetupScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

object Routes {
    const val SETUP = "setup"
    const val HOME = "home"
    const val COMPOSE = "compose"
    const val DETAIL = "detail/{id}"
    const val COLLECTION = "collection"
    const val SETTINGS = "settings"
    fun detail(id: String) = "detail/$id"
}

/** Creates a ViewModel from the app container. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val c = LocalContext.current.container
    return viewModel(key = key, initializer = { create(c) })
}

/** Current UTC epoch seconds, refreshed every minute (for "still relaying?" labels). */
@Composable
fun rememberNowSeconds(): Long {
    val c = LocalContext.current.container
    val now by produceState(c.repository.now()) {
        while (true) {
            delay(60_000)
            value = c.repository.now()
        }
    }
    return now
}

@Composable
fun AppNav(openMessage: StateFlow<String?>, onMessageOpened: () -> Unit) {
    val c = LocalContext.current.container
    val settings by produceState<Boolean?>(null) {
        value = c.repository.settings().onboardingDone
    }
    val done = settings
    if (done == null) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    val nav = rememberNavController()
    val start = remember { if (done) Routes.HOME else Routes.SETUP }
    val pending by openMessage.collectAsState()

    LaunchedEffect(pending) {
        val id = pending ?: return@LaunchedEffect
        if (c.repository.settings().onboardingDone) {
            nav.navigate(Routes.detail(id)) { launchSingleTop = true }
        }
        onMessageOpened()
    }

    NavHost(navController = nav, startDestination = start) {
        composable(Routes.SETUP) {
            SetupScreen(onFinished = {
                nav.navigate(Routes.HOME) { popUpTo(Routes.SETUP) { inclusive = true } }
            })
        }
        composable(Routes.HOME) {
            HomeScreen(
                onCompose = { nav.navigate(Routes.COMPOSE) },
                onOpen = { nav.navigate(Routes.detail(it)) },
                onCollection = { nav.navigate(Routes.COLLECTION) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.COMPOSE) {
            ComposeScreen(onClose = { nav.popBackStack() })
        }
        composable(
            Routes.DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            DetailScreen(
                messageId = entry.arguments?.getString("id").orEmpty(),
                onBack = { if (!nav.popBackStack()) nav.navigate(Routes.HOME) },
            )
        }
        composable(Routes.COLLECTION) {
            CollectionScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { nav.popBackStack() })
        }
    }
}
