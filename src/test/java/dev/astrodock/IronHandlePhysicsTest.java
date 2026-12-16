package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IronHandlePhysicsTest {
    @Test
    void distanceIsClampedToTheHandleAndPlayerReach() {
        assertEquals(1.0, IronHandlePhysics.clampRange(-3.0, 4.5));
        assertEquals(4.5, IronHandlePhysics.clampRange(12.0, 4.5));
        assertEquals(5.0, IronHandlePhysics.clampRange(12.0, 8.0));
        assertEquals(1.0, IronHandlePhysics.clampRange(Double.NaN, 4.5));
        assertEquals(3.0, IronHandlePhysics.scroll(2.0, 1.0, 4.5));
        assertEquals(1.0, IronHandlePhysics.scroll(1.0, -1.0, 4.5));
        assertEquals(2.0, IronHandlePhysics.scroll(2.0, Double.POSITIVE_INFINITY, 4.5));
    }

    @Test
    void startHoldAndCarryHaveDifferentReachLimits() {
        assertTrue(IronHandlePhysics.withinReach(5.0 * 5.0, 4.5, IronHandlePhysics.INITIAL_SLOP));
        assertFalse(IronHandlePhysics.withinReach(5.5 * 5.5, 4.5, IronHandlePhysics.INITIAL_SLOP));
        assertTrue(IronHandlePhysics.withinReach(8.0 * 8.0, 4.5, IronHandlePhysics.HOLD_SLOP));
        assertFalse(IronHandlePhysics.withinReach(9.0 * 9.0, 4.5, IronHandlePhysics.HOLD_SLOP));
        assertTrue(IronHandlePhysics.withinReach(6.0 * 6.0, 4.5, IronHandlePhysics.CARRY_SLOP));
        assertFalse(IronHandlePhysics.withinReach(-1.0, 4.5, IronHandlePhysics.HOLD_SLOP));
        assertFalse(IronHandlePhysics.withinReach(Double.NaN, 4.5, IronHandlePhysics.HOLD_SLOP));
    }

    @Test
    void onlyShiftOrCreativeFlightMovesTheObject() {
        assertFalse(IronHandlePhysics.movesBody(false, false));
        assertTrue(IronHandlePhysics.movesBody(true, false));
        assertTrue(IronHandlePhysics.movesBody(false, true));
        assertTrue(IronHandlePhysics.movesBody(true, true));
        assertTrue(IronHandlePhysics.canCarry(true, false, false, false, false));
        assertTrue(IronHandlePhysics.canCarry(false, true, false, false, false));
        assertTrue(IronHandlePhysics.canCarry(false, false, true, false, false));
        assertTrue(IronHandlePhysics.canCarry(false, false, false, true, false));
        assertFalse(IronHandlePhysics.canCarry(false, false, false, false, false));
        assertFalse(IronHandlePhysics.canCarry(true, false, false, false, true));
    }

    @Test
    void playerOffsetAndCarryOffsetAreDistinct() {
        assertEquals(1.2, IronHandlePhysics.playerOffset(3.0, 0.0), 1.0e-9);
        assertEquals(1.6, IronHandlePhysics.playerOffset(3.0, -0.4), 1.0e-9);
        assertEquals(1.2, IronHandlePhysics.playerOffset(3.0, 0.4), 1.0e-9);
        assertEquals(2.0, IronHandlePhysics.carryDistance(1.0));
        assertEquals(4.5, IronHandlePhysics.carryDistance(4.5));
        assertEquals(2.0, IronHandlePhysics.playerStep(3.0));
        assertEquals(-2.0, IronHandlePhysics.playerStep(-3.0));
    }

    @Test
    void heartbeatsExpireIfAReleasePacketIsLost() {
        assertFalse(IronHandlePhysics.timedOut(100, 100));
        assertFalse(IronHandlePhysics.timedOut(119, 100));
        assertTrue(IronHandlePhysics.timedOut(120, 100));
        assertTrue(IronHandlePhysics.timedOut(121, 100));
        assertTrue(IronHandlePhysics.HEARTBEAT_TICKS < IronHandlePhysics.TIMEOUT_TICKS);
    }
}
