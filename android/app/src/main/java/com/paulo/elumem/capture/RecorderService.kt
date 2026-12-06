package com.paulo.elumem.capture

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.paulo.elumem.R
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.push.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps a recording alive: a foreground service of type microphone, with an ongoing notification
 * (elapsed time, Pausar/Retomar, Concluir). The work itself is done by [RecorderEngine].
 */
class RecorderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: RecorderEngine? = null
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> begin(intent.getStringExtra(EXTRA_ID))
            ACTION_PAUSE -> Recorder.pause(this)
            ACTION_RESUME -> Recorder.resume(this)
            ACTION_FINISH -> Recorder.finish(this)
            // restarted after the process died mid-recording: deliver what was saved
            else -> Recorder.recover(this)
        }
        if (engine == null) stopSelf(startId)
        return START_STICKY
    }

    override fun onDestroy() {
        // stopped from outside while recording: keep what was recorded
        if (engine?.isAlive == true) Recorder.session?.post(Cmd.Finish)
        engine = null
        scope.cancel()
        super.onDestroy()
    }

    private fun begin(id: String?) {
        val s = Recorder.session
        // started with startForegroundService: go foreground first, whatever happens next
        try {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this, Recorder.state.value, null), type)
        } catch (e: Exception) {
            Log.w(TAG, "could not go foreground", e)
            if (s != null && s.id == id) {
                val kind = if (e is SecurityException) RecIssue.Kind.Permission else RecIssue.Kind.Failed
                Recorder.fail(s, Recorder.issue(this, kind))
            }
            return
        }
        if (engine != null) return
        if (s == null || s.id != id) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            return
        }
        engine = RecorderEngine(applicationContext, s, Recorder.hooks) { scope.launch { ended() } }.also { it.start() }
        watch = scope.launch {
            // reposted on status changes only (the level moves 30 times a second)
            combine(Recorder.state.map { it.id to it.status }.distinctUntilChanged(), Recorder.issue) { (rid, st), issue ->
                Triple(rid, st, issue)
            }.distinctUntilChanged()
                .collect { (rid, status, issue) ->
                    if (rid == id && status != RecStatus.Idle) update(notification(this@RecorderService, Recorder.state.value, issue))
                }
        }
    }

    private fun ended() {
        watch?.cancel()
        watch = null
        engine = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @SuppressLint("MissingPermission") // a foreground service's own notification
    private fun update(n: Notification) {
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, n) }
    }

    companion object {
        private const val TAG = "Elumem.RecService"
        internal const val NOTIFICATION_ID = 0x7EC
        internal const val ACTION_START = "com.paulo.elumem.recorder.START"
        internal const val ACTION_PAUSE = "com.paulo.elumem.recorder.PAUSE"
        internal const val ACTION_RESUME = "com.paulo.elumem.recorder.RESUME"
        internal const val ACTION_FINISH = "com.paulo.elumem.recorder.FINISH"
        internal const val EXTRA_ID = "id"

        internal fun startIntent(ctx: Context, id: String): Intent =
            Intent(ctx, RecorderService::class.java).setAction(ACTION_START).putExtra(EXTRA_ID, id)

        /** The ongoing notification for [state]. */
        internal fun notification(ctx: Context, state: RecState, issue: RecIssue?): Notification {
            val b = NotificationCompat.Builder(ctx, Notifications.CHANNEL_RECORDING)
                .setSmallIcon(R.drawable.ic_rec_mic)
                .setColor(ContextCompat.getColor(ctx, R.color.elumem_accent))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(
                    PendingIntent.getActivity(
                        ctx, 0, Notifications.openChatIntent(ctx),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            when (state.status) {
                RecStatus.Recording, RecStatus.Idle -> b
                    .setContentTitle(ctx.getString(R.string.rec_title_recording))
                    .setContentText(ctx.getString(R.string.rec_text_recording))
                    // the system keeps the clock running: no reposting every second
                    .setUsesChronometer(true)
                    .setShowWhen(true)
                    .setWhen(System.currentTimeMillis() - state.elapsedMs)
                    .addAction(action(ctx, R.drawable.ic_rec_pause, R.string.rec_pause, ACTION_PAUSE))
                    .addAction(action(ctx, R.drawable.ic_rec_stop, R.string.rec_finish, ACTION_FINISH))
                RecStatus.Paused -> b
                    .setContentTitle(ctx.getString(R.string.rec_title_paused))
                    .setContentText(
                        issue?.takeIf { it.kind == RecIssue.Kind.Interrupted || it.kind == RecIssue.Kind.MicLost || it.kind == RecIssue.Kind.MicBusy }?.message
                            ?: ctx.getString(R.string.rec_text_paused, VoiceNote.clock(state.elapsedMs)),
                    )
                    .setShowWhen(false)
                    .addAction(action(ctx, R.drawable.ic_rec_play, R.string.rec_resume, ACTION_RESUME))
                    .addAction(action(ctx, R.drawable.ic_rec_stop, R.string.rec_finish, ACTION_FINISH))
                RecStatus.Finishing -> b
                    .setContentTitle(ctx.getString(R.string.rec_title_finishing))
                    .setContentText(ctx.getString(R.string.rec_text_paused, VoiceNote.clock(state.elapsedMs)))
                    .setShowWhen(false)
            }
            return b.build()
        }

        private fun action(ctx: Context, icon: Int, title: Int, what: String) = NotificationCompat.Action.Builder(
            icon,
            ctx.getString(title),
            PendingIntent.getService(
                ctx, what.hashCode(), Intent(ctx, RecorderService::class.java).setAction(what),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        ).build()
    }
}
