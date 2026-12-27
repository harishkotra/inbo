package app.clearsms.ui.inbox

import app.clearsms.data.db.ReminderEntity
import app.clearsms.data.db.TransactionEntity
import app.clearsms.domain.model.MerchantCategory
import app.clearsms.domain.model.ReminderType
import app.clearsms.domain.model.TransactionType
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class DailyBriefingTest {
    private val window = BriefingWindow(LocalDate.of(2026, 11, 2), ZoneId.of("America/New_York"))

    @Test
    fun `chart covers seven completed local days and handles the fall time change`() {
        assertThat(window.days).hasSize(7)
        assertThat(window.days.last()).isEqualTo(LocalDate.of(2026, 11, 1))
        val hours = ChronoUnit.HOURS.between(Instant.ofEpochMilli(window.startMs), Instant.ofEpochMilli(window.endMs))
        assertThat(hours).isEqualTo(169)
    }

    @Test
    fun `chart and totals exclude transfers other currencies and current day messages`() {
        val summary =
            checkNotNull(
                briefingSpending(
                    window,
                    listOf(
                        transaction(window.startMs, 60.0),
                        transaction(window.endMs - 1, 42.0),
                        transaction(window.endMs - 1, 100.0).copy(type = TransactionType.CREDIT),
                        transaction(window.endMs - 1, 98.0).copy(currency = "USD"),
                        transaction(window.endMs - 1, 900.0).copy(category = MerchantCategory.TRANSFER),
                        transaction(window.endMs, 90.0),
                    ),
                    emptyList(),
                ),
            )

        assertThat(summary.dailyDebits).containsExactly(60.0, 0.0, 0.0, 0.0, 0.0, 0.0, 42.0).inOrder()
        assertThat(summary.spentYesterday).isEqualTo(42.0)
        assertThat(summary.receivedYesterday).isEqualTo(100.0)
        assertThat(summary.previousDailyAverage).isEqualTo(10.0)
        assertThat(summary.currency).isEqualTo("INR")
        assertThat(summary.otherCurrencyCount).isEqualTo(1)
    }

    @Test
    fun `empty transaction history has no chart data`() {
        assertThat(briefingSpending(window, emptyList(), emptyList())).isNull()
    }

    @Test
    fun `spending due dates and upcoming arrivals remain separate`() {
        val reminders =
            briefingReminders(
                listOf(
                    reminder(1, ReminderType.DELIVERY),
                    reminder(2, ReminderType.SUBSCRIPTION),
                    reminder(3, ReminderType.CREDIT_CARD),
                    reminder(4, ReminderType.TRAVEL),
                    reminder(5, ReminderType.INSURANCE),
                    reminder(6, ReminderType.EMI),
                    reminder(7, ReminderType.OTHER),
                ),
            )
        assertThat(reminders.bills.map { it.id }).containsExactly(3L, 5L, 6L).inOrder()
        assertThat(reminders.arrivals.map { it.id }).containsExactly(1L, 4L).inOrder()
        assertThat(reminders.renewals.map { it.id }).containsExactly(2L)
    }

    private fun transaction(
        timestamp: Long,
        amount: Double,
    ) = TransactionEntity(
        amount = amount,
        type = TransactionType.DEBIT,
        accountNumber = "1234",
        bankName = "Example Bank",
        timestamp = timestamp,
        rawSmsId = 1L,
    )

    private fun reminder(
        id: Long,
        type: ReminderType,
    ) = ReminderEntity(id = id, type = type, rawSmsId = id, createdAt = window.endMs)
}
