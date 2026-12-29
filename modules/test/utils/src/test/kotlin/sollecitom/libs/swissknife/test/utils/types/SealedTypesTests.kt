package sollecitom.libs.swissknife.test.utils.types

import assertk.assertThat
import assertk.assertions.containsOnly
import assertk.assertions.isEmpty
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class SealedTypesTests {

    @Test
    fun `the leaves of a sealed family include those under a nested sealed type, and no sealed type`() {

        assertThat(Shape::class.java.sealedLeaves).containsOnly(Shape.Circle::class.java, Shape.Polygon.Triangle::class.java, Shape.Polygon.Square::class.java)
    }

    @Test
    fun `a type that isn't sealed has no leaves`() {

        assertThat(String::class.java.sealedLeaves).isEmpty()
    }

    private sealed interface Shape {

        data object Circle : Shape

        sealed interface Polygon : Shape {

            data object Triangle : Polygon

            data object Square : Polygon
        }
    }
}
