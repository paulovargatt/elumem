package com.paulo.elumem.push

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.TestEnv
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NotificationsTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx

    @Before fun setUp() {
        env = TestEnv()
        env.signIn()
        shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.createChannels(ctx)
        AppState.chatOnScreen.value = false
        AppState.fore.value = false
    }

    @After fun tearDown() {
        AppState.chatOnScreen.value = false
        AppState.fore.value = false
        env.close()
    }

    private fun messages() = Notifications.active(ctx)
        ?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
        ?.messages?.map { (it.person?.name?.toString() ?: "me") to it.text.toString() }

    @Test fun channels() {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, nm.getNotificationChannel("replies").importance)
        assertEquals(NotificationManager.IMPORTANCE_LOW, nm.getNotificationChannel("recording").importance)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, nm.getNotificationChannel("reminders").importance)
    }

    @Test fun reminderIsItsOwnNotificationEvenWithTheChatOnScreen() {
        AppState.fore.value = true
        AppState.chatOnScreen.value = true
        assertTrue(ElumemMessagingService.handle(ctx, PushMessage("reminder", "Lembrete", "Ligar para o João", 5_000)))
        assertNull(Notifications.active(ctx)) // not in the conversation's notification

        val shown = ctx.getSystemService(NotificationManager::class.java).activeNotifications.single()
        assertEquals(Notifications.TAG_REMINDER, shown.tag)
        assertEquals("reminders", shown.notification.channelId)
        assertEquals("Ligar para o João", shown.notification.extras.getCharSequence("android.text").toString())
        assertEquals("chat", shadowOf(shown.notification.contentIntent).savedIntent.getStringExtra("open"))
    }

    @Test fun repliesStackInOneConversation() {
        assertTrue(ElumemMessagingService.handle(ctx, PushMessage("reply", "Elumem", "Primeira resposta", 1_000)))
        assertTrue(ElumemMessagingService.handle(ctx, PushMessage("reply", "Elumem", "Segunda resposta", 2_000)))
        assertEquals(listOf("Elumem" to "Primeira resposta", "Elumem" to "Segunda resposta"), messages())

        val n = Notifications.active(ctx)!!
        assertEquals("replies", n.channelId)
        assertEquals(NotificationCompat.CATEGORY_MESSAGE, n.category)
        val reply = n.actions.single()
        assertEquals("Responder", reply.title.toString())
        assertEquals(Notifications.KEY_REPLY, reply.remoteInputs.single().resultKey)

        val open = shadowOf(n.contentIntent).savedIntent
        assertEquals("chat", open.getStringExtra("open"))
        assertEquals("com.paulo.elumem.MainActivity", open.component?.className)
    }

    @Test fun skippedWhileTheChatIsOnScreen() {
        AppState.fore.value = true
        AppState.chatOnScreen.value = true
        assertFalse(ElumemMessagingService.handle(ctx, PushMessage("reply", "Elumem", "Oi", 1)))
        assertNull(Notifications.active(ctx))

        AppState.fore.value = false // went to the background with the chat open
        assertTrue(ElumemMessagingService.handle(ctx, PushMessage("reply", "Elumem", "Oi", 1)))
        assertNotNull(Notifications.active(ctx))
    }

    @Test fun replyFromTheNotification() = runBlocking {
        ElumemMessagingService.handle(ctx, PushMessage("reply", "Elumem", "Quer que eu lembre amanhã?", 1))
        val intent = Intent()
        val input = RemoteInput.Builder(Notifications.KEY_REPLY).build()
        RemoteInput.addResultsToIntent(arrayOf(input), intent, Bundle().apply { putCharSequence(Notifications.KEY_REPLY, " Sim, às 9h ") })

        val id = ReplyReceiver.handle(ctx, intent)
        assertNotNull(id)
        val queued = Outbox.pending(ctx).first().single()
        assertEquals(id, queued.id)
        assertEquals("Sim, às 9h", queued.preview)
        assertEquals(listOf("Elumem" to "Quer que eu lembre amanhã?", "me" to "Sim, às 9h"), messages())
    }

    @Test fun clearReplies() {
        ElumemMessagingService.handle(ctx, PushMessage("reply", "Elumem", "Oi", 1))
        Notifications.clearReplies(ctx)
        assertNull(Notifications.active(ctx))
    }
}
