package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MechanicalBearingPhysicsTest {
    @Test
    void oneTurnTakesFourSeconds() {
        double angle = 0.0;
        for (int tick = 0; tick < 80; tick++) {
            angle = MechanicalBearingPhysics.advance(angle, 0.05);
        }
        assertEquals(2.0 * Math.PI, angle, MechanicalBearingPhysics.SETTLE_EPSILON);
    }

    @Test
    void advanceNeverRunsBackwards() {
        assertEquals(1.0, MechanicalBearingPhysics.advance(1.0, -1.0));
        assertEquals(1.0, MechanicalBearingPhysics.advance(1.0, 0.0));
        assertEquals(1.0 + Math.PI / 4.0, MechanicalBearingPhysics.advance(1.0, 0.5));
    }

    @Test
    void settleTargetPicksTheNearestRightAngle() {
        assertEquals(0.0, MechanicalBearingPhysics.settleTarget(0.1));
        assertEquals(MechanicalBearingPhysics.QUARTER_TURN,
                MechanicalBearingPhysics.settleTarget(Math.PI / 4.0 + 0.05));
        assertEquals(-MechanicalBearingPhysics.QUARTER_TURN,
                MechanicalBearingPhysics.settleTarget(-Math.PI / 4.0 - 0.05));
        assertEquals(Math.PI, MechanicalBearingPhysics.settleTarget(Math.PI - 0.05));
        assertEquals(Math.PI, MechanicalBearingPhysics.settleTarget(Math.PI + 0.05));
        assertEquals(-Math.PI, MechanicalBearingPhysics.settleTarget(-Math.PI + 0.05));
    }

    @Test
    void settledComparesWithTolerance() {
        assertTrue(MechanicalBearingPhysics.settled(Math.PI, Math.PI));
        assertTrue(MechanicalBearingPhysics.settled(Math.PI, Math.PI + 0.001));
        assertFalse(MechanicalBearingPhysics.settled(Math.PI, Math.PI + 0.1));
    }

    @Test
    void unwrapContinuesAcrossTheWrapPoint() {
        final double previous = Math.PI - 0.05;
        final double raw = -Math.PI + 0.05;
        assertEquals(previous + 0.10, MechanicalBearingPhysics.unwrap(previous, raw), 1.0E-9);
    }

    @Test
    void unwrapAbsorbsQuaternionSignFlips() {
        // A sign flip reads as a spurious half turn; the branch closest to the previous angle must win.
        final double previous = 1.0;
        assertEquals(previous + 0.05, MechanicalBearingPhysics.unwrap(previous, 1.05 + Math.PI), 1.0E-9);
        assertEquals(previous + 0.05, MechanicalBearingPhysics.unwrap(previous, 1.05 - Math.PI), 1.0E-9);
    }

    @Test
    void unwrapKeepsNormalStepsIntact() {
        assertEquals(2.05, MechanicalBearingPhysics.unwrap(2.0, 2.05), 1.0E-9);
        assertEquals(-2.05, MechanicalBearingPhysics.unwrap(-2.0, -2.05), 1.0E-9);
        assertEquals(0.0, MechanicalBearingPhysics.unwrap(0.0, 0.0), 1.0E-9);
    }

    @Test
    void principalFoldsAnglesIntoTheMotorRange() {
        assertEquals(Math.PI, MechanicalBearingPhysics.principal(Math.PI), 1.0E-9);
        assertEquals(-Math.PI, MechanicalBearingPhysics.principal(-Math.PI), 1.0E-9);
        assertEquals(-Math.PI / 2.0, MechanicalBearingPhysics.principal(3.0 * Math.PI / 2.0), 1.0E-9);
        assertEquals(Math.PI / 2.0, MechanicalBearingPhysics.principal(5.0 * Math.PI / 2.0), 1.0E-9);
        assertEquals(5.0 - 2.0 * Math.PI, MechanicalBearingPhysics.principal(5.0), 1.0E-9);
        assertEquals(0.4, MechanicalBearingPhysics.principal(0.4), 1.0E-9);
    }

    @Test
    void principalKeepsSettledAnglesEquivalent() {
        final double angle = 4.0;
        final double target = MechanicalBearingPhysics.settleTarget(angle);
        final double difference = MechanicalBearingPhysics.principal(target)
                - MechanicalBearingPhysics.principal(angle);
        assertTrue(Math.abs(difference) <= Math.PI / 4.0 + 1.0E-9,
                "settled target stays within a quarter turn of the principal angle");
    }
}
