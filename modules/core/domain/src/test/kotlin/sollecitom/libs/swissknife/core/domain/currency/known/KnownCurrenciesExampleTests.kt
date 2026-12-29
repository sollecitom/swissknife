package sollecitom.libs.swissknife.core.domain.currency.known

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import sollecitom.libs.swissknife.core.domain.currency.div
import sollecitom.libs.swissknife.core.domain.currency.times
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.math.BigDecimal
import java.math.BigInteger

@TestInstance(PER_CLASS)
class KnownCurrenciesExampleTests {

    @Test
    fun `using dollars`() {

        val amount = 5.dollars + 25.cents

        assertThat(amount.units).isEqualTo(525.toBigInteger())
        assertThat(amount.decimalValue).isEqualTo(5.25.toBigDecimal())
        assertThat(amount).isEqualTo(5.25.dollars)
    }

    @Test
    fun `attempting to create invalid currency amounts`() {

        val invalidGbpAmount = 1.001

        val result = catchingFailures { invalidGbpAmount.pounds }

        assertThat(result).isFailure().isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `multiplying by a number that results in a correct number of decimal places`() {

        val amount = 12.4.dollars
        val factor = 2.5

        val result = amount * factor

        assertThat(result).isEqualTo(31.dollars)
    }

    @Test
    fun `dividing by a number that results in a correct number of decimal places`() {

        val amount = 31.dollars
        val factor = 2.5

        val result = amount / factor

        assertThat(result).isEqualTo(12.4.dollars)
    }

    @Test
    fun `multiplying a small amount by a number that results in a truncated number of decimal places`() {

        val factor = 0.09

        val result = 0.11.dollars * factor

        assertThat(result).isEqualTo(0.dollars)
    }

    @Test
    fun `multiplying zero by a number that results in a truncated number of decimal places`() {

        val factor = 0.9983218

        val result = 0.dollars * factor

        assertThat(result).isEqualTo(0.dollars)
    }

    @Test
    fun `multiplying by a number that results in a truncated number of decimal places`() {

        val amount = 11.32.dollars
        val factor = 2.67

        val result = amount * factor

        assertThat(result).isEqualTo(30.22.dollars)
    }

    @Test
    fun `dividing by a number that results in a truncated number of decimal places`() {

        val amount = 30.22.dollars
        val factor = 2.67

        val result = amount / factor

        assertThat(result).isEqualTo(11.31.dollars)
    }

    @Test
    fun `dividing truncates rather than rounds`() {

        val amount = 2.dollars
        val factor = 3.0

        val result = amount / factor

        assertThat(result).isEqualTo(0.66.dollars)
    }

    @Test
    fun `creating an amount from a float uses its decimal representation`() {

        val amount = 0.1f.euros

        assertThat(amount.units).isEqualTo(BigInteger("10"))
    }

    @Test
    fun `creating an amount from a big decimal keeps every digit`() {

        val amount = BigDecimal("12345678901234567.89").dollars

        assertThat(amount.units).isEqualTo(BigInteger("1234567890123456789"))
    }
}
