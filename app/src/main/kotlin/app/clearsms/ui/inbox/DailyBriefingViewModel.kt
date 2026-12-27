package app.clearsms.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.clearsms.data.db.AccountEntity
import app.clearsms.data.db.ReminderEntity
import app.clearsms.data.db.TransactionDao
import app.clearsms.data.db.TransactionEntity
import app.clearsms.data.prefs.SettingsRepository
import app.clearsms.data.repository.FinanceRepository
import app.clearsms.data.repository.MessageRepository
import app.clearsms.di.IoDispatcher
import app.clearsms.domain.model.ReminderType
import app.clearsms.domain.model.TransactionType
import app.clearsms.ui.finance.MessageLookup
import app.clearsms.ui.finance.MessageRef
import app.clearsms.ui.finance.MonthSummary
import app.clearsms.ui.finance.SourceMessageResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

internal data class BriefingWindow(
    val today: LocalDate,
    val zone: ZoneId,
) {
    val days = (7L downTo 1L).map(today::minusDays)
    val startMs =
        days
            .first()
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    val endMs = today.atStartOfDay(zone).toInstant().toEpochMilli()

    fun dateOf(timestamp: Long): LocalDate = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()

    companion object {
        fun current(): BriefingWindow {
            val zone = ZoneId.systemDefault()
            return BriefingWindow(LocalDate.now(zone), zone)
        }
    }
}

internal data class BriefingSpending(
    val dailyDebits: List<Double>,
    val receivedYesterday: Double,
    val currency: String,
    val otherCurrencyCount: Int,
) {
    val spentYesterday: Double get() = dailyDebits.last()
    val previousDailyAverage: Double get() = dailyDebits.dropLast(1).average()
}

internal fun briefingSpending(
    window: BriefingWindow,
    transactions: List<TransactionEntity>,
    accounts: List<AccountEntity>,
): BriefingSpending? {
    val cards = MonthSummary.cardIdentity(accounts)
    val counted =
        transactions.filter {
            it.timestamp >= window.startMs &&
                it.timestamp < window.endMs &&
                it.amount.isFinite() &&
                it.amount > 0 &&
                !MonthSummary.isExcluded(it, cards)
        }
    if (counted.isEmpty()) return null
    val currency = MonthSummary.dominantCurrency(counted)
    val inCurrency = counted.filter { it.currency == currency }
    val byDay = inCurrency.groupBy { window.dateOf(it.timestamp) }
    val debits =
        window.days.map { date ->
            byDay[date].orEmpty().filter { it.type == TransactionType.DEBIT }.sumOf { it.amount }
        }
    val credits = byDay[window.days.last()].orEmpty().filter { it.type == TransactionType.CREDIT }.sumOf { it.amount }
    return BriefingSpending(debits, credits, currency, counted.size - inCurrency.size)
}

internal data class BriefingReminders(
    val bills: List<ReminderEntity>,
    val arrivals: List<ReminderEntity>,
    val renewals: List<ReminderEntity>,
)

internal fun briefingReminders(reminders: List<ReminderEntity>): BriefingReminders {
    val (arrivals, payments) = reminders.partition { it.type == ReminderType.DELIVERY || it.type == ReminderType.TRAVEL }
    val (renewals, bills) = payments.partition { it.type == ReminderType.SUBSCRIPTION }
    return BriefingReminders(bills.take(3), arrivals.take(3), renewals.take(3))
}

internal data class DailyBriefing(
    val window: BriefingWindow,
    val updatedAt: Instant,
    val unreadConversations: Int,
    val showFinance: Boolean,
    val spending: BriefingSpending?,
    val reminders: BriefingReminders,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DailyBriefingViewModel
    @Inject
    constructor(
        messageRepository: MessageRepository,
        financeRepository: FinanceRepository,
        settings: SettingsRepository,
        transactionDao: TransactionDao,
        private val messageLookup: MessageLookup,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val window = MutableStateFlow(BriefingWindow.current())

        internal val briefing: StateFlow<DailyBriefing?> =
            window
                .flatMapLatest { period ->
                    combine(
                        settings.enabledSections,
                        messageRepository.observeUnreadCounts(),
                        transactionDao.observeBetween(period.startMs, period.endMs),
                        financeRepository.observeAccounts(),
                        financeRepository.observeUpcomingReminders(period.endMs),
                    ) { sections, unread, transactions, accounts, reminders ->
                        DailyBriefing(
                            window = period,
                            updatedAt = Instant.now(),
                            unreadConversations = unread.sumOf { it.count },
                            showFinance = sections.finance,
                            spending = if (sections.finance) briefingSpending(period, transactions, accounts) else null,
                            reminders = briefingReminders(if (sections.alerts) reminders else emptyList()),
                        )
                    }
                }.flowOn(ioDispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        fun refreshDate() {
            window.value = BriefingWindow.current()
        }

        suspend fun sourceMessageFor(id: Long): MessageRef? =
            withContext(ioDispatcher) {
                SourceMessageResolver.resolve(messageLookup.byId(id)?.takeIf { it.deletedAt == null })
            }
    }
