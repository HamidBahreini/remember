package io.github.hamidbahreini.remember.srs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class RatingTest {
    @Test
    fun `values are 1 to 4 in order`() {
        assertEquals(listOf(1, 2, 3, 4), Rating.entries.map { it.value })
    }

    @Test
    fun `fromValue returns the matching rating`() {
        Rating.entries.forEach { assertEquals(it, Rating.fromValue(it.value)) }
    }

    @Test
    fun `fromValue rejects unknown values`() {
        assertThrows(IllegalArgumentException::class.java) { Rating.fromValue(0) }
        assertThrows(IllegalArgumentException::class.java) { Rating.fromValue(5) }
    }
}
