package sollecitom.libs.swissknife.core.test.utils.currency

import sollecitom.libs.swissknife.core.domain.currency.Currency
import sollecitom.libs.swissknife.core.domain.currency.CurrencyAmount
import sollecitom.libs.swissknife.core.domain.currency.GenericCurrencyAmount
import sollecitom.libs.swissknife.core.utils.RandomGenerator
import sollecitom.libs.swissknife.core.utils.nextLong

context(randomGenerator: RandomGenerator)
fun CurrencyAmount.Companion.create(units: Long = randomGenerator.nextLong(0L, 10_000_000L), currency: Currency<*> = Currency.random()): CurrencyAmount = GenericCurrencyAmount(units.toBigInteger(), currency)