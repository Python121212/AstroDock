package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GunImpactPhysicsTest {
    @Test
    void singleWeakHitStillPushesLikeOnePunchUnit() {
        assertEquals(1.0, GunImpactPhysics.strength(0.0));
        assertEquals(1.0, GunImpactPhysics.strength(1.0));
    }

    @Test
    void strengthScalesWithMassInsideThePunchBand() {
        assertEquals(4.0, GunImpactPhysics.strength(4.0));
        assertEquals(8.0, GunImpactPhysics.strength(8.0));
    }

    @Test
    void heavyBodiesCapAtEightTimesBaseStrength() {
        assertEquals(8.0, GunImpactPhysics.strength(1000.0));
        assertEquals(1.0, GunImpactPhysics.STRENGTH);
    }
}
