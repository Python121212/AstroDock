package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhysicsAssemblerHoldTest {
    @Test
    void shortClickDoesNotStartMining() {
        final PhysicsAssemblerHold hold = new PhysicsAssemblerHold();
        for (int tick = 1; tick < PhysicsAssemblerHold.HOLD_TICKS; tick++) {
            assertFalse(hold.tick());
        }
        assertFalse(hold.started());
        assertTrue(hold.isShortClick());
    }

    @Test
    void longHoldStartsMiningExactlyOnce() {
        final PhysicsAssemblerHold hold = new PhysicsAssemblerHold();
        for (int tick = 1; tick < PhysicsAssemblerHold.HOLD_TICKS; tick++) {
            assertFalse(hold.tick());
        }
        assertTrue(hold.tick());
        assertTrue(hold.started());
        assertFalse(hold.isShortClick());
        assertFalse(hold.tick());
        assertFalse(hold.tick());
    }

    @Test
    void aNewPressHasItsOwnHoldThreshold() {
        final PhysicsAssemblerHold first = new PhysicsAssemblerHold();
        for (int tick = 0; tick < PhysicsAssemblerHold.HOLD_TICKS; tick++) {
            first.tick();
        }
        final PhysicsAssemblerHold second = new PhysicsAssemblerHold();
        assertFalse(second.tick());
        assertFalse(second.started());
    }
}
