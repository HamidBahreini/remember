package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.ai.AiProblem
import io.github.hamidbahreini.remember.ai.PriceTable
import io.github.hamidbahreini.remember.ui.components.currentLocale
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle

/**
 * What I read when an AI answer doesn't come (SPEC §6.1): what happened and what I can do. [model] is the model asked
 * for; [paidTier] says whether my key is marked as paid; [now] is used for the time the daily limit resets.
 */
@Composable
fun aiProblemText(problem: AiProblem, model: String, paidTier: Boolean, now: Instant = Instant.now()): String = when (problem) {
    AiProblem.NoKey -> stringResource(R.string.ai_problem_no_key)
    AiProblem.WrongKey -> stringResource(R.string.ai_problem_wrong_key)
    AiProblem.DailyLimit -> {
        val reset = localTimeText(dailyLimitReset(now))
        stringResource(if (paidTier) R.string.ai_problem_daily_limit_paid else R.string.ai_problem_daily_limit_free, reset)
    }
    AiProblem.Busy -> stringResource(R.string.ai_problem_busy)
    AiProblem.NoCredit -> stringResource(R.string.ai_problem_no_credit)
    AiProblem.BillingOff -> stringResource(R.string.ai_problem_billing_off)
    AiProblem.PermissionDenied -> stringResource(R.string.ai_problem_permission)
    AiProblem.UnknownModel -> stringResource(R.string.ai_problem_unknown_model, "\u2066$model\u2069")
    AiProblem.Blocked -> stringResource(R.string.ai_problem_blocked)
    AiProblem.BadRequest -> stringResource(R.string.ai_problem_bad_request)
    AiProblem.ServerError -> stringResource(R.string.ai_problem_server)
    AiProblem.Offline -> stringResource(R.string.ai_problem_offline)
    AiProblem.Timeout -> stringResource(R.string.ai_problem_timeout)
    AiProblem.BadAnswer -> stringResource(R.string.ai_problem_bad_answer)
}

/** The next midnight in Pacific time after [now]: when Gemini's daily limits start again. */
internal fun dailyLimitReset(now: Instant): ZonedDateTime =
    now.atZone(PriceTable.BillingZone).toLocalDate().plusDays(1).atStartOfDay(PriceTable.BillingZone)

/** [moment] as a time of day in the phone's time zone and the app language ("3:00 AM"). */
@Composable
private fun localTimeText(moment: ZonedDateTime): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(currentLocale)
        .withDecimalStyle(DecimalStyle.of(currentLocale))
        .format(moment.withZoneSameInstant(ZoneId.systemDefault()))
