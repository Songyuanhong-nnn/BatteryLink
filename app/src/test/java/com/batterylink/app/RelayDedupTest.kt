package com.batterylink.app

import com.batterylink.app.core.DeviceFold
import com.batterylink.app.core.RelayPolicy
import com.batterylink.app.model.ConnectionState
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.Hop
import com.batterylink.app.model.Transport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 间接设备去重与中继准入的回归测试。
 * 这些用例覆盖线上实际出现的三类重复：通道前缀差异、双通道上报、回环自引用。
 */
class RelayDedupTest {

    private fun dev(
        id: String,
        canonical: String?,
        hash: Int,
        hop: Hop,
        battery: Int = 80,
        online: Boolean = true
    ) = DeviceInfo(
        id = id,
        name = id,
        model = "m",
        osVersion = "-",
        transport = Transport.LAN,
        batteryLevel = battery,
        connectionState = if (online) ConnectionState.CONNECTED else ConnectionState.LOST,
        lastSeen = System.currentTimeMillis(),
        hop = hop,
        nodeHash = hash,
        canonicalId = canonical
    )

    @Test
    fun `直连与间接同身份折叠为一条并保留直连`() {
        val folded = DeviceFold.fold(
            listOf(
                dev("lan:BL-A", "BL-A", 0x1234, Hop.DIRECT),
                dev("relay:BL-A", "BL-A", 0x1234, Hop.RELAY)
            )
        )
        assertEquals(1, folded.size)
        assertEquals(Hop.DIRECT, folded[0].hop)
    }

    @Test
    fun `无稳定设备号时按 nodeHash 折叠`() {
        val folded = DeviceFold.fold(
            listOf(
                dev("AA:BB:CC:DD", null, 0x1234, Hop.DIRECT),
                dev("relay:BL-X", null, 0x1234, Hop.RELAY)
            )
        )
        assertEquals(1, folded.size)
        assertEquals(Hop.DIRECT, folded[0].hop)
    }

    @Test
    fun `不同设备不被折叠`() {
        val folded = DeviceFold.fold(
            listOf(
                dev("lan:BL-A", "BL-A", 1, Hop.DIRECT),
                dev("lan:BL-B", "BL-B", 2, Hop.DIRECT)
            )
        )
        assertEquals(2, folded.size)
    }

    @Test
    fun `离线直连仍优先于在线间接`() {
        val folded = DeviceFold.fold(
            listOf(
                dev("relay:BL-A", "BL-A", 0x1234, Hop.RELAY, online = true),
                dev("lan:BL-A", "BL-A", 0x1234, Hop.DIRECT, battery = -1, online = false)
            )
        )
        assertEquals(1, folded.size)
        assertEquals(Hop.DIRECT, folded[0].hop)
    }

    @Test
    fun `自引用被拒绝`() {
        val ctx = RelayPolicy.Context(
            selfId = "BL-SELF", selfHash = 999,
            hostId = "BL-HOST", hostHash = 888,
            hostIsRelay = false, hostParentId = null, directHashes = emptySet()
        )
        assertEquals(RelayPolicy.Reject.SELF, RelayPolicy.rejectReason("BL-SELF", 999, ctx))
    }

    @Test
    fun `带通道前缀的自引用同样被拒绝`() {
        val ctx = RelayPolicy.Context(
            selfId = "BL-SELF", selfHash = 999,
            hostId = "BL-HOST", hostHash = 888,
            hostIsRelay = false, hostParentId = null, directHashes = emptySet()
        )
        assertEquals(RelayPolicy.Reject.SELF, RelayPolicy.rejectReason("lan:BL-SELF", 999, ctx))
    }

    @Test
    fun `转发者自身被拒绝`() {
        val ctx = RelayPolicy.Context("BL-SELF", 999, "BL-HOST", 888, false, null, emptySet())
        assertEquals(RelayPolicy.Reject.HOST, RelayPolicy.rejectReason("BL-HOST", 888, ctx))
    }

    @Test
    fun `已直连的设备不再生成间接卡片`() {
        val ctx = RelayPolicy.Context("BL-SELF", 999, "BL-HOST", 888, false, null, setOf(5))
        assertEquals(RelayPolicy.Reject.DIRECT, RelayPolicy.rejectReason("BL-C", 5, ctx))
    }

    @Test
    fun `回环关系被拒绝`() {
        val ctx = RelayPolicy.Context("BL-SELF", 999, "BL-HOST", 888, true, "lan:BL-C", emptySet())
        assertEquals(RelayPolicy.Reject.CYCLE, RelayPolicy.rejectReason("BL-C", 5, ctx))
    }

    @Test
    fun `正常间接设备放行`() {
        val ctx = RelayPolicy.Context("BL-SELF", 999, "BL-HOST", 888, false, null, emptySet())
        assertNull(RelayPolicy.rejectReason("BL-D", 7, ctx))
    }

    @Test
    fun `折叠后顺序稳定且身份唯一`() {
        val input = listOf(
            dev("lan:BL-A", "BL-A", 1, Hop.DIRECT),
            dev("relay:BL-A", "BL-A", 1, Hop.RELAY),
            dev("lan:BL-B", "BL-B", 2, Hop.DIRECT)
        )
        val folded = DeviceFold.fold(input)
        assertEquals(2, folded.size)
        assertTrue(folded.map { it.canonicalId }.toSet().size == folded.size)
    }
}
