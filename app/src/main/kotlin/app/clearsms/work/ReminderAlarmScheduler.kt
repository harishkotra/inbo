package app.clearsms.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import app.clearsms.data.db.ReminderDao
import app.clearsms.data.db.ReminderEntity
import app.clearsms.data.prefs.SettingsRepository
import app.clearsms.data.repository.ReminderDeduplication
import app.clearsms.receiver.ReminderAlarmReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules bill-due alarms via [AlarmManager]: one alarm per reminder, one
 * day before the due date.
 *
 * Exact alarms are used when permitted; on Android S+ where the user has not
 * granted `SCHEDULE_EXACT_ALARM`, the scheduler falls back to an inexact
 * while-idle alarm (a reminder a few minutes late is still useful).
 */
@Singleton
class ReminderAlarmScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val reminderDao: ReminderDao,
        private val settingsRepository: SettingsRepository,
    ) {
        private val alarmLock = Mutex()

        /**
         * Alerts-section gate, consulted before ANY alarm registration: the
         * requirement is that a disabled Alerts section stops the WAKE-UPS,
         * not merely the notification at fire time. Both public entry points
         * ([scheduleForMessage], [rescheduleAll]) check it, so neither a new
         * bill message nor a reboot re-registers alarms while Alerts is off.
         * [app.clearsms.ui.settings.SettingsViewModel] pairs the toggle with
         * [cancelUpcoming] / [rescheduleAll]; the notifier's own gate covers
         * any alarm that still slips through the race.
         */
        private suspend fun alertsEnabled(): Boolean = settingsRepository.enabledSections.first().alerts

        /** Schedules the alarm for the reminder extracted from [messageId], if any. */
        suspend fun scheduleForMessage(messageId: Long) =
            alarmLock.withLock {
                if (!alertsEnabled()) return@withLock
                val reminder = reminderDao.findByRawSmsId(messageId) ?: return@withLock
                val group = ReminderDeduplication.groupContaining(reminderDao.getAll(), reminder.id)
                if (group.isNotEmpty()) schedule(group)
            }

        /** Re-registers alarms for every upcoming reminder (after boot). */
        suspend fun rescheduleAll() =
            alarmLock.withLock {
                if (!alertsEnabled()) return@withLock
                reminderDao
                    .getAll()
                    .groupBy { ReminderDeduplication.identityOf(it) }
                    .values
                    .forEach { schedule(it) }
            }

        /**
         * Cancels every upcoming reminder's alarm - the disable-time half of
         * the Alerts gate (alarms registered while the section was on would
         * otherwise still wake the device).
         */
        suspend fun cancelUpcoming() =
            alarmLock.withLock {
                val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return@withLock
                reminderDao.getAll().forEach { cancel(alarmManager, it.id) }
            }

        /** Schedules one alarm per group, using the oldest row ID as the stable alarm ID. */
        private fun schedule(group: List<ReminderEntity>) {
            val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
            val reminder = ReminderDeduplication.merge(group)
            val alarmId = group.minOf { it.id }
            val triggerAt = reminder.dueDate?.let { triggerTimeFor(it, System.currentTimeMillis()) }
            if (triggerAt == null || reminder.dismissedAt != null) {
                group.forEach { cancel(alarmManager, it.id) }
                return
            }
            // Older builds registered each source row separately.
            group.forEach { if (it.id != alarmId) cancel(alarmManager, it.id) }
            val operation = alarmPendingIntent(alarmId, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
            if (canScheduleExact(alarmManager)) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            }
        }

        private fun canScheduleExact(alarmManager: AlarmManager): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

        private fun cancel(
            alarmManager: AlarmManager,
            reminderId: Long,
        ) {
            alarmPendingIntent(reminderId, PendingIntent.FLAG_NO_CREATE)?.let(alarmManager::cancel)
        }

        private fun alarmPendingIntent(
            reminderId: Long,
            flags: Int,
        ): PendingIntent? {
            val intent =
                Intent(context, ReminderAlarmReceiver::class.java)
                    .setAction(ReminderAlarmReceiver.ACTION_BILL_DUE)
                    .putExtra(ReminderAlarmReceiver.EXTRA_REMINDER_ID, reminderId)
            return PendingIntent.getBroadcast(
                context,
                reminderId.toInt(),
                intent,
                flags or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        companion object {
            /**
             * The alarm fires one day before the due date (at the same
             * start-of-day instant). Returns null when that moment has
             * already passed - there is nothing useful to schedule.
             */
            fun triggerTimeFor(
                dueDateMs: Long,
                nowMs: Long,
            ): Long? {
                val triggerAt = dueDateMs - TimeUnit.DAYS.toMillis(1)
                return triggerAt.takeIf { it > nowMs }
            }
        }
    }
