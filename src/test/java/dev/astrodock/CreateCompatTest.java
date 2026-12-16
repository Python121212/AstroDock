package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CreateCompatTest {
    @Test
    void matchesOnlyExactCreateItemIds() {
        assertTrue(CreateCompat.matches("create:wrench", CreateCompat.WRENCH));
        assertTrue(CreateCompat.matches("create:extendo_grip", CreateCompat.EXTENDO_GRIP));
        assertFalse(CreateCompat.matches("create:wrench", CreateCompat.EXTENDO_GRIP));
        assertFalse(CreateCompat.matches("create:extended_wrench", CreateCompat.WRENCH));
        assertFalse(CreateCompat.matches("astrodock:iron_handle", CreateCompat.WRENCH));
        assertFalse(CreateCompat.matches("minecraft:air", CreateCompat.EXTENDO_GRIP));
        assertFalse(CreateCompat.matches(null, CreateCompat.WRENCH));
    }
}
