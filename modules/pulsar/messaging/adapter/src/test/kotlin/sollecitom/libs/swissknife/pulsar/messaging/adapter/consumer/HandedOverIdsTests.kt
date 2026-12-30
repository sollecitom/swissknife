package sollecitom.libs.swissknife.pulsar.messaging.adapter.consumer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class HandedOverIdsTests {

    @Test
    fun `the window is twice the receive queue, and never below the default`() {

        assertThat(HandedOverIds.idsPerSegmentFor(receiveQueueSize = 10)).isEqualTo(HandedOverIds.DEFAULT_IDS_PER_SEGMENT)
        assertThat(HandedOverIds.idsPerSegmentFor(receiveQueueSize = 1_000)).isEqualTo(2_000)
        assertThat(HandedOverIds.idsPerSegmentFor(receiveQueueSize = 5_000)).isEqualTo(10_000)
    }

    @Test
    fun `only an exact repeat is dropped`() {

        val ids = HandedOverIds<Int>()

        assertThat(ids.firstTime(segment = 0, id = 5)).isTrue()
        assertThat(ids.firstTime(segment = 0, id = 5)).isFalse()
        assertThat(ids.firstTime(segment = 0, id = 4)).isTrue()
        assertThat(ids.firstTime(segment = 1, id = 5)).isTrue()
    }

    @Test
    fun `a repeat older than the window is handed over again`() {

        val ids = HandedOverIds<Int>(idsPerSegment = 2)
        listOf(1, 2, 3).forEach { ids.firstTime(segment = 0, id = it) }

        assertThat(ids.firstTime(segment = 0, id = 1)).isTrue()
        assertThat(ids.firstTime(segment = 0, id = 3)).isFalse()
    }

    @Test
    fun `delivering from more segments than the bound evicts the one that delivered least recently`() {

        val ids = HandedOverIds<Int>()
        (0L..HandedOverIds.DEFAULT_SEGMENTS.toLong()).forEach { segment -> ids.firstTime(segment, id = 1) }

        assertThat(ids.segmentsTracked).isEqualTo(HandedOverIds.DEFAULT_SEGMENTS)
        assertThat(ids.firstTime(segment = 0, id = 1)).isTrue()
        assertThat(ids.firstTime(segment = HandedOverIds.DEFAULT_SEGMENTS.toLong(), id = 1)).isFalse()
    }
}
