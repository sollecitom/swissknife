package sollecitom.libs.swissknife.core.domain.networking

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSuccess
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class IpAddressTests {

    @ParameterizedTest(name = "{0}")
    @CsvSource("127.0.0.1, 127.0.0.1", "0.0.0.0, 0.0.0.0", "255.255.255.255, 255.255.255.255", "::ffff:1.2.3.4, 1.2.3.4")
    fun `attempting to create an IP address from an IPv4 literal`(literal: String, expectedText: String) {

        val attempt = catchingFailures { IpAddress.create(literal) }

        assertThat(attempt).isSuccess().isInstanceOf<IpAddress.V4>().prop(IpAddress::stringValue).isEqualTo(expectedText)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource("::1, 0:0:0:0:0:0:0:1", "2001:DB8::1, 2001:db8:0:0:0:0:0:1", "::1.2.3.4, 0:0:0:0:0:0:102:304", "fe80::1%1, fe80:0:0:0:0:0:0:1%1", "[::1], 0:0:0:0:0:0:0:1", "[fe80::1%1], fe80:0:0:0:0:0:0:1%1")
    fun `attempting to create an IP address from an IPv6 literal`(literal: String, expectedText: String) {

        val attempt = catchingFailures { IpAddress.create(literal) }

        assertThat(attempt).isSuccess().isInstanceOf<IpAddress.V6>().prop(IpAddress::stringValue).isEqualTo(expectedText)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["127.1", "1.2.3", "1", "2130706433", "01.2.3.4", "0177.0.0.1", "1.2.3.04", "::ffff:01.2.3.4", "::ffff:127.1", "256.0.0.1", "[1.2.3.4]", "::0ffff:1.2.3.4", "::ffff:0001.2.3.4"])
    fun `attempting to create an IP address from an IPv4 literal in an ambiguous form`(literal: String) {

        val attempt = catchingFailures { IpAddress.create(literal) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["00001::1", "::00000", "[00001::1]", "fe80::00001%1", "::0000000000ffff:7f00:1"])
    fun `attempting to create an IP address from an IPv6 literal with a group longer than four hex digits`(literal: String) {

        val attempt = catchingFailures { IpAddress.create(literal) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["ffff:ffff:ffff:ffff:ffff:ffff:255.255.255.255", "0000:0000:0000:0000:0000:0000:0000:0001", "1:2:3:4:5:6:7::"])
    fun `attempting to create an IP address from an IPv6 literal of the longest form`(literal: String) {

        val attempt = catchingFailures { IpAddress.create(literal) }

        assertThat(attempt).isSuccess()
    }

    @Test
    fun `attempting to create an IP address from text longer than any IP address literal`() {

        val text = "fe80::1%" + "0".repeat(60) + "1"

        val attempt = catchingFailures { IpAddress.create(text) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["", "localhost", " 1.2.3.4", "1.2.3.4/24", "1::2::3", "[::1", "fe80::1%", "fe80::1%nonexistent0", "١.٢.٣.٤", "::１"])
    fun `attempting to create an IP address from text that isn't an IP address literal`(text: String) {

        val attempt = catchingFailures { IpAddress.create(text) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }
}
