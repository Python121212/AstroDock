package dev.astrodock;

/**
 * Registry-id checks for optional Create integration. AstroDock never requires Create:
 * these ids simply never match when Create is absent.
 */
public final class CreateCompat {
    public static final String EXTENDO_GRIP = "create:extendo_grip";
    public static final String WRENCH = "create:wrench";

    private CreateCompat() {
    }

    public static boolean matches(final String itemId, final String createItem) {
        return itemId != null && itemId.equals(createItem);
    }
}
