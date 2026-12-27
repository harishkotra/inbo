package app.clearsms.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.clearsms.data.db.ReminderDao
import app.clearsms.data.repository.ReminderDeduplication
import app.clearsms.di.ApplicationScope
import app.clearsms.notification.ReminderNotifier
import app.clearsms.work.ReminderAlarmScheduler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Fires one day before a bill's due date (scheduled by
 * [app.clearsms.work.ReminderAlarmScheduler]) and shows the bill-due
 * notification.
 */
@AndroidEntryPoint
class ReminderAlarmReceiver : BroadcastReceiver() {
    @Inject
    lateinit var reminderNotifier: ReminderNotifier

    @Inject
    lateinit var reminderDao: ReminderDao

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_BILL_DUE) return
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, 0L)
        // The notifier is suspend (it consults the Alerts section gate, so a
        // stale alarm registered before the section was disabled stays
        // silent); bridge the broadcast like SmsReceiver does.
        val pendingResult = goAsync()
        applicationScope.launch {
            try {
                val group = ReminderDeduplication.groupContaining(reminderDao.getAll(), reminderId)
                if (group.isEmpty()) return@launch
                val reminder = ReminderDeduplication.merge(group)
                val dueDate = reminder.dueDate ?: return@launch
                if (reminder.dismissedAt != null ||
                    ReminderAlarmScheduler.triggerTimeFor(dueDate, System.currentTimeMillis()) != null
                ) {
                    return@launch
                }

                // Legacy alarms may still fire for different source rows of the same bill.
                reminderNotifier.notifyBillDue(
                    reminderId = group.minOf { it.id },
                    bankName = reminder.bankName,
                    accountLast4 = reminder.accountLast4,
                    totalDue = reminder.totalDue,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_BILL_DUE = "app.clearsms.action.BILL_DUE"
        const val EXTRA_REMINDER_ID = "reminder_id"
    }
}
