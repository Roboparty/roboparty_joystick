// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import roboparty.v1.Status.Notice

/**
 * 通知历史：按 seq 去重，只留最新的 [capacity] 条，最新在前。
 *
 * 服务端每次连接都会重放通知尾部，重复是常态；seq 比已见最新值小的通知
 * 说明是旧事件，直接丢掉。seq 为 0 的通知没有排序信息，收下但不推进游标。
 */
class NoticeHistory(private val capacity: Int = DEFAULT_CAPACITY) {

    companion object {
        const val DEFAULT_CAPACITY = 50
    }

    private val newestFirst = ArrayList<Notice>(capacity)
    private var newestSeq = 0L
    private var snapshot: List<Notice> = emptyList()

    val notices: List<Notice> get() = snapshot

    fun add(notice: Notice): List<Notice> {
        val seq = notice.seq
        if (seq != 0L) {
            // seq 是 uint64：Java long 只有按无符号比较才能跨过 2^63。
            if (java.lang.Long.compareUnsigned(seq, newestSeq) <= 0) return snapshot
            newestSeq = seq
        }
        newestFirst.add(0, notice)
        if (newestFirst.size > capacity) {
            newestFirst.subList(capacity, newestFirst.size).clear()
        }
        snapshot = newestFirst.toList()
        return snapshot
    }

    /** 条件解除：把某条粘性通知移出历史（例如手柄已拔掉）。 */
    fun dropSticky(code: String): List<Notice> {
        if (newestFirst.removeAll { it.sticky && it.code == code }) {
            snapshot = newestFirst.toList()
        }
        return snapshot
    }

    /**
     * 服务端 seq 回退：`events.json` 被清、换了 state 目录或换了机器。
     *
     * 水位退到 0 而不是 `serverSeq`：服务端紧接着会重放 `1..serverSeq` 的尾部，
     * 退到 `serverSeq` 会把整段重放的历史全当旧事件丢掉。
     */
    fun realign(serverSeq: Long): List<Notice> {
        if (java.lang.Long.compareUnsigned(serverSeq, newestSeq) >= 0) return snapshot
        newestFirst.clear()
        newestSeq = 0L
        snapshot = emptyList()
        return snapshot
    }

    /** 当前历史（最新在前）；断线时保留，重连靠 seq 去重。 */
    fun snapshot(): List<Notice> = snapshot

    fun clear(): List<Notice> {
        newestFirst.clear()
        newestSeq = 0L
        snapshot = emptyList()
        return snapshot
    }
}
