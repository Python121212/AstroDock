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
}
