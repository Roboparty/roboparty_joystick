// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Status.Notice

class NoticeHistoryTest {

    private fun notice(seq: Long, text: String = "n$seq"): Notice =
        Notice.newBuilder().setSeq(seq).setText(text).build()

    @Test
    fun newestNoticeComesFirst() {
        val history = NoticeHistory()
        history.add(notice(1))
        val notices = history.add(notice(2))
        assertEquals(listOf(2L, 1L), notices.map { it.seq })
    }

    @Test
    fun freshWarningNoticeStaysUnreplayedForBannerDisplay() {
        val history = NoticeHistory()
        val warning = Notice.newBuilder()
            .setSeq(7)
            .setCode("PAIRING_BLOCK_WARNING")
            .setText("安全警告：历史配对异常")
            .setReplayed(false)
            .build()
        val notices = history.add(warning)
        assertEquals(listOf(7L), notices.map { it.seq })
        assertFalse(notices.first().replayed)
        // A replay of the same seq after reconnect is still deduplicated.
        val replayed = warning.toBuilder().setReplayed(true).build()
        assertEquals(listOf(7L), history.add(replayed).map { it.seq })
        assertFalse(history.notices.first().replayed)
    }

    @Test
    fun duplicateAndOlderSeqsAreDropped() {
        val history = NoticeHistory()
        history.add(notice(3))
        history.add(notice(3))
        history.add(notice(1))
        val notices = history.add(notice(4))
        assertEquals(listOf(4L, 3L), notices.map { it.seq })
    }

    @Test
    fun historyIsCappedAtTheNewestEntries() {
        val history = NoticeHistory(capacity = 50)
        for (seq in 1L..60L) history.add(notice(seq))

        val notices = history.notices
        assertEquals(50, notices.size)
        assertEquals(60L, notices.first().seq)
        assertEquals(11L, notices.last().seq)
    }

    @Test
    fun zeroSeqNoticesAreKeptWithoutMovingTheCursor() {
        val history = NoticeHistory()
        history.add(notice(0, "a"))
        history.add(notice(0, "b"))
        history.add(notice(1))
        val notices = history.add(notice(0, "c"))

        assertEquals(4, notices.size)
        assertEquals(1L, notices[1].seq)
    }

    @Test
    fun clearResetsTheCursor() {
        val history = NoticeHistory()
        history.add(notice(9))
        assertTrue(history.clear().isEmpty())

        // 新会话的 seq 从头开始，不能被上一轮的游标挡掉。
        val notices = history.add(notice(1))
        assertEquals(listOf(1L), notices.map { it.seq })
    }

    @Test
    fun serverSeqGoingBackwardsResetsTheWatermark() {
        val history = NoticeHistory()
        history.add(notice(440))
        history.add(notice(441))

        // 服务端 events.json 被清：seq 从 1 重来，本地水位退到 0，
        // 随后重放的 1..serverSeq 才能收下。
        assertEquals(emptyList<Long>(), history.realign(2).map { it.seq })
        assertEquals(listOf(1L), history.add(notice(1)).map { it.seq })
        assertEquals(listOf(2L, 1L), history.add(notice(2)).map { it.seq })
    }

    @Test
    fun realignIsANoopWhenTheServerIsAhead() {
        val history = NoticeHistory()
        history.add(notice(5))
        assertEquals(listOf(5L), history.realign(9).map { it.seq })
        assertEquals(listOf(9L, 5L), history.add(notice(9)).map { it.seq })
    }
}
