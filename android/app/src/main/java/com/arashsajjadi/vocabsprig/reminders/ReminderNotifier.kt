package com.arashsajjadi.vocabsprig.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.R
import com.arashsajjadi.vocabsprig.reports.ReportText

/** Posts at most one reminder at a time, replacing any earlier one, with nothing private on the lock screen. */
class ReminderNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** False without the permission or when the learner has blocked notifications or this channel. */
    fun canPost(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted || !manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannelCompat(CHANNEL)
        return channel == null || channel.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    @SuppressLint("MissingPermission") // Callers check canPost first.
    fun post(message: Message, otherDevices: Boolean) {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName("Study reminders")
                .setDescription("At most two a day, never in quiet hours.")
                .build(),
        )
        val (title, text) = words(message)
        val note = if (otherDevices) " Progress from your other devices may not be included." else ""
        // The lock screen shows only that it is a study reminder.
        val public = base().setContentTitle("VocabSprig").setContentText("Time to study").build()
        val builder = base()
            .setContentTitle(title)
            .setContentText(text + note)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + note))
            .setContentIntent(open(OPEN_REQUEST, action = null))
            .setPublicVersion(public)
            .setAutoCancel(true)
            // A reminder nobody saw in time should not linger into the next day.
            .setTimeoutAfter(ReminderPolicy.FRESH_MS)
        if (message is Message.Due) {
            val label = if (message.unfinished) "Continue" else "Start a short review"
            builder.addAction(0, label, open(REVIEW_REQUEST, ACTION_SHORT_REVIEW))
        }
        builder.addAction(0, "Snooze", snooze())
        manager.notify(ID, builder.build())
    }

    fun cancel() = manager.cancel(ID)

    private fun words(message: Message): Pair<String, String> = when (message) {
        is Message.Due -> "${ReportText.count(message.count, "review")} due" to
            (message.minutes?.let { "About $it min." } ?: "A short review is ready.")
        Message.LessonWaiting -> "Your lesson is waiting" to "Continue where you stopped."
        Message.PlanBehind -> "Your plan may need a change" to
            "At your recent pace the target date looks unlikely. You could move it or add study days."
        Message.NewLesson -> "Today's lesson is ready" to "New words for your goal."
    }

    private fun base() = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

    private fun open(request: Int, action: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        action?.let(intent::setAction)
        return PendingIntent.getActivity(context, request, intent, FLAGS)
    }

    private fun snooze(): PendingIntent = PendingIntent.getBroadcast(
        context, SNOOZE_REQUEST,
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_SNOOZE), FLAGS,
    )

    companion object {
        const val CHANNEL = "study-reminders"
        const val ID = 1001
        const val ACTION_SHORT_REVIEW = "com.arashsajjadi.vocabsprig.action.SHORT_REVIEW"
        private const val OPEN_REQUEST = 1
        private const val REVIEW_REQUEST = 2
        private const val SNOOZE_REQUEST = 3
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
