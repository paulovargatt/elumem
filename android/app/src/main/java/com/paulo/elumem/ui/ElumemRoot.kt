package com.paulo.elumem.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.paulo.elumem.BuildConfig
import com.paulo.elumem.R
import com.paulo.elumem.capture.RecIssue
import com.paulo.elumem.capture.RecStatus
import com.paulo.elumem.capture.Recorder
import com.paulo.elumem.chat.Chat
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.AppInfo
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.Session
import com.paulo.elumem.data.VoiceProgress
import com.paulo.elumem.ui.screens.ConversationActions
import com.paulo.elumem.ui.screens.ConversationScreen
import com.paulo.elumem.ui.screens.LocalImageModel
import com.paulo.elumem.ui.screens.MemoryActions
import com.paulo.elumem.ui.screens.MemoryScreen
import com.paulo.elumem.ui.screens.RecordingActions
import com.paulo.elumem.ui.screens.RecordingScreen
import com.paulo.elumem.ui.screens.SettingsActions
import com.paulo.elumem.ui.screens.SettingsSheet
import com.paulo.elumem.ui.screens.SignInScreen
import com.paulo.elumem.ui.theme.Lumen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object ChatRoute
@Serializable object RecordingRoute
@Serializable object MemoryRoute

/** The whole app: Entrar while signed out, then the conversation and its two companions. */
@Composable
fun ElumemRoot(openChat: Flow<Unit> = emptyFlow()) {
    val ctx = LocalContext.current
    val account by Session.account(ctx).collectAsStateWithLifecycle()
    val server by produceState<String?>(null, account) { value = Session.server(ctx) }
    setSingletonImageLoaderFactory { c ->
        ImageLoader.Builder(c).components { add(OkHttpNetworkFetcherFactory(callFactory = { Api.client(c) })) }.crossfade(true).build()
    }
    CompositionLocalProvider(LocalImageModel provides { name -> server?.let { "${it.trimEnd('/')}/image/$name" } }) {
        AnimatedContent(
            account != null,
            transitionSpec = { (fadeIn(tween(420)) + scaleIn(initialScale = 1.04f, animationSpec = tween(420))) togetherWith (fadeOut(tween(240)) + scaleOut(targetScale = .97f)) },
            modifier = Modifier.fillMaxSize().background(Lumen.Ground),
            label = "session",
        ) { signed ->
            if (signed) SignedIn(openChat) else SignInScreen()
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SignedIn(openChat: Flow<Unit>) {
    val nav = rememberNavController()
    LaunchedEffect(nav) { openChat.collect { nav.popBackStack(ChatRoute, inclusive = false) } }
    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedScope provides this) {
            NavHost(
                nav, startDestination = ChatRoute, modifier = Modifier.fillMaxSize().background(Lumen.Ground),
                enterTransition = { fadeIn(tween(320)) }, exitTransition = { fadeOut(tween(240)) },
                popEnterTransition = { fadeIn(tween(320)) }, popExitTransition = { fadeOut(tween(240)) },
            ) {
                composable<ChatRoute> {
                    CompositionLocalProvider(LocalDestinationScope provides this) { ConversationRoute(nav) }
                }
                composable<RecordingRoute>(
                    enterTransition = { fadeIn(tween(360)) }, popExitTransition = { fadeOut(tween(260)) + scaleOut(targetScale = .94f) },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { RecordingRoute(nav) }
                }
                composable<MemoryRoute>(
                    enterTransition = { slideInHorizontally(tween(380)) { it / 4 } + fadeIn(tween(300)) },
                    popExitTransition = { slideOutHorizontally(tween(320)) { it / 4 } + fadeOut(tween(260)) },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { MemoryRoute(nav) }
                }
            }
        }
    }
}

private fun Context.prefs() = getSharedPreferences("ui", Context.MODE_PRIVATE)

private fun notificationsGranted(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
    (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

private fun openAppSettings(ctx: Context) {
    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun openNotificationSettings(ctx: Context) {
    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Starts a recording (asking for the microphone first when needed) and opens Gravando. */
@Composable
private fun rememberRecordStarter(nav: NavHostController, onDenied: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val go = {
        if (Recorder.state.value.status == RecStatus.Idle) Recorder.start(ctx)
        if (nav.currentDestination?.hasRoute<RecordingRoute>() != true) nav.navigate(RecordingRoute) { launchSingleTop = true }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) go() else onDenied() }
    return {
        if (Recorder.state.value.status != RecStatus.Idle || Recorder.hasPermission(ctx)) go()
        else launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
}

@Composable
private fun ConversationRoute(nav: NavHostController) {
    val ctx = LocalContext.current
    val repo = remember { Chat.get(ctx) }
    val ui by repo.ui.collectAsStateWithLifecycle()
    val rec by Recorder.state.collectAsStateWithLifecycle()
    val account by Session.account(ctx).collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var app by remember { mutableStateOf<AppInfo?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var settings by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var notifOn by remember { mutableStateOf(notificationsGranted(ctx)) }
    var asked by remember { mutableStateOf(ctx.prefs().getBoolean("notif_asked", false)) }
    val micDenied = stringResource(R.string.mic_denied)
    val server by produceState("") { value = Session.server(ctx) }

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            notifOn = notificationsGranted(ctx)
            app = Api.app(ctx)
        }
    }
    LaunchedEffect(repo) { repo.toasts.collect { toast = it; delay(3200); toast = null } }
    // replies arrive here, not as notifications, while the chat is on screen
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) AppState.chatOnScreen.value = true
            if (e == Lifecycle.Event.ON_PAUSE) AppState.chatOnScreen.value = false
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); AppState.chatOnScreen.value = false }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notifOn = ok
        if (ok) scope.launch { runCatching { com.paulo.elumem.push.Push.sync(ctx) } }
    }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val activity = ctx as? Activity
            val permanentlyDenied = asked && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
            if (permanentlyDenied) openNotificationSettings(ctx) else notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else openNotificationSettings(ctx)
    }
    val record = rememberRecordStarter(nav) {
        toast = micDenied
        val activity = ctx as? Activity
        if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)) openAppSettings(ctx)
    }

    val actions = remember(repo) {
        object : ConversationActions {
            override fun open(id: Int, n: Int) = repo.open(id, n)
            override fun shut(id: Int, n: Int) = repo.shut(id, n)
            override fun retry(id: String) = repo.retry(id)
            override fun remove(id: String) = repo.remove(id)
            override fun openAgent(name: String?) = repo.openAgent(name)
            override fun send(text: String, images: List<Uri>) { repo.send(text, images); sent = true }
            override fun stop() { repo.stopWork() }
            override fun memory() { nav.navigate(MemoryRoute) { launchSingleTop = true } }
            override fun record() = record()
            override fun openRecording() { nav.navigate(RecordingRoute) { launchSingleTop = true } }
            override fun settings() { settings = true }
            override fun notifications(enable: Boolean) {
                asked = true
                ctx.prefs().edit().putBoolean("notif_asked", true).apply()
                if (enable) askNotifications()
            }
        }
    }
    ConversationScreen(
        ui, actions, app = app, rec = rec, toast = toast,
        // the right moment: just after the first message, when a reply is now on its way
        askNotifications = sent && !asked && !notifOn && (app?.push != false),
    )
    if (settings) SettingsSheet(
        account, app, notifOn, server,
        BuildConfig.VERSION_NAME,
        object : SettingsActions {
            override fun notifications() { if (notifOn) openNotificationSettings(ctx) else askNotifications() }
            override fun signOut() { settings = false; scope.launch { Session.signOut(ctx) } }
            override fun dismiss() { settings = false }
        },
    )
}

@Composable
private fun RecordingRoute(nav: NavHostController) {
    val ctx = LocalContext.current
    val rec by Recorder.state.collectAsStateWithLifecycle()
    val issue by Recorder.issue.collectAsStateWithLifecycle()
    var lastId by remember { mutableStateOf(rec.id) }
    if (rec.id != null && rec.id != lastId) lastId = rec.id
    val transcriptFlow = remember(lastId) { lastId?.let { Outbox.transcript(ctx, it) } ?: flowOf<VoiceProgress?>(null) }
    val transcript by transcriptFlow.collectAsStateWithLifecycle(null)
    var wasActive by remember { mutableStateOf(rec.status != RecStatus.Idle) }
    LaunchedEffect(rec.status) {
        if (rec.status != RecStatus.Idle) wasActive = true
        else if (wasActive) nav.popBackStack() // finished or discarded: back to the conversation
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) Recorder.start(ctx) }
    RecordingScreen(
        rec,
        object : RecordingActions {
            override fun minimize() { nav.popBackStack() }
            override fun pause() = Recorder.pause(ctx)
            override fun resume() = Recorder.resume(ctx)
            override fun finish() = Recorder.finish(ctx)
            override fun discard() = Recorder.discard(ctx)
            override fun fixIssue(issue: RecIssue) {
                if (issue.kind == RecIssue.Kind.Permission) {
                    val activity = ctx as? Activity
                    if (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)) permission.launch(Manifest.permission.RECORD_AUDIO)
                    else openAppSettings(ctx)
                }
                Recorder.clearIssue()
            }
        },
        issue = issue,
        transcript = transcript,
    )
}

@Composable
private fun MemoryRoute(nav: NavHostController) {
    val ctx = LocalContext.current
    val repo = remember { Chat.get(ctx) }
    val memory by repo.memory.collectAsStateWithLifecycle()
    DisposableEffect(repo) {
        repo.memoryShown(true)
        onDispose { repo.memoryShown(false) }
    }
    val record = rememberRecordStarter(nav) {}
    MemoryScreen(
        memory,
        object : MemoryActions {
            override fun back() { nav.popBackStack() }
            override fun ask(question: String) { repo.send(question); nav.popBackStack() }
            override fun askByVoice() = record()
            override fun open(id: Int, n: Int) = repo.memoryOpen(id, n)
            override fun shut(id: Int, n: Int) = repo.memoryShut(id, n)
        },
    )
}
