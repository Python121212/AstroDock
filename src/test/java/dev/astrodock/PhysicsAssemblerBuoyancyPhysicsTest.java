package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhysicsAssemblerBuoyancyPhysicsTest {
    @Test
    void immersionUsesOnlyTheSubmergedPartOfACavity() {
        assertEquals(0.0, PhysicsAssemblerBuoyancyPhysics.sampleVolume(0));
        assertEquals(0.5, PhysicsAssemblerBuoyancyPhysics.sampleVolume(4));
        assertEquals(1.0, PhysicsAssemblerBuoyancyPhysics.sampleVolume(8));
    }

    @Test
    void openHullsLoseBuoyancyAsWaterReachesTheRim() {
        assertEquals(1.0, PhysicsAssemblerBuoyancyPhysics.openAirFraction(0));
        assertEquals(0.5, PhysicsAssemblerBuoyancyPhysics.openAirFraction(2));
        assertEquals(0.0, PhysicsAssemblerBuoyancyPhysics.openAirFraction(4));
    }

    @Test
    void cavityVolumeScalesBuoyancyAndDryAirDoesNotApplyAForce() {
        final double one = PhysicsAssemblerBuoyancyPhysics.force(1.0, 100.0, 11.0);
        final double two = PhysicsAssemblerBuoyancyPhysics.force(2.0, 100.0, 11.0);
        assertEquals(10.5, one, 1.0e-9);
        assertEquals(21.0, two, 1.0e-9);
        assertEquals(0.0, PhysicsAssemblerBuoyancyPhysics.force(0.0, 100.0, 11.0));
        assertEquals(0.0, PhysicsAssemblerBuoyancyPhysics.force(1.0, 100.0, 0.0));
    }

    @Test
    void massLimitsExtremeLaunchesWithoutRemovingMaterialWeight() {
        final double light = PhysicsAssemblerBuoyancyPhysics.force(100.0, 1.0, 11.0);
        final double heavy = PhysicsAssemblerBuoyancyPhysics.force(100.0, 2.0, 11.0);
        assertEquals(22.0, light, 1.0e-9);
        assertEquals(44.0, heavy, 1.0e-9);
        assertTrue(light / 1.0 == heavy / 2.0);
    }

    @Test
    void impulsesUseTheSablePhysicsSubstep() {
        assertEquals(0.2625, PhysicsAssemblerBuoyancyPhysics.impulse(10.5, 0.025), 1.0e-9);
    }
}
