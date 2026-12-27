package app.clearsms.ui.inbox

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.clearsms.R
import app.clearsms.data.db.ReminderEntity
import app.clearsms.domain.model.CurrencyCatalog
import app.clearsms.domain.model.MoneyFormat
import app.clearsms.domain.model.ReminderType
import app.clearsms.ui.common.rememberDisplayLocale
import app.clearsms.ui.components.PipIllustration
import app.clearsms.ui.components.SwipeDismissSnackbarHost
import app.clearsms.ui.components.TooltipIconButton
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyBriefingScreen(
    onBack: () -> Unit,
    onOpenMessage: (threadId: Long, messageId: Long) -> Unit,
    viewModel: DailyBriefingViewModel = hiltViewModel(),
) {
    val briefing by viewModel.briefing.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDate()
        onPauseOrDispose { }
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val missingMessage = stringResource(R.string.source_message_deleted)
    val openReminder: (ReminderEntity) -> Unit = { reminder ->
        scope.launch {
            val source = viewModel.sourceMessageFor(reminder.rawSmsId)
            if (source == null) snackbar.showSnackbar(missingMessage) else onOpenMessage(source.threadId, source.messageId)
        }
    }

    Scaffold(
        snackbarHost = { SwipeDismissSnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.daily_briefing_title)) },
                navigationIcon = {
                    TooltipIconButton(
                        label = stringResource(R.string.action_back),
                        onClick = onBack,
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    )
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val summary = briefing
            if (summary == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp))
            } else {
                Column(
                    modifier =
                        Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    BriefingHeader(summary)
                    if (summary.showFinance) SpendingCard(summary)
                    ReminderSection(R.string.briefing_attention, summary.reminders.bills, summary.window, openReminder)
                    ReminderSection(R.string.briefing_arrivals, summary.reminders.arrivals, summary.window, openReminder)
                    summary.spending?.let { MoneyInOut(it) }
                    ReminderSection(R.string.briefing_renewals, summary.reminders.renewals, summary.window, openReminder)
                    BriefingFooter()
                }
            }
        }
    }
}

@Composable
private fun BriefingHeader(summary: DailyBriefing) {
    val locale = rememberDisplayLocale()
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(summary.window.today)
    val updated = DateFormat.getTimeFormat(LocalContext.current).format(Date(summary.updatedAt.toEpochMilli()))
    val greeting =
        when (summary.updatedAt.atZone(summary.window.zone).hour) {
            in 5..11 -> R.string.briefing_morning
            in 12..16 -> R.string.briefing_afternoon
            else -> R.string.briefing_evening
        }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BriefingText(date)
            Text(stringResource(greeting), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (summary.unreadConversations > 0) {
                val unread = summary.unreadConversations
                BriefingText(pluralStringResource(R.plurals.briefing_unread_count, unread, unread))
            }
            BriefingText(stringResource(R.string.briefing_updated, updated))
        }
        PipIllustration(R.drawable.pip_delivery, Modifier.size(80.dp))
    }
}

@Composable
private fun SpendingCard(summary: DailyBriefing) {
    val forest = colorResource(R.color.inbo_forest)
    val mint = colorResource(R.color.inbo_mint)
    val paper = colorResource(R.color.inbo_paper)
    val apricot = colorResource(R.color.inbo_apricot)
    val spending = summary.spending
    Surface(color = forest, contentColor = paper, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.briefing_spending), style = MaterialTheme.typography.titleSmall, color = mint)
            if (spending == null) {
                Text(stringResource(R.string.briefing_no_transactions), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    MoneyFormat.format(spending.spentYesterday, spending.currency),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                val average = spending.previousDailyAverage
                val percent = if (average > 0.0) ((spending.spentYesterday - average) / average * 100).roundToInt() else 0
                val detail =
                    when {
                        percent < 0 -> stringResource(R.string.briefing_below_average, abs(percent))
                        percent > 0 -> stringResource(R.string.briefing_above_average, percent)
                        else -> stringResource(R.string.briefing_spending_source)
                    }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = mint)
                SpendingChart(summary.window, spending, mint, apricot)
                if (spending.otherCurrencyCount > 0) {
                    Text(
                        stringResource(R.string.briefing_other_currencies, spending.currency),
                        style = MaterialTheme.typography.bodySmall,
                        color = mint,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpendingChart(
    window: BriefingWindow,
    spending: BriefingSpending,
    mint: Color,
    apricot: Color,
) {
    val locale = rememberDisplayLocale()
    val max = spending.dailyDebits.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        window.days.forEachIndexed { index, day ->
            val amount = spending.dailyDebits[index]
            val height = (104.dp * (amount / max).toFloat()).coerceAtLeast(1.dp)
            val yesterday = index == window.days.lastIndex
            val color = if (yesterday) apricot else mint
            val description =
                stringResource(
                    R.string.briefing_chart_amount,
                    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day),
                    MoneyFormat.format(amount, spending.currency),
                )
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.height(104.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.72f)
                            .height(height)
                            .background(color.copy(alpha = if (yesterday) 1f else 0.72f), RoundedCornerShape(8.dp)),
                    )
                }
                Text(
                    day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                    color = color,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MoneyInOut(spending: BriefingSpending) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BriefingSectionTitle(stringResource(R.string.briefing_money))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MoneyStat(stringResource(R.string.briefing_received), spending.receivedYesterday, spending.currency, Modifier.weight(1f))
            MoneyStat(stringResource(R.string.briefing_spending), spending.spentYesterday, spending.currency, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MoneyStat(
    label: String,
    amount: Double,
    currency: String,
    modifier: Modifier,
) {
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BriefingText(label)
            Text(
                MoneyFormat.format(amount, currency),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ReminderSection(
    heading: Int,
    reminders: List<ReminderEntity>,
    window: BriefingWindow,
    onOpen: (ReminderEntity) -> Unit,
) {
    if (reminders.isEmpty()) return
    Column {
        BriefingSectionTitle(stringResource(heading))
        reminders.forEach { reminder ->
            BriefingReminderRow(reminder, window, onOpen = { onOpen(reminder) })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun BriefingReminderRow(
    reminder: ReminderEntity,
    window: BriefingWindow,
    onOpen: () -> Unit,
) {
    val locale = rememberDisplayLocale()
    val due = reminder.dueDate?.let(window::dateOf)
    val today = due == window.today
    val type = reminder.type
    val icon: ImageVector =
        when (type) {
            ReminderType.CREDIT_CARD -> Icons.Outlined.CreditCard
            ReminderType.DELIVERY -> Icons.Outlined.LocalShipping
            ReminderType.TRAVEL -> Icons.Outlined.Train
            ReminderType.SUBSCRIPTION -> Icons.Outlined.Refresh
            else -> Icons.Outlined.Event
        }
    val title =
        when (type) {
            ReminderType.DELIVERY -> reminder.bankName?.let { stringResource(R.string.briefing_merchant_delivery, it) }
            ReminderType.TRAVEL -> reminder.label
            else -> reminder.bankName ?: reminder.label
        } ?: stringResource(
            when (type) {
                ReminderType.CREDIT_CARD -> R.string.alerts_type_credit_card
                ReminderType.DELIVERY -> R.string.alerts_type_delivery
                ReminderType.TRAVEL -> R.string.alerts_type_travel
                ReminderType.SUBSCRIPTION -> R.string.alerts_type_subscription
                ReminderType.EMI -> R.string.alerts_type_emi
                ReminderType.DEPOSIT -> R.string.alerts_type_deposit
                ReminderType.INSURANCE -> R.string.alerts_type_insurance
                ReminderType.OTHER -> R.string.alerts_type_other
            },
        )
    val subtitle =
        when {
            due == null -> {
                stringResource(R.string.briefing_no_date)
            }

            type == ReminderType.DELIVERY || type == ReminderType.TRAVEL -> {
                DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(due)
            }

            today -> {
                stringResource(R.string.briefing_due_today)
            }

            else -> {
                val days =
                    ChronoUnit.DAYS
                        .between(window.today, due)
                        .toInt()
                        .coerceAtLeast(1)
                pluralStringResource(R.plurals.briefing_due_days, days, days)
            }
        }

    Surface(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.heightIn(min = 64.dp).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = if (today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                BriefingText(subtitle, color = if (today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val amount = (reminder.totalDue ?: reminder.minDue)?.takeIf { it.isFinite() && it > 0.0 }
            if (amount != null) {
                Text(
                    MoneyFormat.format(amount, CurrencyCatalog.INR_CODE),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(0.65f, fill = false),
                    textAlign = TextAlign.End,
                )
            } else {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

@Composable
private fun BriefingSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun BriefingText(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

@Composable
private fun BriefingFooter() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Text(
            stringResource(R.string.briefing_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
