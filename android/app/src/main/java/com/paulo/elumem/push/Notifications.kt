package com.paulo.elumem.push

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.paulo.elumem.MainActivity
import com.paulo.elumem.R
import com.paulo.elumem.data.Offer
import com.paulo.elumem.offers.Offers

/**
 * Notification channels, the one "conversation" notification of Elumem's replies, a notification per reminder
 * (when to show one, and what its buttons do, is Reminders') and one per offer (Offers').
 */
object Notifications {
    const val CHANNEL_REPLIES = "replies"
    /** Same id as the server's FCM reminders name (Push.ts): the user can give them their own sound. */
    const val CHANNEL_REMINDERS = "reminders"
    const val CHANNEL_RECORDING = "recording"

    /** Extra on the intent that opens MainActivity: "open" = "chat". */
    const val EXTRA_OPEN = "open"
    const val OPEN_CHAT = "chat"
    /** The click_action of the server's FCM notifications (MainActivity has an intent filter for it). */
    const val ACTION_OPEN_CHAT = "OPEN_CHAT"

    /** Same tag/id as the server's FCM notification (tag "elumem-chat"), so ours replaces it. */
    internal const val TAG = "elumem-chat"
    internal const val ID = 0
    internal const val KEY_REPLY = "reply"
    private const val GROUP = "com.paulo.elumem.CHAT"
    private const val SHORTCUT = "chat"
    private const val KEEP = 8
    internal const val TAG_REMINDER = "elumem-reminder"
    /** Same tag as the server's FCM notification of an offer (Push.ts: "elumem-offer-<id>"). */
    internal const val TAG_OFFER = "elumem-offer"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REPLIES, ctx.getString(R.string.channel_replies), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = ctx.getString(R.string.channel_replies_desc) },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, ctx.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = ctx.getString(R.string.channel_reminders_desc) },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RECORDING, ctx.getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW)
                .apply {
                    description = ctx.getString(R.string.channel_recording_desc)
                    setShowBadge(false)
                },
        )
    }

    /** The intent that opens the chat (MainActivity with "open" = "chat"). */
    fun openChatIntent(ctx: Context): Intent = Intent(ctx, MainActivity::class.java)
        .putExtra(EXTRA_OPEN, OPEN_CHAT)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Adds Elumem's reply to the conversation notification (posting it if there is none). */
    fun showReply(ctx: Context, msg: PushMessage) {
        val style = style(ctx)
        style.addMessage(NotificationCompat.MessagingStyle.Message(msg.body, msg.at, elumem(ctx)))
        post(ctx, style, quiet = false)
    }

    /**
     * The tag of the notification of the reminder [rid] due at [due]: the server's own for it (Push.ts), so a
     * push Android shows by itself and the one this app posts are the same notification. Its id is 0.
     */
    internal fun reminderTag(rid: Long, due: Long) = "$TAG_REMINDER-$rid-$due"

    /**
     * A reminder come due: a notification of its own, by its time, never merged into the conversation's (a later
     * reply must not replace it), that opens the chat, where the reminder is Elumem's last message. One that says
     * which it is (rid and due) is one notification however many times it comes, and has "Feito" and "Adiar 1h".
     */
    @SuppressLint("MissingPermission") // checked in allowed()
    fun showReminder(ctx: Context, msg: PushMessage) {
        if (!allowed(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, 0, openChatIntent(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val rid = msg.rid
        val due = msg.due
        val b = NotificationCompat.Builder(ctx, CHANNEL_REMINDERS)
        if (rid != null && due != null) {
            b.addAction(0, ctx.getString(R.string.reminder_done), Reminders.action(ctx, Reminders.ACTION_DONE, rid, due, msg.body))
            b.addAction(0, ctx.getString(R.string.reminder_snooze), Reminders.action(ctx, Reminders.ACTION_SNOOZE, rid, due, msg.body))
        }
        val n = b
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(ctx, R.color.elumem_accent))
            .setContentTitle(msg.title)
            .setContentText(msg.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg.body))
            .setWhen(msg.at)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        if (rid != null && due != null) NotificationManagerCompat.from(ctx).notify(reminderTag(rid, due), ID, n)
        else NotificationManagerCompat.from(ctx).notify(TAG_REMINDER, (msg.at and 0x7fffffffL).toInt(), n)
    }

    /** Takes a reminder's notification away ("Feito", "Adiar 1h"). */
    fun clearReminder(ctx: Context, rid: Long, due: Long) {
        NotificationManagerCompat.from(ctx).cancel(reminderTag(rid, due), ID)
    }

    /** Sign-out: no reminder of the account that left stays on screen. */
    fun clearReminders(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.activeNotifications.filter { it.tag?.startsWith(TAG_REMINDER) == true }.forEach { nm.cancel(it.tag, it.id) }
    }

    /** The tag of the notification of the offer [id]: the server's own for it (Push.ts). Its id is 0. */
    internal fun offerTag(id: Long) = "$TAG_OFFER-$id"

    /**
     * Something Elumem offers to schedule (offers/Offers.kt): a notification of its own, with a button for each
     * time it proposes (two at most) and "Agora não"; a tap on it opens the chat, where its card is. It leaves by
     * itself when the offer no longer stands. False if notifications are off.
     */
    @SuppressLint("MissingPermission") // checked in allowed()
    fun showOffer(ctx: Context, offer: Offer, title: String, now: Long = System.currentTimeMillis()): Boolean {
        if (!allowed(ctx)) return false
        val open = PendingIntent.getActivity(
            ctx, 0, openChatIntent(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val detail = Offers.detail(ctx, offer)
        val b = NotificationCompat.Builder(ctx, CHANNEL_REMINDERS)
        offer.options.take(2).forEach { b.addAction(0, Offers.label(ctx, offer, it, now), Offers.action(ctx, offer, it.n)) }
        b.addAction(0, ctx.getString(R.string.offer_no), Offers.refusal(ctx, offer.id))
        if (offer.until > now) b.setTimeoutAfter(offer.until - now)
        val n = b
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(ctx, R.color.elumem_accent))
            .setContentTitle(title)
            .setContentText(offer.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (detail.isEmpty()) offer.text else offer.text + "\n" + detail))
            .setWhen(now)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(offerTag(offer.id), ID, n)
        return true
    }

    /** Takes an offer's notification away (answered, or closed). */
    fun clearOffer(ctx: Context, id: Long) {
        NotificationManagerCompat.from(ctx).cancel(offerTag(id), ID)
    }

    /** Only the offers in [ids] stay on screen: the others were answered elsewhere, or are past (none: sign-out). */
    fun keepOffers(ctx: Context, ids: Set<Long>) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.activeNotifications
            .filter { it.tag?.startsWith("$TAG_OFFER-") == true && it.tag.removePrefix("$TAG_OFFER-").toLongOrNull() !in ids }
            .forEach { nm.cancel(it.tag, it.id) }
    }

    /** The user replied from the notification: show it there (stops the reply spinner). */
    fun showOwnReply(ctx: Context, text: String) {
        val style = style(ctx)
        style.addMessage(NotificationCompat.MessagingStyle.Message(text, System.currentTimeMillis(), null as Person?))
        post(ctx, style, quiet = true)
    }

    fun clearReplies(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(TAG, ID)
    }

    internal fun active(ctx: Context): Notification? =
        ctx.getSystemService(NotificationManager::class.java)?.activeNotifications
            ?.firstOrNull { it.tag == TAG && it.id == ID }?.notification

    private fun style(ctx: Context): NotificationCompat.MessagingStyle {
        val me = Person.Builder().setName(ctx.getString(R.string.you)).setKey("me").build()
        val style = NotificationCompat.MessagingStyle(me)
        val old = active(ctx)?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
        old?.messages?.takeLast(KEEP - 1)?.forEach { style.addMessage(it) }
        return style
    }

    private fun elumem(ctx: Context): Person = Person.Builder()
        .setName(ctx.getString(R.string.assistant_name))
        .setKey("elumem")
        .setBot(true)
        .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_elumem_orb))
        .build()

    @SuppressLint("MissingPermission") // checked in allowed()
    private fun post(ctx: Context, style: NotificationCompat.MessagingStyle, quiet: Boolean) {
        if (!allowed(ctx)) return
        val shortcut = runCatching { shortcut(ctx) }.getOrNull()
        val open = PendingIntent.getActivity(
            ctx, 0, openChatIntent(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val input = RemoteInput.Builder(KEY_REPLY).setLabel(ctx.getString(R.string.reply_action)).build()
        val replyIntent = PendingIntent.getBroadcast(
            ctx, 1, Intent(ctx, ReplyReceiver::class.java).setPackage(ctx.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val reply = NotificationCompat.Action.Builder(R.drawable.ic_notification, ctx.getString(R.string.reply_action), replyIntent)
            .addRemoteInput(input)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()
        val n = NotificationCompat.Builder(ctx, CHANNEL_REPLIES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(ctx, R.color.elumem_accent))
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .addAction(reply)
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setOnlyAlertOnce(quiet)
            .setSilent(quiet)
            .apply { shortcut?.let { setShortcutInfo(it) } }
            .build()
        NotificationManagerCompat.from(ctx).notify(TAG, ID, n)
    }

    private fun allowed(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    /** A long-lived conversation shortcut, so Android shows the replies as a conversation. */
    private fun shortcut(ctx: Context): ShortcutInfoCompat {
        val info = ShortcutInfoCompat.Builder(ctx, SHORTCUT)
            .setShortLabel(ctx.getString(R.string.assistant_name))
            .setLongLived(true)
            .setPerson(elumem(ctx))
            .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_elumem_orb))
            .setIntent(openChatIntent(ctx).setAction(Intent.ACTION_VIEW))
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(ctx, info)
        return info
    }
}
