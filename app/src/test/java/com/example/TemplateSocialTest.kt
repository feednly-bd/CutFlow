package com.example

import com.example.templates.LocalTemplateComment
import com.example.templates.TemplateComment
import com.example.templates.TemplateSocialState
import com.example.templates.formatTemplateCount
import com.example.templates.localCommentDelta
import com.example.templates.mergedComments
import com.example.templates.shareCount
import com.example.templates.toggledCount
import org.junit.Assert.assertEquals
import org.junit.Test

/** Template feed social counts: reference-design formatting and no double counting after sync. */
class TemplateSocialTest {

    @Test
    fun countsAreFormattedLikeTheReferenceDesign() {
        assertEquals("0", formatTemplateCount(0))
        assertEquals("175", formatTemplateCount(175))
        assertEquals("1,141", formatTemplateCount(1141))
        assertEquals("9,999", formatTemplateCount(9999))
        assertEquals("18.4K", formatTemplateCount(18400))
        assertEquals("10K", formatTemplateCount(10000))
        assertEquals("1.2M", formatTemplateCount(1_200_000))
        assertEquals("0", formatTemplateCount(-5))
    }

    @Test
    fun likeToggleAdjustsTheServerCountOnlyByTheLocalDifference() {
        // guest / not yet synced: my like adds one, unliking removes it again
        assertEquals(101, toggledCount(100, serverFlag = false, localFlag = true))
        assertEquals(100, toggledCount(100, serverFlag = false, localFlag = false))
        assertEquals(100, toggledCount(100, serverFlag = false, localFlag = null))
        // after sync + refresh the server count already includes me: no double count
        assertEquals(101, toggledCount(101, serverFlag = true, localFlag = true))
        assertEquals(100, toggledCount(101, serverFlag = true, localFlag = false))
        assertEquals(0, toggledCount(0, serverFlag = true, localFlag = false))
    }

    @Test
    fun shareCountNeverGoesBackwardsAfterSync() {
        val state = TemplateSocialState(extraShares = 2, shareBase = 336)
        assertEquals(338, shareCount(336, state))   // before the server catches up
        assertEquals(338, shareCount(338, state))   // after refresh: still 338, not 340
        assertEquals(400, shareCount(400, state))   // other people shared too
        assertEquals(5, shareCount(5, null))
    }

    @Test
    fun commentsMergeWithoutDuplicates() {
        val server = listOf(TemplateComment("a", "Rahim", "nice", 10), TemplateComment("b", "You", "mine", 20))
        val local = listOf(
            LocalTemplateComment("b", "You", "mine", 20, synced = true),
            LocalTemplateComment("c", "You", "guest note", 30, synced = false)
        )
        assertEquals(listOf("a", "b", "c"), mergedComments(server, local, serverLoaded = true).map { it.id })
        // only the unsynced guest comment is missing from the server count
        assertEquals(1, localCommentDelta(server, local, serverLoaded = true))
        // before the server list loads, synced locals still show and don't inflate the count
        assertEquals(listOf("b", "c"), mergedComments(emptyList(), local, serverLoaded = false).map { it.id })
        assertEquals(1, localCommentDelta(emptyList(), local, serverLoaded = false))
    }
}
