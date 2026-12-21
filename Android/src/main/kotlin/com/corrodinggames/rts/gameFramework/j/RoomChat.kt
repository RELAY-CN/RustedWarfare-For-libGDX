package com.corrodinggames.rts.gameFramework.j

import kim.der.relaycn.rwframework.ui.GameEvent

/** 原版队列按消息对象滚动。文本相同的两条消息也要分别交付。 */
internal class RoomChat {
    private var last: b? = null

    fun poll(log: a, receive: (GameEvent.Chat) -> Unit) {
        val rows = log.a
        if (rows.isEmpty()) {
            last = null
            return
        }
        // 一次快照避免在网络线程淘汰旧消息时计算出错误的起点。
        val snapshot = rows.toArray()
        val start = snapshot.indexOfLast { it === last } + 1
        for (index in start until snapshot.size) {
            val row = snapshot[index] as b
            last = row
            receive(GameEvent.Chat(row.a, row.b ?: "系统", row.c))
        }
    }
}
