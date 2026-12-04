package dev.jiodive.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** Checks the gaze-ray/screen intersection that turns head direction into click coordinates. */
class ScreenHitTest {
    private val w = 3.2f; private val h = 1.8f; private val d = 3f

    @Test fun centreHitsMiddle() {
        for (theta in listOf(0f, 0.5f, 1.4f)) {
            val r = VrRenderer.screenHit(0f, 0f, -1f, w, h, d, theta)!!
            assertEquals(0.5f, r[0], 1e-4f); assertEquals(0.5f, r[1], 1e-4f); assertEquals(d, r[2], 1e-3f)
        }
    }

    @Test fun flatEdges() {
        // Ray to the top-right corner of a flat screen.
        val r = VrRenderer.screenHit(w / 2 * 0.99f, h / 2 * 0.99f, -d, w, h, d, 0f)!!
        assertEquals(0.995f, r[0], 1e-3f); assertEquals(0.005f, r[1], 1e-3f)
    }

    @Test fun curvedRightEdgeMatchesMesh() {
        // Aim at the mesh vertex at u = 0.9 on the curved screen (same formula as buildMesh).
        val theta = 1.0f; val rad = w / theta; val phi = 0.4f * theta
        val x = rad * sin(phi); val z = -d + rad * (1 - cos(phi))
        val r = VrRenderer.screenHit(x, 0f, z, w, h, d, theta)!!
        assertEquals(0.9f, r[0], 1e-3f); assertEquals(0.5f, r[1], 1e-3f)
    }

    @Test fun missesOutsideAndBehind() {
        assertNull(VrRenderer.screenHit(0f, 0f, 1f, w, h, d, 0f))
        assertNull(VrRenderer.screenHit(5f, 0f, -1f, w, h, d, 0f))
        assertNull(VrRenderer.screenHit(0f, 2f, -1f, w, h, d, 0.7f))
    }

    @Test fun driftFilterTakesShortWayRound() {
        // Just below +pi to just above -pi is a small step, not a full turn.
        val f = VrRenderer.follow(3.1f, -3.1f, 0.5f)
        assertEquals(Math.PI.toFloat(), kotlin.math.abs(f), 1e-3f)
        assertEquals(0.5f, VrRenderer.follow(0f, 1f, 0.5f), 1e-6f)
    }
}
