package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhysicsAssemblerAttachmentTest {
    @Test
    void replacementOnlyAdoptsAManagedBodyWithAnAdjacentTarget() {
        assertTrue(PhysicsAssemblerAttachment.canAttach(true, true, true));
        assertFalse(PhysicsAssemblerAttachment.canAttach(false, true, true));
        assertFalse(PhysicsAssemblerAttachment.canAttach(true, false, true));
        assertFalse(PhysicsAssemblerAttachment.canAttach(true, true, false));
    }

    @Test
    void aSplitRetargetsOnlyAnActiveOrTrackedAssemblerFromAManagedParent() {
        assertTrue(PhysicsAssemblerAttachment.canRetarget(true, true, true));
        assertFalse(PhysicsAssemblerAttachment.canRetarget(false, true, true));
        assertFalse(PhysicsAssemblerAttachment.canRetarget(true, false, true));
        assertFalse(PhysicsAssemblerAttachment.canRetarget(true, true, false));
    }
}
