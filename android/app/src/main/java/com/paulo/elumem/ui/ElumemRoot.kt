package com.paulo.elumem.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.navigation.toRoute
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
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.data.Account
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.AppInfo
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Intro
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.Page
import com.paulo.elumem.data.PageDoc
import com.paulo.elumem.data.Session
import com.paulo.elumem.data.Todo
import com.paulo.elumem.data.VoiceProgress
import com.paulo.elumem.push.Reminders
import com.paulo.elumem.ui.screens.ConversationActions
import com.paulo.elumem.ui.screens.ConversationScreen
import com.paulo.elumem.ui.screens.Greet
import com.paulo.elumem.ui.screens.IntroOverlay
import com.paulo.elumem.ui.screens.greeting
import com.paulo.elumem.ui.screens.helloOf
import com.paulo.elumem.ui.screens.wordEnds
import com.paulo.elumem.ui.screens.LocalImageModel
import com.paulo.elumem.ui.screens.MemoryActions
import com.paulo.elumem.ui.screens.MemoryScreen
import com.paulo.elumem.ui.screens.PageActions
import com.paulo.elumem.ui.screens.PageScreen
import com.paulo.elumem.ui.screens.PageState
import com.paulo.elumem.ui.screens.PagesActions
import com.paulo.elumem.ui.screens.PagesScreen
import com.paulo.elumem.ui.screens.RecordingActions
import com.paulo.elumem.ui.screens.RecordingScreen
import com.paulo.elumem.ui.screens.RemindersActions
import com.paulo.elumem.ui.screens.RemindersScreen
import com.paulo.elumem.ui.screens.TodosActions
import com.paulo.elumem.ui.screens.TodosScreen
import com.paulo.elumem.hands.Hands
import com.paulo.elumem.offers.Offers
import com.paulo.elumem.senses.Heard
import com.paulo.elumem.senses.HeardService
import com.paulo.elumem.senses.Senses
import com.paulo.elumem.ui.components.GlassDialog
import com.paulo.elumem.ui.screens.SettingsActions
import com.paulo.elumem.ui.screens.SettingsSheet
import com.paulo.elumem.ui.screens.SignInScreen
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

@Serializable object ChatRoute
@Serializable object RecordingRoute
@Serializable object MemoryRoute
@Serializable object RemindersRoute
@Serializable object PagesRoute
@Serializable object TodosRoute
/** A page Elumem wrote, by its name; [title] is for the bar while it is fetched. */
@Serializable data class PageRoute(val name: String, val title: String)

/** The whole app: Entrar while signed out, then the conversation and its two companions. */
// the story's flag is also read straight (below, beside the collected one): the account and the flag are set
// together, and the first signed-in frame must not show the chat before the story while the flag's collector catches up
@SuppressLint("StateFlowValueCalledInComposition")
@Composable
fun ElumemRoot(openChat: Flow<Unit> = emptyFlow()) {
    val ctx = LocalContext.current
    val account by Session.account(ctx).collectAsStateWithLifecycle()
    // the account whose welcome story is still to be told (read straight from the flow too: it is set with the
    // session, and the first signed-in frame must already know)
    val intro by Session.intro(ctx).collectAsStateWithLifecycle()
    val server by produceState<String?>(null, account) { value = Session.server(ctx) }
    setSingletonImageLoaderFactory { c ->
        ImageLoader.Builder(c).components { add(OkHttpNetworkFetcherFactory(callFactory = { Api.client(c) })) }.crossfade(true).build()
    }
    val reduced = Elumem.reducedMotion
    CompositionLocalProvider(LocalImageModel provides { name -> server?.let { "${it.trimEnd('/')}/image/$name" } }) {
        AnimatedContent(
            account != null,
            transitionSpec = {
                // into the story: a plain crossfade, so Entrar's stage and the story's read as one stage
                val story = targetState && introFor(Session.account(ctx).value, Session.intro(ctx).value) != null
                if (reduced) fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                else if (story) fadeIn(tween(420, easing = Motion.EmphasizedDecelerate)) togetherWith fadeOut(tween(240, easing = Motion.EmphasizedAccelerate))
                else (fadeIn(tween(420, easing = Motion.EmphasizedDecelerate)) + scaleIn(tween(520, easing = Motion.Emphasized), initialScale = 1.04f)) togetherWith
                    (fadeOut(tween(240, easing = Motion.EmphasizedAccelerate)) + scaleOut(tween(240, easing = Motion.EmphasizedAccelerate), targetScale = .97f))
            },
            modifier = Modifier.fillMaxSize().background(Lumen.Ground),
            label = "session",
        ) { signed ->
            if (signed) SignedIn(openChat, introFor(account, intro ?: Session.intro(ctx).value)) else SignInScreen()
        }
    }
}

/** The account to tell the welcome story to: the signed-in one, when the pending story is its own. */
internal fun introFor(account: Account?, intro: String?): Account? = account?.takeIf { intro != null && it.id == intro }

/**
 * The moves between screens, one vocabulary. Memória pushes in from the right (a fifth of the width, fading in)
 * while the conversation recedes under it (96 %, fading); back reverses both. Every route defines its pop
 * transitions, so the predictive back gesture (Android 14+) scrubs them under the finger. Gravando only fades:
 * its mark flies there as a shared element ([sharedHero]), and a scaling parent would throw that flight off.
 */
private object NavMotion {
    private const val PUSH = 380
    private const val POP = 320
    private const val FADE_IN = 320
    private const val FADE_OUT = 240

    fun pushIn(): EnterTransition =
        slideInHorizontally(tween(PUSH, easing = Motion.Emphasized)) { it / 5 } + fadeIn(tween(PUSH * 2 / 3, easing = Motion.EmphasizedDecelerate))
    fun recede(): ExitTransition =
        scaleOut(tween(PUSH, easing = Motion.Emphasized), targetScale = .96f) + fadeOut(tween(PUSH, easing = Motion.Emphasized))
    fun popOut(): ExitTransition =
        slideOutHorizontally(tween(POP, easing = Motion.Emphasized)) { it / 5 } + fadeOut(tween(POP, easing = Motion.Emphasized))
    fun comeBack(): EnterTransition =
        scaleIn(tween(POP, easing = Motion.Emphasized), initialScale = .96f) + fadeIn(tween(POP, easing = Motion.Emphasized))

    fun fadeInto(): EnterTransition = fadeIn(tween(FADE_IN, easing = Motion.EmphasizedDecelerate))
    fun fadeAway(): ExitTransition = fadeOut(tween(FADE_OUT, easing = Motion.EmphasizedAccelerate))
}

/**
 * The signed-in app: the conversation and its companions, and over them, while [introFor] is set, the welcome story
 * (outside the shared-transition scope; the chat under it is composed, loads, and is hidden from TalkBack). The story
 * stays until its hand-off has played, even after its flag is cleared as the hand-off starts.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SignedIn(openChat: Flow<Unit>, introFor: Account?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf<Account?>(null) }
    val story = introFor ?: leaving
    val anchors = remember { IntroAnchors() }
    val night = remember { ctx.prefs().getBoolean("night", true) }
    CompositionLocalProvider(LocalIntroAnchors provides (if (story != null) anchors else null)) {
        Box(Modifier.fillMaxSize()) {
            SignedInNav(openChat, if (story != null) Modifier.clearAndSetSemantics {} else Modifier)
            if (story != null) key(story.id) {
                IntroOverlay(
                    story, night, anchors,
                    onDone = { kind ->
                        leaving = story
                        AppState.intro.value = kind
                        scope.launch { Session.introDone(ctx) }
                    },
                    onGone = { leaving = null },
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SignedInNav(openChat: Flow<Unit>, modifier: Modifier) {
    val nav = rememberNavController()
    val reduced = Elumem.reducedMotion
    LaunchedEffect(nav) { openChat.collect { nav.popBackStack(ChatRoute, inclusive = false) } }
    SharedTransitionLayout(modifier) {
        CompositionLocalProvider(LocalSharedScope provides this) {
            NavHost(
                nav, startDestination = ChatRoute, modifier = Modifier.fillMaxSize().background(Lumen.Ground),
                enterTransition = { NavMotion.fadeInto() }, exitTransition = { NavMotion.fadeAway() },
                popEnterTransition = { NavMotion.fadeInto() }, popExitTransition = { NavMotion.fadeAway() },
            ) {
                composable<ChatRoute>(
                    exitTransition = {
                        val pushed = targetState.destination.let { it.hasRoute<MemoryRoute>() || it.hasRoute<RemindersRoute>() || it.hasRoute<TodosRoute>() || it.hasRoute<PagesRoute>() || it.hasRoute<PageRoute>() }
                        if (!reduced && pushed) NavMotion.recede() else NavMotion.fadeAway()
                    },
                    popEnterTransition = {
                        val popped = initialState.destination.let { it.hasRoute<MemoryRoute>() || it.hasRoute<RemindersRoute>() || it.hasRoute<TodosRoute>() || it.hasRoute<PagesRoute>() || it.hasRoute<PageRoute>() }
                        if (!reduced && popped) NavMotion.comeBack() else NavMotion.fadeInto()
                    },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { ConversationRoute(nav) }
                }
                composable<RecordingRoute>(
                    enterTransition = { fadeIn(tween(360, easing = Motion.EmphasizedDecelerate)) },
                    popExitTransition = {
                        if (reduced) NavMotion.fadeAway()
                        else fadeOut(tween(260, easing = Motion.Emphasized)) + scaleOut(tween(260, easing = Motion.Emphasized), targetScale = .94f)
                    },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { RecordingRoute(nav) }
                }
                composable<MemoryRoute>(
                    enterTransition = { if (reduced) NavMotion.fadeInto() else NavMotion.pushIn() },
                    popExitTransition = { if (reduced) NavMotion.fadeAway() else NavMotion.popOut() },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { MemoryRoute(nav) }
                }
                composable<RemindersRoute>(
                    enterTransition = { if (reduced) NavMotion.fadeInto() else NavMotion.pushIn() },
                    popExitTransition = { if (reduced) NavMotion.fadeAway() else NavMotion.popOut() },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { RemindersRoute(nav) }
                }
                composable<PagesRoute>(
                    enterTransition = { if (reduced) NavMotion.fadeInto() else NavMotion.pushIn() },
                    popExitTransition = { if (reduced) NavMotion.fadeAway() else NavMotion.popOut() },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { PagesRoute(nav) }
                }
                composable<TodosRoute>(
                    enterTransition = { if (reduced) NavMotion.fadeInto() else NavMotion.pushIn() },
                    popExitTransition = { if (reduced) NavMotion.fadeAway() else NavMotion.popOut() },
                ) {
                    CompositionLocalProvider(LocalDestinationScope provides this) { TodosRoute(nav) }
                }
                composable<PageRoute>(
                    enterTransition = { if (reduced) NavMotion.fadeInto() else NavMotion.pushIn() },
                    popExitTransition = { if (reduced) NavMotion.fadeAway() else NavMotion.popOut() },
                ) { entry ->
                    CompositionLocalProvider(LocalDestinationScope provides this) { PageRoute(nav, entry.toRoute<PageRoute>()) }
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

/** Android's "acesso a notificações": this app's own switch where the system has such a screen, else the list of apps. */
private fun openListenerSettings(ctx: Context) {
    val own = if (Build.VERSION.SDK_INT < 30) null else Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(ctx, HeardService::class.java).flattenToString())
    for (intent in listOfNotNull(own, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
        if (runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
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
    var exact by remember { mutableStateOf(com.paulo.elumem.push.Reminders.exact(ctx)) }
    var asked by remember { mutableStateOf(ctx.prefs().getBoolean("notif_asked", false)) }
    val micDenied = stringResource(R.string.mic_denied)
    val server by produceState("") { value = Session.server(ctx) }
    val reminders by Reminders.list(ctx).collectAsStateWithLifecycle()
    val senses by Senses.choice(ctx).collectAsStateWithLifecycle()
    val sensesDenied = stringResource(R.string.senses_denied)
    // what the phone overhears on WhatsApp: turning it on explains first, then sends the person to Android's own
    // screen (no dialog of the system's grants this), and it is on once they come back having allowed it
    val heard by Heard.on(ctx).collectAsStateWithLifecycle()
    var heardAsk by remember { mutableStateOf(false) }
    var heardWanted by rememberSaveable { mutableStateOf(false) }
    val reduced = Elumem.reducedMotion
    // the welcome story is up over this chat: its hello waits, about to be said (Hold), until the story hands over;
    // then it is said a word at a time (Reveal) and stands as it is (Done). Straight to Done with animations off.
    // A reveal is only this composition's: one restored (the route left mid-reveal, a rotation) shows it whole.
    var phase by rememberSaveable(stateSaver = GreetingSaver) {
        mutableStateOf(if (!reduced && account != null && Session.intro(ctx).value == account?.id) Greeting.Hold else Greeting.Done)
    }
    var said by remember { mutableStateOf("") }
    var greet by remember { mutableStateOf(Greet.None) }
    val staged = if (phase == Greeting.Done) null else greeting(ui.items, said)
    // they already wrote (elsewhere): nothing to stage
    LaunchedEffect(phase, staged == null) { if (phase != Greeting.Done && staged == null) phase = Greeting.Done }
    // a story that ended without handing over (the app closed meanwhile) never leaves the hello unsaid
    val pending by Session.intro(ctx).collectAsStateWithLifecycle()
    // a hold restored after the hand-off was taken (the route came back, a rotation) has nothing left to wait for
    val sawStory = remember { Session.intro(ctx).value != null }
    LaunchedEffect(pending == null) {
        if (pending == null && phase == Greeting.Hold) {
            if (sawStory || AppState.intro.value != null) delay(GREET_STRANDED_MS)
            if (phase == Greeting.Hold) phase = Greeting.Done
        }
    }

    // a turn ended (or the chat just opened): it may have made, moved or cancelled a reminder, or asked this
    // phone to do something
    LaunchedEffect(ui.busy) { if (!ui.busy) { Reminders.kick(ctx); Hands.kick(ctx); Offers.kick(ctx) } }
    // what Elumem offers to schedule: its cards above the composer. One made in this turn shows as soon as its
    // call does (a moment before the server has it, so look twice), without waiting for the turn's end
    val offers by Offers.open.collectAsStateWithLifecycle()
    val offered = ui.items.count { it is ChatItem.Tool && it.call?.name == "offer" }
    LaunchedEffect(offered) { if (offered > 0) repeat(2) { delay(900); Offers.kick(ctx) } }
    LaunchedEffect(Unit) { Offers.notices.collect { toast = it; delay(3200); toast = null } }
    // Elumem is asking right now (its tool waits a few seconds for this phone's answer, so it can say "done" and
    // mean it): look at once, and again, since the call shows here a moment before the server has the ask
    val asking = ui.items.count { it is ChatItem.Tool && it.detail == null && (it.call?.name == "event" || it.call?.name == "alarm") }
    LaunchedEffect(asking) { if (asking > 0) repeat(4) { Hands.kick(ctx); delay(1200) } }
    // an event came and the calendar isn't allowed yet: Android asks, here where the person just asked for it
    val handsWants by Hands.wants.collectAsStateWithLifecycle()
    val handsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        scope.launch { Hands.answered(ctx, got.isNotEmpty() && got.values.all { it }) }
    }
    LaunchedEffect(handsWants) { if (handsWants) handsLauncher.launch(Hands.PERMISSIONS) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            notifOn = notificationsGranted(ctx)
            exact = com.paulo.elumem.push.Reminders.exact(ctx)
            if (heardWanted) {
                heardWanted = false
                if (Heard.allowed(ctx)) Heard.set(ctx, true) else toast = sensesDenied
            }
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
    // what the phone tells by itself: a switch turned on asks Android first, and stays off if that says no
    fun sensesRefused(permission: String) {
        toast = sensesDenied
        val activity = ctx as? Activity
        if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) openAppSettings(ctx)
    }
    val placeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scope.launch { Senses.setPlace(ctx, true) } else sensesRefused(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scope.launch { Senses.setCalendar(ctx, true) } else sensesRefused(Manifest.permission.READ_CALENDAR)
    }
    val record = rememberRecordStarter(nav) {
        toast = micDenied
        val activity = ctx as? Activity
        if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)) openAppSettings(ctx)
    }
    // the story handed over: the mark lands, the hello is said, then what the person chose
    LaunchedEffect(Unit) {
        AppState.intro.filterNotNull().collect { kind ->
            AppState.intro.value = null
            // the person already read the question: the recording starts as the mark lands, the hello waits for them
            if (kind == Intro.Record) launch { delay(RECORD_AFTER_MS); record() }
            delay(LANDING_MS)
            if (phase != Greeting.Done) {
                val hello = withTimeoutOrNull(HELLO_WAIT_MS) { repo.ui.map { helloOf(it.items) }.first { it != null } }
                if (hello == null || phase == Greeting.Done) {
                    phase = Greeting.Done
                } else {
                    phase = Greeting.Reveal
                    for (end in wordEnds(hello)) {
                        said = hello.substring(0, end)
                        delay(WORD_MS)
                    }
                    // the reply logged replaces the live row in place, and the chat's own tick says it is all there
                    phase = Greeting.Done
                }
            }
            greet = when (kind) {
                Intro.Land -> Greet(beckon = true, focus = false)
                Intro.Type -> Greet(beckon = false, focus = true)
                Intro.Record -> Greet.None
            }
            if (kind == Intro.Land) {
                delay(BECKON_SPAN_MS)
                greet = Greet.None
            }
        }
    }

    val actions = remember(repo) {
        object : ConversationActions {
            override fun open(id: Int, n: Int) = repo.open(id, n)
            override fun shut(id: Int, n: Int) = repo.shut(id, n)
            override fun retry(id: String) = repo.retry(id)
            override fun remove(id: String) = repo.remove(id)
            override fun openAgent(name: String?) = repo.openAgent(name)
            override fun openPage(name: String, title: String) { nav.navigate(PageRoute(name, title)) { launchSingleTop = true } }
            // writing instead of tapping answers what was offered: its cards go, and Elumem reads the message
            override fun send(text: String, images: List<Uri>) { repo.send(text, images); sent = true; Offers.wrote(ctx) }
            override fun takeOffer(id: Long, n: Int, done: () -> Unit) { scope.launch { Offers.take(ctx, id, n); done() } }
            override fun refuseOffer(id: Long) { scope.launch { Offers.refuse(ctx, id) } }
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
        if (staged != null) ui.copy(items = staged) else ui, actions, app = app, rec = rec, toast = toast, offers = offers,
        // the right moment: just after the first message, when a reply is now on its way
        askNotifications = sent && !asked && !notifOn && (app?.push != false),
        greet = greet,
    )
    if (settings) SettingsSheet(
        account, app, notifOn, server,
        BuildConfig.VERSION_NAME,
        object : SettingsActions {
            override fun notifications() { if (notifOn) openNotificationSettings(ctx) else askNotifications() }
            override fun reminders() { settings = false; nav.navigate(RemindersRoute) { launchSingleTop = true } }
            override fun todos() { settings = false; nav.navigate(TodosRoute) { launchSingleTop = true } }
            override fun pages() { settings = false; nav.navigate(PagesRoute) { launchSingleTop = true } }
            override fun place() = when {
                senses.place -> { scope.launch { Senses.setPlace(ctx, false) }; Unit }
                Senses.granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) -> { scope.launch { Senses.setPlace(ctx, true) }; Unit }
                else -> placeLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            override fun calendar() = when {
                senses.calendar -> { scope.launch { Senses.setCalendar(ctx, false) }; Unit }
                Senses.granted(ctx, Manifest.permission.READ_CALENDAR) -> { scope.launch { Senses.setCalendar(ctx, true) }; Unit }
                else -> calendarLauncher.launch(Manifest.permission.READ_CALENDAR)
            }
            override fun whatsapp() = when {
                heard -> { scope.launch { Heard.set(ctx, false) }; Unit }
                Heard.allowed(ctx) -> { scope.launch { Heard.set(ctx, true) }; Unit }
                else -> { heardAsk = true }
            }
            override fun exactAlarms() {
                // the system's own page for this one app ("Alarmes e lembretes"); the leave given, ReminderReceiver
                // sets the alarms again, exact
                // (a phone without that page: the app's own, where "Alarmes e lembretes" is too)
                if (Build.VERSION.SDK_INT >= 31) runCatching {
                    ctx.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName)))
                }.onFailure { runCatching { openAppSettings(ctx) } }
            }
            override fun privacy() {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(server.trimEnd('/') + "/privacidade"))) }
            }
            override fun signOut() { settings = false; scope.launch { Session.signOut(ctx) } }
            override fun dismiss() { settings = false }
        },
        reminders = reminders?.reminders?.size,
        exact = exact,
        senses = senses,
        heard = heard,
    )
    if (heardAsk) GlassDialog(
        stringResource(R.string.heard_ask_title), stringResource(R.string.heard_ask_body), stringResource(R.string.heard_ask_go),
        onConfirm = { heardAsk = false; heardWanted = true; openListenerSettings(ctx) }, onDismiss = { heardAsk = false },
        dismiss = stringResource(R.string.heard_ask_no),
    )
}

/** The hello under the welcome story: waiting to be said, being said, said. */
internal enum class Greeting { Hold, Reveal, Done }

/**
 * Keeps a [Greeting] across a recreation, a reveal as said: the word reveal runs in the composition that started it,
 * and a new one (the route came back, the activity was recreated) has nothing to bring it to its end.
 */
internal val GreetingSaver = Saver<Greeting, String>(
    save = { (if (it == Greeting.Reveal) Greeting.Done else it).name },
    restore = { Greeting.valueOf(it) },
)

/** The mark's landing in the top bar, before the hello is said. */
private const val LANDING_MS = 520L
/** How long the hand-off waits for the hello to have arrived; past it, the hello shows as it comes. */
private const val HELLO_WAIT_MS = 4_000L
/** One word of the hello every so often (about 45 words: 1.3 s). */
private const val WORD_MS = 28L
/** Chose to talk: the recording starts this long after the hand-off began (the mark has landed). */
private const val RECORD_AFTER_MS = 600L
/** The microphone beckons once (two rings, starting 900 ms in), then the request is dropped. */
private const val BECKON_SPAN_MS = 3_000L
/** A hello still held this long after the story's flag went away was stranded (the story never handed over). */
private const val GREET_STRANDED_MS = 6_000L

/** Lembretes: the list the phone keeps, fetched again as the screen opens. */
@Composable
private fun RemindersRoute(nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list by Reminders.list(ctx).collectAsStateWithLifecycle()
    var offline by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { offline = !Reminders.sync(ctx) }
    RemindersScreen(
        list?.reminders, offline,
        object : RemindersActions {
            override fun back() { nav.popBackStack() }
            override fun cancel(id: Long) { scope.launch { offline = !Reminders.cancel(ctx, id) } }
        },
    )
}

/**
 * Pendências: the list Elumem keeps, fetched as the screen opens. A tick takes the item off the screen at once,
 * then tells the server; the list read back after it is what stands (one the server didn't hear of comes back).
 */
@Composable
private fun TodosRoute(nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var todos by remember { mutableStateOf<List<Todo>?>(null) }
    var offline by remember { mutableStateOf(false) }
    suspend fun load() {
        val got = Api.todos(ctx)
        offline = got == null
        if (got != null) todos = got
    }
    LaunchedEffect(Unit) { load() }
    TodosScreen(
        todos, offline,
        object : TodosActions {
            override fun back() { nav.popBackStack() }
            override fun done(id: Long) {
                todos = todos?.filterNot { it.id == id }
                scope.launch { Api.todoDone(ctx, id); load() }
            }
        },
    )
}

/** Páginas: what Elumem wrote for the user, fetched as the screen opens. */
@Composable
private fun PagesRoute(nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pages by remember { mutableStateOf<List<Page>?>(null) }
    var offline by remember { mutableStateOf(false) }
    suspend fun load() {
        val got = Api.pages(ctx)
        offline = got == null
        if (got != null) pages = got
    }
    LaunchedEffect(Unit) { load() }
    PagesScreen(
        pages, offline,
        object : PagesActions {
            override fun back() { nav.popBackStack() }
            override fun open(page: Page) { nav.navigate(PageRoute(page.name, page.title)) { launchSingleTop = true } }
            override fun delete(name: String) { scope.launch { Api.pageDelete(ctx, name); load() } }
        },
    )
}

/**
 * One page: its document fetched by the app (with the session), then handed as text to the viewer, which is shut
 * in (PageSandbox) and never sees the session.
 */
@Composable
private fun PageRoute(nav: NavHostController, route: PageRoute) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf<PageState>(PageState.Loading) }
    var tries by remember { mutableStateOf(0) }
    LaunchedEffect(route.name, tries) {
        state = PageState.Loading
        state = when (val doc = Api.page(ctx, route.name)) {
            is PageDoc.Ok -> PageState.Ready(doc.html)
            PageDoc.Gone -> PageState.Gone
            PageDoc.Offline -> PageState.Offline
        }
    }
    PageScreen(
        route.title, state,
        object : PageActions {
            override fun back() { nav.popBackStack() }
            override fun retry() { tries++ }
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
