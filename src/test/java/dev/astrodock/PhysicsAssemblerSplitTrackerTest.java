package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhysicsAssemblerSplitTrackerTest {
    @Test
    void onlyTheChildAtTheSplitAnchorIsClaimed() {
        final PhysicsAssemblerSplitTracker tracker = new PhysicsAssemblerSplitTracker();
        tracker.expect(20.5, 70.5, -10.5);
        assertFalse(tracker.matches(21.5, 70.5, -10.5));
        assertFalse(tracker.matches(20.5, 71.5, -10.5));
        assertTrue(tracker.matches(20.5, 70.5, -10.5));
        assertFalse(tracker.matches(20.5, 70.5, -10.5));
    }

    @Test
    void toleratesFloatingPointRoundingButNotAnotherBody() {
        final PhysicsAssemblerSplitTracker tracker = new PhysicsAssemblerSplitTracker();
        tracker.expect(1.25, -12.75, 3.5);
        assertFalse(tracker.matches(1.2511, -12.75, 3.5));
        assertTrue(tracker.matches(1.2501, -12.75, 3.5));
    }

    @Test
    void aNewSplitReplacesAnUnmatchedNotification() {
        final PhysicsAssemblerSplitTracker tracker = new PhysicsAssemblerSplitTracker();
        tracker.expect(10.5, 20.5, 30.5);
        tracker.expect(-10.5, -20.5, -30.5);
        assertFalse(tracker.matches(10.5, 20.5, 30.5));
        assertTrue(tracker.matches(-10.5, -20.5, -30.5));
    }

    @Test
    void clearingOrInvalidCoordinatesCannotClaimAChild() {
        final PhysicsAssemblerSplitTracker tracker = new PhysicsAssemblerSplitTracker();
        assertFalse(tracker.matches(0, 0, 0));
        tracker.expect(0, 0, 0);
        tracker.clear();
        assertFalse(tracker.matches(0, 0, 0));
        tracker.expect(Double.NaN, 0, 0);
        assertFalse(tracker.matches(0, 0, 0));
        tracker.expect(0, 0, 0);
        assertFalse(tracker.matches(Double.POSITIVE_INFINITY, 0, 0));
        assertTrue(tracker.matches(0, 0, 0));
    }
}
