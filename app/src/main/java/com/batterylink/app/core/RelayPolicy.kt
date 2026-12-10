package com.batterylink.app.core

/**
 * 间接设备（中继）准入规则。
 *
 * 抽成纯函数的目的：这套判断是"自引用 / 重复 / 回环"三类线上问题的唯一裁决点，
 * 放在这里可以逐条复核，不被合并逻辑的副作用掩盖。
 *
 * 拒绝的四类情形：
 *  1. SELF      —— peer 就是本机（A 开热点给 B，B 回报的 peers 里包含 A）
 *  2. HOST      —— peer 就是转发者自己
 *  3. DIRECT    —— 该 hash 已有直连设备，再造间接卡片会造成重复显示
 *  4. CYCLE     —— 转发者本身是本机的中继，而 peer 是它的上级，构成 A→B→A 回环
 */
object RelayPolicy {

    enum class Reject { SELF, HOST, DIRECT, CYCLE }

    data class Context(
        val selfId: String,
        val selfHash: Int,
        val hostId: String,
        val hostHash: Int,
        val hostIsRelay: Boolean,
        val hostParentId: String?,
        val directHashes: Set<Int>
    )

    /** null 表示接受；否则给出拒绝原因 */
    fun rejectReason(peerId: String, peerHash: Int, ctx: Context): Reject? {
        if (peerId == ctx.selfId || (peerHash != 0 && peerHash == ctx.selfHash)) return Reject.SELF

        val bareId = peerId.removePrefix("lan:").removePrefix("relay:")
        val hostBare = ctx.hostId.removePrefix("lan:").removePrefix("relay:")
        if (bareId == hostBare) return Reject.HOST
        if (peerHash != 0 && peerHash == ctx.hostHash) return Reject.HOST

        if (peerHash != 0 && ctx.directHashes.contains(peerHash)) return Reject.DIRECT

        if (ctx.hostIsRelay && ctx.hostParentId != null) {
            val parent = ctx.hostParentId.removePrefix("lan:").removePrefix("relay:")
            if (parent == bareId) return Reject.CYCLE
        }
        return null
    }
}
