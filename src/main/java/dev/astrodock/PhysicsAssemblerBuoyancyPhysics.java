package dev.astrodock;

/** Pure displacement and force rules shared by the runtime and tests. */
final class PhysicsAssemblerBuoyancyPhysics {
    private static final double WATER_DENSITY = 10.5 / 11.0;
    private static final double MAX_CAVITY_ACCELERATION = 2.0;
    private static final double SAMPLE_VOLUME = 1.0 / 8.0;
    private static final double RIM_SAMPLE = 1.0 / 4.0;

    private PhysicsAssemblerBuoyancyPhysics() {
    }

    static double sampleVolume(final int wetSamples) {
        return Math.max(0, Math.min(8, wetSamples)) * SAMPLE_VOLUME;
    }

    static double openAirFraction(final int wetRimSamples) {
        return 1.0 - Math.max(0, Math.min(4, wetRimSamples)) * RIM_SAMPLE;
    }

    /** Uses Sable's water density and mass; the cap prevents a very large air pocket from launching a light shell. */
    static double force(final double displacedVolume, final double mass, final double gravity) {
        if (!Double.isFinite(displacedVolume) || displacedVolume <= 0.0
                || !Double.isFinite(mass) || mass <= 0.0 || !Double.isFinite(gravity) || gravity <= 0.0) {
            return 0.0;
        }
        return Math.min(displacedVolume * gravity * WATER_DENSITY, mass * gravity * MAX_CAVITY_ACCELERATION);
    }

    static double impulse(final double force, final double timeStep) {
        return force * timeStep;
    }
}
