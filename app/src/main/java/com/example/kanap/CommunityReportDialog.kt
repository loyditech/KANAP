package com.example.kanap

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CommunityReportDialog(meal: MealListing, api: SupabaseApi?, session: ReportSession?,
    onSession: (ReportSession?) -> Unit, onDismiss: () -> Unit) {
    if (api == null) { ReportSignInNotice(onDismiss); return }
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var codeSent by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(ReportKind.PRICE.name) }
    var details by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val reportKind = ReportKind.valueOf(kind)
    fun runAction(action: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: SupabaseFailure) {
                error = when (e.status) { 409 -> R.string.report_duplicate; 429 -> R.string.report_rate_limit
                    401 -> R.string.report_session_expired; else -> R.string.report_request_failed }
                if (e.status == 401) { onSession(null); codeSent = false; code = "" }
            }
            catch (_: Exception) { error = R.string.report_request_failed }
            finally { busy = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(meal.name, style = MaterialTheme.typography.titleMedium)
                if (submitted) {
                    Text(stringResource(R.string.report_submitted), modifier = Modifier.testTag("report_pending_notice"))
                } else if (session == null) {
                    Text(stringResource(R.string.report_signin_reason))
                    OutlinedTextField(email, { if (!codeSent) email = it }, label = { Text(stringResource(R.string.email)) },
                        enabled = !busy && !codeSent, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.testTag("report_email"))
                    if (codeSent) {
                        Text(stringResource(R.string.email_code_sent))
                        OutlinedTextField(code, { code = it }, label = { Text(stringResource(R.string.email_code)) },
                            enabled = !busy, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.testTag("report_code"))
                        TextButton(onClick = { codeSent = false; code = "" }, enabled = !busy) { Text(stringResource(R.string.change_email)) }
                    }
                } else {
                    Text(session.email, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        onSession(null); codeSent = false; code = ""
                        scope.launch { runCatching { api.signOut(session) } }
                    }, enabled = !busy) { Text(stringResource(R.string.sign_out)) }
                    Text(stringResource(R.string.report_review_notice))
                    ReportKind.entries.forEach { option ->
                        FilterChip(selected = option == reportKind, onClick = { kind = option.name }, enabled = !busy,
                            label = { Text(stringResource(reportKindLabel(option))) })
                    }
                    if (reportKind == ReportKind.PRICE) OutlinedTextField(price, { price = it },
                        label = { Text(stringResource(R.string.correct_price)) }, singleLine = true, enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.testTag("report_price"))
                    OutlinedTextField(details, { if (it.length <= 1000) details = it },
                        label = { Text(stringResource(R.string.report_details)) }, enabled = !busy, minLines = 3,
                        supportingText = { Text(stringResource(R.string.report_details_hint)) }, modifier = Modifier.testTag("report_details"))
                }
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }, confirmButton = {
            when {
                submitted -> TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                session == null -> TextButton(enabled = !busy && if (codeSent) Regex("[0-9]{6,8}").matches(code.trim())
                    else android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches(), onClick = {
                    if (codeSent) runAction { onSession(api.verifyEmailCode(email, code)); code = "" }
                    else runAction { api.sendEmailCode(email); codeSent = true }
                }) { Text(stringResource(if (codeSent) R.string.verify_code else R.string.send_code)) }
                else -> TextButton(modifier = Modifier.testTag("submit_report"),
                    enabled = !busy && validMealReport(reportKind, details, price), onClick = {
                    runAction {
                        val active = if (session.expiresAt <= System.currentTimeMillis() + 30_000)
                            api.refreshSession(session).also(onSession) else session
                        api.submitReport(active, MealReport(meal.id, reportKind, details.trim(),
                            if (reportKind == ReportKind.PRICE) parseBudget(price) else null))
                        submitted = true
                    }
                }) { Text(stringResource(R.string.submit_report)) }
            }
        }, dismissButton = { if (!submitted) TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
}

private fun reportKindLabel(kind: ReportKind): Int = when (kind) {
    ReportKind.PRICE -> R.string.report_price_changed
    ReportKind.HOURS -> R.string.report_hours_changed
    ReportKind.PIN -> R.string.report_wrong_pin
    ReportKind.CLOSED -> R.string.report_closed
}
