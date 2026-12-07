package com.paulo.elumem

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.paulo.elumem.offers.Offers
import com.paulo.elumem.push.Notifications
import com.paulo.elumem.ui.ElumemRoot
import com.paulo.elumem.ui.theme.ElumemTheme
import com.paulo.elumem.ui.theme.LumenMode
import com.paulo.elumem.ui.theme.ThemeRevealHost
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

/** The single activity: splash, edge-to-edge, and the Compose app. Notification taps land on the chat. */
class MainActivity : ComponentActivity() {
    private val openChat = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        // bar icons follow the lamp, not the system (ElumemTheme keeps them in step when it is switched)
        val clear = android.graphics.Color.TRANSPARENT
        val bars = if (LumenMode.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        // exit: a 240 ms fade of the icon and the background (brand-spec §8); the app's mark is already in place
        splash.setOnExitAnimationListener { provider ->
            val ease = PathInterpolator(.4f, 0f, .2f, 1f)
            val icon: View? = runCatching { provider.iconView }.getOrNull()
            AnimatorSet().apply {
                playTogether(listOfNotNull(
                    ObjectAnimator.ofFloat(provider.view, View.ALPHA, 1f, 0f),
                    icon?.let { ObjectAnimator.ofFloat(it, View.ALPHA, 1f, 0f) },
                ))
                duration = 240
                interpolator = ease
                doOnEnd { provider.remove() }
                start()
            }
        }
        if (savedInstanceState == null) route(intent)
        setContent { ElumemTheme { ThemeRevealHost { ElumemRoot(openChat) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    /**
     * A tap on a reply notification (ours: extra open=chat; the server's: action OPEN_CHAT) opens the chat. So does
     * a time's button of an offer's notification that needs the app in front, which is then told to the server.
     */
    private fun route(intent: Intent?) {
        if (intent == null) return
        if (Offers.tapped(this, intent)) {
            openChat.tryEmit(Unit)
            return
        }
        if (intent.action == Notifications.ACTION_OPEN_CHAT || intent.getStringExtra(Notifications.EXTRA_OPEN) == Notifications.OPEN_CHAT) {
            openChat.tryEmit(Unit)
        }
    }
}
