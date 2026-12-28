package io.github.surechigai

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.surechigai.service.MeshService
import io.github.surechigai.ui.nav.AppNav
import io.github.surechigai.ui.theme.SurechigaiTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Message to open from a notification tap. */
    private val openMessage = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            SurechigaiTheme {
                AppNav(openMessage = openMessage, onMessageOpened = { openMessage.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            if (container.repository.settings().onboardingDone) MeshService.start(applicationContext)
        }
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_MESSAGE_ID)?.let { openMessage.value = it }
    }

    companion object {
        const val EXTRA_MESSAGE_ID = "io.github.surechigai.extra.MESSAGE_ID"
    }
}
