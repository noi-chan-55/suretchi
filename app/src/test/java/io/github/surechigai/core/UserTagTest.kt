package io.github.surechigai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserTagTest {

    @Test
    fun generatesDeterministicEightCharTag() {
        val authorId = "0123456789abcdef"
        val tag1 = UserTag.fromAuthorId(authorId)
        val tag2 = UserTag.fromAuthorId(authorId)
        assertEquals(tag1, tag2)
        assertEquals(8, tag1.length)
        assertTrue(tag1.all { it.isLetterOrDigit() })
    }

    @Test
    fun formatsWithLeadingHash() {
        val authorId = "deadbeefcafebabe"
        val formatted = UserTag.format(authorId)
        assertTrue(formatted.startsWith("#"))
        assertEquals(9, formatted.length)
    }

    @Test
    fun blankAuthorIdReturnsEightZeros() {
        assertEquals("00000000", UserTag.fromAuthorId("   "))
        assertEquals("#00000000", UserTag.format(""))
    }

    @Test
    fun differentAuthorIdsProduceDifferentTags() {
        val tagA = UserTag.fromAuthorId("aaaaaaaaaaaaaaaa")
        val tagB = UserTag.fromAuthorId("bbbbbbbbbbbbbbbb")
        assertNotEquals(tagA, tagB)
    }

    @Test
    fun caseInsensitiveAuthorId() {
        val tagLower = UserTag.fromAuthorId("a1b2c3d4e5f60718")
        val tagUpper = UserTag.fromAuthorId("A1B2C3D4E5F60718")
        assertEquals(tagLower, tagUpper)
    }
}
