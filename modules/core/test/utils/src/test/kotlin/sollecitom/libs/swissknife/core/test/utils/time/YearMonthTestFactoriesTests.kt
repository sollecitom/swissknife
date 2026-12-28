package sollecitom.libs.swissknife.core.test.utils.time

import assertk.assertThat
import assertk.assertions.isBetween
import kotlinx.datetime.YearMonth
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.test.utils.testProvider
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.RandomGenerator

@TestInstance(PER_CLASS)
class YearMonthTestFactoriesTests : RandomGenerator by Generators.testProvider {

    @Test
    fun `generating random year-months within given years`() {

        val years = 2020..2021

        val generated = generateSequence { YearMonth.random(years = years) }.take(100).toList()

        generated.forEach { yearMonth -> assertThat(yearMonth.year).isBetween(years.first, years.last) }
    }
}
