package dev.jiodive.vr

import org.junit.Assert.assertEquals
import org.junit.Test

class CastServerTest {
    @Test fun unmaskReplacesMdnsHostsOnly() {
        val sdp = "a=candidate:1 1 udp 2122260223 4f1b2c3d-1111-2222-3333-444455556666.local 50000 typ host\r\n" +
            "a=candidate:2 1 udp 1686052607 203.0.113.9 50001 typ srflx\r\n"
        val out = CastServer.unmask(sdp, "192.168.1.20")
        assertEquals(sdp.replace("4f1b2c3d-1111-2222-3333-444455556666.local", "192.168.1.20"), out)
        assertEquals(sdp, CastServer.unmask(sdp, ""))
    }
}
