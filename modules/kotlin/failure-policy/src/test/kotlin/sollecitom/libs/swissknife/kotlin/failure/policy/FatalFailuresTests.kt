package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException
import java.util.concurrent.CompletionException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import kotlin.concurrent.thread

@TestInstance(PER_CLASS)
class FatalFailuresTests {

    @ParameterizedTest
    @MethodSource("fatalFailures")
    fun `the runtime's own fatal failures are fatal`(failure: TestArgument<Throwable>) {

        assertThat(failure.value.isFatal).isTrue()
    }

    @ParameterizedTest
    @MethodSource("wrappedFatalFailures")
    fun `a fatal failure carried by a JDK transport wrapper is fatal`(wrapped: TestArgument<Throwable>) {

        assertThat(wrapped.value.isFatal).isTrue()
    }

    @Test
    fun `a fatal failure carried by a wrapper of a wrapper is fatal`() {

        val wrapped = ExecutionException(CompletionException(NoClassDefFoundError("missing")))

        assertThat(wrapped.isFatal).isTrue()
    }

    @Test
    fun `a chain of wrappers looping back on itself isn't fatal`() {

        val first = LoopingWrapper()
        val second = LoopingWrapper()
        first.carried = second
        second.carried = first

        assertThat(first.isFatal).isFalse()
    }

    @Test
    fun `a JDK transport wrapper carrying a failure that isn't fatal isn't fatal`() {

        val wrapped = CompletionException(IllegalStateException("broken"))

        assertThat(wrapped.isFatal).isFalse()
    }

    @Test
    fun `a library's own wrapper around a fatal failure isn't fatal`() {

        val converted = LibraryFailure(StackOverflowError("too deep"))

        assertThat(converted.isFatal).isFalse()
    }

    @Test
    fun `a fatal failure behind a wrapper of a library's own isn't fatal`() {

        val wrapped = CompletionException(LibraryFailure(NoClassDefFoundError("missing")))

        assertThat(wrapped.isFatal).isFalse()
    }

    @Test
    fun `a wrapper whose cause can't be read isn't fatal`() {

        val wrapped = UnreadableCauseWrapper()

        assertThat(wrapped.isFatal).isFalse()
    }

    @Test
    fun `catching failures rethrows the fatal failure a JDK transport wrapper carries, with the wrapper suppressed onto it`() {

        val carried = NoClassDefFoundError("missing")
        val wrapped = CompletionException(carried)

        assertFailure { val _ = catchingFailures { throw wrapped } }.given { thrown ->
            assertThat(thrown).isSameInstanceAs(carried)
            assertThat(thrown.suppressed.toList()).containsExactly(wrapped)
        }
    }

    // A failed future joined by many callers hands each of them a wrapper around the same fatal failure.
    @Test
    fun `a fatal failure shared by many wrappers keeps only the first one suppressed onto it`() {

        val carried = NoClassDefFoundError("missing")
        val wrappers = (1..3).map { CompletionException(carried) }

        wrappers.forEach { wrapped -> assertFailure { val _ = catchingFailures { throw wrapped } }.isSameInstanceAs(carried) }

        assertThat(carried.suppressed.toList()).containsExactly(wrappers.first())
    }

    @Test
    fun `a fatal failure many callers unwrap at once keeps only one wrapper suppressed onto it`() {

        val carried = NoClassDefFoundError("missing")
        val start = CountDownLatch(1)
        val callers = (1..16).map { thread { start.await(); val _ = CompletionException(carried).unwrappedIfCarryingAFatalFailure() } }

        start.countDown()
        callers.forEach { it.join(5_000) }

        assertThat(carried.suppressed.size).isEqualTo(1)
    }

    @Test
    fun `catching failures in a coroutine rethrows the fatal failure a JDK transport wrapper carries`() = runTest {

        val carried = StackOverflowError("too deep")

        assertFailure { val _ = suspendCatchingFailures { throw ExecutionException(carried) } }.isSameInstanceAs(carried)
    }

    @Test
    fun `catching everything returns the fatal failure a JDK transport wrapper carries`() = runTest {

        val carried = NoClassDefFoundError("missing")

        val outcome = suspendCatchingEverything { throw CompletionException(carried) }

        assertThat(outcome.exceptionOrNull()).isSameInstanceAs(carried)
    }

    @Test
    fun `the fatal failure a wrapper of a wrapper carries`() {

        val carried = NoClassDefFoundError("missing")

        assertThat(ExecutionException(CompletionException(carried)).fatalFailure).isSameInstanceAs(carried)
    }

    @Test
    fun `a failure that isn't fatal carries no fatal failure`() {

        assertThat(CompletionException(IllegalStateException("broken")).fatalFailure).isNull()
    }

    private fun fatalFailures() = parameterizedTestArguments<Throwable>(
        "out of memory" to OutOfMemoryError("no memory left"),
        "out of stack" to StackOverflowError("too deep"),
        "a class that can't link" to NoClassDefFoundError("missing"),
        "a class initialiser that failed" to ExceptionInInitializerError("failed"),
    )

    private fun wrappedFatalFailures() = parameterizedTestArguments<Throwable>(
        "a completion carrying an out of memory" to CompletionException(OutOfMemoryError("no memory left")),
        "a completion carrying a class that can't link" to CompletionException(NoClassDefFoundError("missing")),
        "an execution carrying an out of stack" to ExecutionException(StackOverflowError("too deep")),
        "an execution carrying a class that can't link" to ExecutionException(NoClassDefFoundError("missing")),
        "an invocation target carrying an out of stack" to InvocationTargetException(StackOverflowError("too deep")),
        "an invocation target carrying a method that can't link" to InvocationTargetException(NoSuchMethodError("missing")),
        "an undeclared throwable carrying an out of memory" to UndeclaredThrowableException(OutOfMemoryError("no memory left")),
        "an undeclared throwable carrying a class that can't link" to UndeclaredThrowableException(NoClassDefFoundError("missing")),
    )

    // A wrapper whose cause is set after it's built, so two can carry each other.
    private class LoopingWrapper : CompletionException("looping") {

        var carried: Throwable? = null

        override val cause: Throwable? get() = carried
    }

    private class UnreadableCauseWrapper : CompletionException("unreadable") {

        override val cause: Throwable get() = error("can't read the cause")
    }

    private class LibraryFailure(cause: Throwable) : RuntimeException("the library contained it", cause)
}
