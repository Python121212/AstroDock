package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhysicsAssemblerLeverTest {
    @Test
    void movingUpIncreasesTheLeverPosition() {
        assertTrue(PhysicsAssemblerLever.fromPitch(-10.0) > 0.0);
        assertTrue(PhysicsAssemblerLever.fromPitch(10.0) < 0.0);
    }

    @Test
    void leverStaysWithinItsTrack() {
        assertEquals(0.0, PhysicsAssemblerLever.move(0.1, -5.0));
        assertEquals(1.0, PhysicsAssemblerLever.move(0.9, 5.0));
    }

    @Test
    void onlyTheOppositeStateCanBeSelected() {
        assertTrue(PhysicsAssemblerLever.decision(0.7, false));
        assertFalse(PhysicsAssemblerLever.decision(0.3, true));
        assertNull(PhysicsAssemblerLever.decision(0.5, false));
        assertNull(PhysicsAssemblerLever.decision(0.5, true));
        assertNull(PhysicsAssemblerLever.decision(0.0, false));
        assertNull(PhysicsAssemblerLever.decision(1.0, true));
    }
}
