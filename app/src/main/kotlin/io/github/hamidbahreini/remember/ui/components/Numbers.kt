package io.github.hamidbahreini.remember.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.hamidbahreini.remember.R
import java.text.NumberFormat
import java.util.Locale

/** The locale of the app's own language (not always the phone's). */
val currentLocale: Locale
    @Composable @ReadOnlyComposable get() = LocalConfiguration.current.locales[0]

/** [number] with the digits of the app language: "15" in English, "۱۵" in Persian. */
@Composable
@ReadOnlyComposable
fun localizedNumber(number: Int): String = String.format(currentLocale, "%d", number)

/** A length of time as "0:07" or "1:30", in the digits of the app language. */
@Composable
@ReadOnlyComposable
fun minutesAndSeconds(seconds: Int): String = String.format(currentLocale, "%d:%02d", seconds / 60, seconds % 60)

/** A speed in percent as the app shows it: 85 → "0.85×", 100 → "1.0×", in the digits of the app language. */
@Composable
@ReadOnlyComposable
fun speedText(percent: Int): String {
    val format = NumberFormat.getNumberInstance(currentLocale).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 2
    }
    return stringResource(R.string.speed_value, format.format(percent / 100.0))
}

/** An amount in US dollars as the app shows it: "$0.75", or "۰٫۷۵ دلار" in Persian; up to three decimals for small prices. */
@Composable
@ReadOnlyComposable
fun usdText(amount: Double): String {
    val format = NumberFormat.getNumberInstance(currentLocale).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 3
    }
    return stringResource(R.string.usd_value, format.format(amount))
}

/** A count with the digits and grouping of the app language: "12,345", or "۱۲٬۳۴۵" in Persian. */
@Composable
@ReadOnlyComposable
fun localizedCount(number: Long): String = NumberFormat.getIntegerInstance(currentLocale).format(number)

/** An amount given in millionths of a US dollar: to the cent from $1 ("$9.03"), else with up to three decimals ("$0.042"). */
@Composable
@ReadOnlyComposable
fun usdMicroText(microUsd: Long): String = usdText(if (microUsd >= 1_000_000) Math.round(microUsd / 10_000.0) / 100.0 else microUsd / 1_000_000.0)
