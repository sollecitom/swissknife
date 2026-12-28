package sollecitom.libs.swissknife.core.test.utils.time

import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth
import sollecitom.libs.swissknife.core.utils.RandomGenerator
import sollecitom.libs.swissknife.core.utils.nextInt

/** A random year and month in one of [years]. The default stays within four-digit years, which every text format writes without a sign. */
context(randomGenerator: RandomGenerator)
fun YearMonth.Companion.random(years: IntRange = 1900..2100): YearMonth = YearMonth(year = randomGenerator.nextInt(years), month = Month(randomGenerator.nextInt(1..12)))
