package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PhysicsAssemblerGridTest {
    @Test
    void detectsAllCardinalYawRotations() {
        assertEquals(0, PhysicsAssemblerGrid.quarterTurns(0, 0, -1, 0, 1, 0));
        assertEquals(1, PhysicsAssemblerGrid.quarterTurns(1, 0, 0, 0, 1, 0));
        assertEquals(2, PhysicsAssemblerGrid.quarterTurns(0, 0, 1, 0, 1, 0));
        assertEquals(3, PhysicsAssemblerGrid.quarterTurns(-1, 0, 0, 0, 1, 0));
    }

    @Test
    void acceptsSmallPhysicsDriftButNotDiagonalOrTippedBodies() {
        assertEquals(0, PhysicsAssemblerGrid.quarterTurns(0.02, 0.01, -0.99, 0.01, 0.99, 0.02));
        assertEquals(-1, PhysicsAssemblerGrid.quarterTurns(0.707, 0, -0.707, 0, 1, 0));
        assertEquals(-1, PhysicsAssemblerGrid.quarterTurns(0, 0, -1, 0.5, 0.86, 0));
        assertEquals(-1, PhysicsAssemblerGrid.quarterTurns(0, 0, -1, 0, -1, 0));
        assertEquals(-1, PhysicsAssemblerGrid.quarterTurns(Double.NaN, 0, -1, 0, 1, 0));
    }

    @Test
    void snapsDiagonalAndTippedBodiesToTheNearestCardinalYaw() {
        assertEquals(0, PhysicsAssemblerGrid.snapQuarterTurns(0.6, 0, -0.8, 0, 1, 0));
        assertEquals(1, PhysicsAssemblerGrid.snapQuarterTurns(0.8, 0, -0.6, 0, 1, 0));
        assertEquals(2, PhysicsAssemblerGrid.snapQuarterTurns(0.1, 0, 0.99, 0, 1, 0));
        assertEquals(3, PhysicsAssemblerGrid.snapQuarterTurns(-0.8, 0, -0.6, 0, 1, 0));
        assertEquals(0, PhysicsAssemblerGrid.snapQuarterTurns(0, 1, 0, 0, 0, 1));
        assertEquals(1, PhysicsAssemblerGrid.snapQuarterTurns(0, 1, 0, -1, 0, 0));
        assertEquals(0, PhysicsAssemblerGrid.snapQuarterTurns(Double.NaN, 0, -1, 0, 1, 0));
    }

    @Test
    void convertsClockwiseToSableCounterClockwiseAngles() {
        assertEquals(0, PhysicsAssemblerGrid.assemblyAngle(0));
        assertEquals(3, PhysicsAssemblerGrid.assemblyAngle(1));
        assertEquals(2, PhysicsAssemblerGrid.assemblyAngle(2));
        assertEquals(1, PhysicsAssemblerGrid.assemblyAngle(3));
    }
}
