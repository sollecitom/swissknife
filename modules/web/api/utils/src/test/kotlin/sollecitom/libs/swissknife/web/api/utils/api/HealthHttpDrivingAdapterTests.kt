package sollecitom.libs.swissknife.web.api.utils.api

import assertk.assertions.isInstanceOf
import java.util.concurrent.CompletionException
import sollecitom.libs.swissknife.core.test.utils.lifecycle.RecordingProcessHalter
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isTrue
import assertk.assertions.prop
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import org.http4k.client.JavaHttpClient
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.InvalidValue
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

@TestInstance(PER_CLASS)
class HealthHttpDrivingAdapterTests {

    @Test
    fun `reading the configuration from an environment that sets only the port`() {

        val configuration = HealthHttpDrivingAdapter.Configuration.from(Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT))

        assertThat(configuration.readinessTimeout).isEqualTo(defaultHealthReadinessTimeout)
    }

    @Test
    fun `attempting to read a configuration with an invalid port and a readiness timeout of zero`() {

        val environment = Environment.from(EnvironmentKey.healthPort.name to "eighty", EnvironmentKey.healthReadinessTimeout.name to "0s")

        val attempt = catchingFailures { HealthHttpDrivingAdapter.Configuration.from(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            InvalidValue(setting = "health.port"),
            OutOfRange(setting = "health.readiness.timeout", value = "0s", accepts = ACCEPTED_TIMEOUTS),
        )
    }

    @Test
    fun `attempting to read a configuration with an unbounded readiness timeout`() {

        val environment = Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT, EnvironmentKey.healthReadinessTimeout.name to UNBOUNDED)

        val attempt = catchingFailures { HealthHttpDrivingAdapter.Configuration.from(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(OutOfRange(setting = "health.readiness.timeout", value = UNBOUNDED, accepts = ACCEPTED_TIMEOUTS))
    }

    @Test
    suspend fun `asking for readiness when several checks don't answer`() {

        val environment = Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT, EnvironmentKey.healthReadinessTimeout.name to READINESS_TIMEOUT.toString())
        val checks = (1..UNANSWERING_CHECKS).map { index -> readinessAware(Name("dependency $index")) { awaitCancellation() } }.toSet()
        val adapter = HealthHttpDrivingAdapter.create(environment = environment, meterRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT), halter = RecordingProcessHalter(), checks = checks)
        adapter.start()

        try {
            val (response, took) = measureTimedValue { JavaHttpClient()(Request(GET, "http://localhost:${adapter.port.value}/readiness")) }

            assertThat(response.status).isEqualTo(Status.SERVICE_UNAVAILABLE)
            assertThat(took).isLessThan(defaultHealthReadinessTimeout)
        } finally {
            adapter.stop()
        }
    }

    @Test
    suspend fun `asking for readiness again and again while a check is blocked`() {

        val invocations = AtomicInteger()
        val unblock = CountDownLatch(1)
        val blocked = readinessAware(Name("blocked dependency")) {
            invocations.incrementAndGet()
            unblock.await()
            ReadinessCheckResult.Passed
        }
        val adapter = HealthHttpDrivingAdapter.create(environment = environmentWithReadinessTimeout(READINESS_TIMEOUT), meterRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT), halter = RecordingProcessHalter(), checks = setOf(blocked))
        adapter.start()

        try {
            val responses = (1..REPEATED_REQUESTS).map { JavaHttpClient()(Request(GET, "http://localhost:${adapter.port.value}/readiness")) }

            assertThat(responses.map { it.status }.distinct()).containsExactly(Status.SERVICE_UNAVAILABLE)
            assertThat(responses.last().bodyString()).contains("still blocked")
            assertThat(invocations.get()).isEqualTo(1)
        } finally {
            unblock.countDown()
            adapter.stop()
        }
    }

    @Test
    suspend fun `stopping while a readiness request waits on a check`(): Unit = coroutineScope {

        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val waiting = readinessAware(Name("slow dependency")) {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val adapter = HealthHttpDrivingAdapter.create(environment = environmentWithReadinessTimeout(LONG_READINESS_TIMEOUT), meterRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT), halter = RecordingProcessHalter(), checks = setOf(waiting))
        adapter.start()
        val request = async(Dispatchers.IO) { JavaHttpClient()(Request(GET, "http://localhost:${adapter.port.value}/readiness")) }
        started.await()

        val took = measureTime { adapter.stop() }

        assertThat(cancelled.isCompleted).isTrue()
        assertThat(request.await().status).isEqualTo(Status.SERVICE_UNAVAILABLE)
        assertThat(took).isLessThan(LONG_READINESS_TIMEOUT)
    }

    @Test
    suspend fun `a fatal failure a readiness check's future carries halts, though http4k's health endpoint catches every exception`() {

        val halter = RecordingProcessHalter()
        val broken = readinessAware(Name("broken dependency")) { throw CompletionException(NoClassDefFoundError("missing")) }
        val adapter = HealthHttpDrivingAdapter.create(environment = environmentWithReadinessTimeout(READINESS_TIMEOUT), meterRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT), halter = halter, checks = setOf(broken))
        adapter.start()

        try {
            val response = JavaHttpClient()(Request(GET, "http://localhost:${adapter.port.value}/readiness"))
            val halts = halter.awaitHalts(count = 1, timeout = 10.seconds)

            assertThat(response.status).isEqualTo(Status.INTERNAL_SERVER_ERROR)
            assertThat(halts.first().reason).isInstanceOf<NoClassDefFoundError>()
            assertThat(halts.first().circumstances).isEqualTo("serving GET /readiness")
        } finally {
            adapter.stop()
        }
    }

    private fun environmentWithReadinessTimeout(timeout: Duration) = Environment.from(EnvironmentKey.healthPort.name to RANDOM_PORT, EnvironmentKey.healthReadinessTimeout.name to timeout.toString())

    private fun readinessAware(name: Name, check: suspend CoroutineScope.() -> ReadinessCheckResult) = object : ReadinessAware {
        override val readinessCheckName = name
        override val readinessCheck = check
    }

    private companion object {
        // Lets the operating system choose a free port.
        const val RANDOM_PORT = "0"

        // Short, so a check that never answers fails quickly; with the checks run one after another, or at the default bound, the request would take longer than the default.
        val READINESS_TIMEOUT = 1.seconds

        // A duration that never ends, as the environment writes it.
        const val UNBOUNDED = "Infinity"

        // The range a readiness timeout accepts, as a refusal states it.
        const val ACCEPTED_TIMEOUTS = "at least 1ms and at most 24d 20h 31m 23.647s"

        // Far longer than the test takes, so only stopping can end the check.
        val LONG_READINESS_TIMEOUT = 30.seconds

        // Several requests one after another, all but the first coming after the blocked check's deadline.
        const val REPEATED_REQUESTS = 3

        // More checks than the default bound has seconds, so running them one after another would take longer than it.
        const val UNANSWERING_CHECKS = 6
    }
}
