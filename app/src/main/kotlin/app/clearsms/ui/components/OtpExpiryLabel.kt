package app.clearsms.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.clearsms.R
import app.clearsms.ui.common.ClockFormat
import app.clearsms.ui.common.rememberDisplayLocale
import app.clearsms.ui.common.rememberIs24Hour
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

@Composable
fun OtpExpiryLabel(expiresAt: Long) {
    var expired by remember(expiresAt) { mutableStateOf(System.currentTimeMillis() >= expiresAt) }
    LaunchedEffect(expiresAt) {
        delay((expiresAt - System.currentTimeMillis()).coerceAtLeast(0))
        expired = true
    }
    val label =
        if (expired) {
            stringResource(R.string.otp_validity_expired)
        } else {
            val time = Instant.ofEpochMilli(expiresAt).atZone(ZoneId.systemDefault())
            val expiry = ClockFormat.clock(time, rememberIs24Hour(), rememberDisplayLocale())
            stringResource(R.string.otp_validity_expires_at, expiry)
        }
    Text(label, style = MaterialTheme.typography.labelSmall)
}
