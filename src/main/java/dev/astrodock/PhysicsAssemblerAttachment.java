package dev.astrodock;

/** Rules for adopting an existing physical body without assembling an unrelated Sable sub-level. */
final class PhysicsAssemblerAttachment {
    private PhysicsAssemblerAttachment() {
    }

    static boolean canAttach(final boolean managed, final boolean sameBody, final boolean validTarget) {
        return managed && sameBody && validTarget;
    }

    static boolean canRetarget(final boolean parentManaged, final boolean distinctBodies, final boolean activeOrTracked) {
        return parentManaged && distinctBodies && activeOrTracked;
    }
}
