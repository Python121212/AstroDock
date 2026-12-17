package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PhysicsAssemblerCavityTest {
    private static final PhysicsAssemblerCavity.Cell AIR = new PhysicsAssemblerCavity.Cell(false, 0);
    private static final PhysicsAssemblerCavity.Cell SOLID = new PhysicsAssemblerCavity.Cell(true, PhysicsAssemblerCavity.ALL_FACES);
    private static final PhysicsAssemblerCavity.Cell FLUID = new PhysicsAssemblerCavity.Cell(true, 0);

    @Test
    void sealedAirIsCountedButTheOutsideIsNot() {
        final PhysicsAssemblerCavity.Cell[] grid = grid(5, 5, 5);
        shell(grid, 5, 5, 5, 1, 3, 1, 3, 1, 3);
        final List<PhysicsAssemblerCavity.Cavity> cavities = PhysicsAssemblerCavity.find(5, 5, 5, grid);
        assertEquals(1, volume(cavities));
        assertEquals(new PhysicsAssemblerCavity.Cavity(2, 2, 2, 2, true, -1), cavities.getFirst());
    }

    @Test
    void largerSealedCavitiesDisplaceMoreAir() {
        final PhysicsAssemblerCavity.Cell[] grid = grid(7, 7, 7);
        shell(grid, 7, 7, 7, 1, 5, 1, 5, 1, 5);
        assertEquals(27, volume(PhysicsAssemblerCavity.find(7, 7, 7, grid)));
    }

    @Test
    void openHullWithAFloorAndWallsIsCountedUpToTheRim() {
        final PhysicsAssemblerCavity.Cell[] grid = hull(false, false);
        final List<PhysicsAssemblerCavity.Cavity> cavities = PhysicsAssemblerCavity.find(5, 4, 5, grid);
        assertEquals(18, volume(cavities));
        assertEquals(9, cavities.size());
        for (final PhysicsAssemblerCavity.Cavity cavity : cavities) {
            assertFalse(cavity.sealed());
            assertEquals(1, cavity.minY());
            assertEquals(2, cavity.maxY());
            assertEquals(3, cavity.rimY());
        }
    }

    @Test
    void aSideHoleOrFloorHoleFloodsAnOpenHull() {
        assertTrue(PhysicsAssemblerCavity.find(5, 4, 5, hull(true, false)).isEmpty());
        assertTrue(PhysicsAssemblerCavity.find(5, 4, 5, hull(false, true)).isEmpty());
    }

    @Test
    void paddingDoesNotFloodAnOpenHullFromAbove() {
        final PhysicsAssemblerCavity.Cell[] grid = grid(7, 6, 7);
        for (int x = 1; x <= 5; x++) {
            for (int z = 1; z <= 5; z++) set(grid, 7, 7, x, 1, z, SOLID);
        }
        for (int y = 2; y <= 3; y++) {
            for (int x = 1; x <= 5; x++) {
                for (int z = 1; z <= 5; z++) {
                    if (x == 1 || x == 5 || z == 1 || z == 5) set(grid, 7, 7, x, y, z, SOLID);
                }
            }
        }
        final List<PhysicsAssemblerCavity.Cavity> cavities = PhysicsAssemblerCavity.find(7, 6, 7, grid);
        assertEquals(18, volume(cavities));
        assertTrue(cavities.stream().allMatch(cavity -> !cavity.sealed() && cavity.rimY() == 4));
    }

    @Test
    void aRingWithoutAFloorIsNotAHull() {
        final PhysicsAssemblerCavity.Cell[] grid = grid(5, 4, 5);
        for (int y = 1; y <= 2; y++) {
            for (int x = 0; x < 5; x++) {
                for (int z = 0; z < 5; z++) {
                    if (x == 0 || x == 4 || z == 0 || z == 4) set(grid, 5, 5, x, y, z, SOLID);
                }
            }
        }
        assertTrue(PhysicsAssemblerCavity.find(5, 4, 5, grid).isEmpty());
    }

    @Test
    void fluidInsideASealedShellIsNotDryAir() {
        final PhysicsAssemblerCavity.Cell[] grid = grid(5, 5, 5);
        shell(grid, 5, 5, 5, 1, 3, 1, 3, 1, 3);
        set(grid, 5, 5, 2, 2, 2, FLUID);
        assertTrue(PhysicsAssemblerCavity.find(5, 5, 5, grid).isEmpty());
    }

    @Test
    void partialFacesDoNotSealAWallButCanFormAFloorInsideFullWalls() {
        final PhysicsAssemblerCavity.Cell[] grid = hull(false, false);
        final PhysicsAssemblerCavity.Cell bottomSlab = new PhysicsAssemblerCavity.Cell(true, PhysicsAssemblerCavity.DOWN);
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) set(grid, 5, 5, x, 0, z, bottomSlab);
        }
        assertEquals(18, volume(PhysicsAssemblerCavity.find(5, 4, 5, grid)));

        final PhysicsAssemblerCavity.Cell[] leaky = hull(false, false);
        set(leaky, 5, 5, 0, 1, 2, bottomSlab);
        assertTrue(PhysicsAssemblerCavity.find(5, 4, 5, leaky).isEmpty());
    }

    @Test
    void faceCoverageRecognizesFullSlabsAndOpenShapes() {
        final PhysicsAssemblerCavity.FaceCoverage full = new PhysicsAssemblerCavity.FaceCoverage();
        full.addBox(0, 0, 0, 1, 1, 1);
        assertEquals(PhysicsAssemblerCavity.ALL_FACES, full.faces());

        final PhysicsAssemblerCavity.FaceCoverage bottom = new PhysicsAssemblerCavity.FaceCoverage();
        bottom.addBox(0, 0, 0, 1, 0.5, 1);
        assertEquals(PhysicsAssemblerCavity.DOWN, bottom.faces());

        final PhysicsAssemblerCavity.FaceCoverage top = new PhysicsAssemblerCavity.FaceCoverage();
        top.addBox(0, 0.5, 0, 1, 1, 1);
        assertEquals(PhysicsAssemblerCavity.UP, top.faces());

        final PhysicsAssemblerCavity.FaceCoverage pane = new PhysicsAssemblerCavity.FaceCoverage();
        pane.addBox(0, 0, 0.4375, 1, 1, 0.5625);
        assertEquals(0, pane.faces());

        final PhysicsAssemblerCavity.FaceCoverage union = new PhysicsAssemblerCavity.FaceCoverage();
        union.addBox(0, 0, 0, 0.5, 1, 1);
        union.addBox(0.5, 0, 0, 1, 1, 1);
        assertEquals(PhysicsAssemblerCavity.ALL_FACES, union.faces());

        final PhysicsAssemblerCavity.FaceCoverage gap = new PhysicsAssemblerCavity.FaceCoverage();
        gap.addBox(0, 0, 0, 0.499, 1, 1);
        gap.addBox(0.501, 0, 0, 1, 1, 1);
        assertEquals(PhysicsAssemblerCavity.WEST | PhysicsAssemblerCavity.EAST, gap.faces());
    }

    private static PhysicsAssemblerCavity.Cell[] hull(final boolean sideHole, final boolean floorHole) {
        final PhysicsAssemblerCavity.Cell[] grid = grid(5, 4, 5);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) set(grid, 5, 5, x, 0, z, SOLID);
        }
        for (int y = 1; y <= 2; y++) {
            for (int x = 0; x < 5; x++) {
                for (int z = 0; z < 5; z++) {
                    if (x == 0 || x == 4 || z == 0 || z == 4) set(grid, 5, 5, x, y, z, SOLID);
                }
            }
        }
        if (sideHole) set(grid, 5, 5, 0, 1, 2, AIR);
        if (floorHole) set(grid, 5, 5, 2, 0, 2, AIR);
        return grid;
    }

    private static void shell(final PhysicsAssemblerCavity.Cell[] grid, final int width, final int height, final int depth,
                              final int minX, final int maxX, final int minY, final int maxY, final int minZ, final int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (x == minX || x == maxX || y == minY || y == maxY || z == minZ || z == maxZ) {
                        set(grid, width, depth, x, y, z, SOLID);
                    }
                }
            }
        }
    }

    private static PhysicsAssemblerCavity.Cell[] grid(final int width, final int height, final int depth) {
        final PhysicsAssemblerCavity.Cell[] grid = new PhysicsAssemblerCavity.Cell[width * height * depth];
        Arrays.fill(grid, AIR);
        return grid;
    }

    private static void set(final PhysicsAssemblerCavity.Cell[] grid, final int width, final int depth,
                             final int x, final int y, final int z, final PhysicsAssemblerCavity.Cell cell) {
        grid[(y * depth + z) * width + x] = cell;
    }

    private static int volume(final List<PhysicsAssemblerCavity.Cavity> cavities) {
        return cavities.stream().mapToInt(cavity -> cavity.maxY() - cavity.minY() + 1).sum();
    }
}
