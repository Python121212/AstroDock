package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IronFloatTestShapeTest {
    private static final PhysicsAssemblerCavity.Cell AIR = new PhysicsAssemblerCavity.Cell(false, 0);
    private static final PhysicsAssemblerCavity.Cell IRON = new PhysicsAssemblerCavity.Cell(true, PhysicsAssemblerCavity.ALL_FACES);

    @Test
    void theDefaultHullIsSquareWithAFloorAndTwoWallLayers() {
        final List<IronFloatTestShape.Cell> blocks = IronFloatTestShape.blocks(IronFloatTestShape.Mode.HOLLOW);
        assertEquals(57, blocks.size());
        assertEquals(25, blocks.stream().filter(cell -> cell.y() == 0).count());
        assertEquals(32, blocks.stream().filter(cell -> cell.y() > 0).count());
        assertTrue(blocks.contains(new IronFloatTestShape.Cell(-2, 2, -1)));
        assertTrue(blocks.contains(new IronFloatTestShape.Cell(2, 2, 1)));
        assertFalse(blocks.contains(new IronFloatTestShape.Cell(0, 1, 0)));
        assertFalse(blocks.contains(new IronFloatTestShape.Cell(0, 2, 0)));
        assertEquals(75, IronFloatTestShape.footprint().size());
    }

    @Test
    void solidControlFillsExactlyTheSameFootprint() {
        final List<IronFloatTestShape.Cell> solid = IronFloatTestShape.blocks(IronFloatTestShape.Mode.SOLID);
        assertEquals(75, solid.size());
        assertEquals(new HashSet<>(IronFloatTestShape.footprint()), new HashSet<>(solid));
        assertTrue(solid.contains(new IronFloatTestShape.Cell(0, 1, 0)));
        assertTrue(solid.contains(new IronFloatTestShape.Cell(0, 2, 0)));
    }

    @Test
    void rotatingTheSquarePreservesEveryCellWithoutDuplicates() {
        final List<IronFloatTestShape.Cell> blocks = IronFloatTestShape.blocks(IronFloatTestShape.Mode.HOLLOW);
        final Set<IronFloatTestShape.Cell> rotated = new HashSet<>();
        for (final IronFloatTestShape.Cell cell : blocks) {
            final IronFloatTestShape.Cell turned = cell.rotate(true);
            assertEquals(cell.y(), turned.y());
            assertTrue(Math.abs(turned.x()) <= 2);
            assertTrue(Math.abs(turned.z()) <= 2);
            assertTrue(rotated.add(turned));
        }
        assertEquals(new HashSet<>(blocks), rotated);
    }

    @Test
    void hollowShapeHasEighteenDryCavityCellsButSolidHasNone() {
        final List<PhysicsAssemblerCavity.Cavity> hollow = cavities(IronFloatTestShape.Mode.HOLLOW);
        assertEquals(9, hollow.size());
        assertEquals(18, hollow.stream().mapToInt(cavity -> cavity.maxY() - cavity.minY() + 1).sum());
        assertTrue(hollow.stream().allMatch(cavity -> !cavity.sealed() && cavity.rimY() == 4));
        assertTrue(cavities(IronFloatTestShape.Mode.SOLID).isEmpty());
    }

    @Test
    void hollowIronHasLessMassThanSolidAndOnlyItsDryInteriorAddsDisplacement() {
        final int ironMass = 4;
        final int hollowMass = IronFloatTestShape.blocks(IronFloatTestShape.Mode.HOLLOW).size() * ironMass;
        final int solidMass = IronFloatTestShape.blocks(IronFloatTestShape.Mode.SOLID).size() * ironMass;
        assertEquals(228, hollowMass);
        assertEquals(300, solidMass);
        final int airVolume = cavities(IronFloatTestShape.Mode.HOLLOW).stream()
                .mapToInt(cavity -> cavity.maxY() - cavity.minY() + 1).sum();
        assertEquals(18, airVolume);
        assertEquals(75, IronFloatTestShape.blocks(IronFloatTestShape.Mode.HOLLOW).size() + airVolume);
        assertTrue(PhysicsAssemblerBuoyancyPhysics.force(airVolume, hollowMass, 11.0) > 0.0);
        assertTrue(PhysicsAssemblerBuoyancyPhysics.force(airVolume, hollowMass, 11.0) < hollowMass * 11.0);
    }

    private static List<PhysicsAssemblerCavity.Cavity> cavities(final IronFloatTestShape.Mode mode) {
        final int width = 7;
        final int height = 5;
        final int depth = 7;
        final PhysicsAssemblerCavity.Cell[] grid = new PhysicsAssemblerCavity.Cell[width * height * depth];
        Arrays.fill(grid, AIR);
        for (final IronFloatTestShape.Cell cell : IronFloatTestShape.blocks(mode)) {
            final int x = cell.x() + 3;
            final int y = cell.y() + 1;
            final int z = cell.z() + 3;
            grid[(y * depth + z) * width + x] = IRON;
        }
        return PhysicsAssemblerCavity.find(width, height, depth, grid);
    }
}
