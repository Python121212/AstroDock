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
    void theSmallHullIsSquareWithAFloorAndTwoWallLayers() {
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
    void largeIsTheDefaultButTheOriginalHullAndSolidControlRemainAvailable() {
        assertEquals(IronFloatTestShape.Mode.LARGE_HOLLOW, IronFloatTestShape.selection(false, false));
        assertEquals(IronFloatTestShape.Mode.HOLLOW, IronFloatTestShape.selection(true, false));
        assertEquals(IronFloatTestShape.Mode.SOLID, IronFloatTestShape.selection(false, true));
        assertEquals(IronFloatTestShape.Mode.SOLID, IronFloatTestShape.selection(true, true));
        assertEquals(57, IronFloatTestShape.blockCount(IronFloatTestShape.Mode.HOLLOW));
        assertEquals(75, IronFloatTestShape.blockCount(IronFloatTestShape.Mode.SOLID));
        assertEquals(18, IronFloatTestShape.airVolume(IronFloatTestShape.Mode.HOLLOW));
        assertEquals(0, IronFloatTestShape.airVolume(IronFloatTestShape.Mode.SOLID));
        assertTrue(IronFloatTestShape.equilibriumDraft(IronFloatTestShape.Mode.HOLLOW) > 3.0);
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

    @Test
    void largeHullHasAnIronFloorNineWallLayersAndNoRoof() {
        final IronFloatTestShape.Mode large = IronFloatTestShape.Mode.LARGE_HOLLOW;
        final List<IronFloatTestShape.Cell> blocks = IronFloatTestShape.blocks(large);
        assertEquals(35, large.width());
        assertEquals(35, large.depth());
        assertEquals(10, large.height());
        assertEquals(2449, blocks.size());
        assertEquals(2449, IronFloatTestShape.blockCount(large));
        assertEquals(1225, blocks.stream().filter(cell -> cell.y() == 0).count());
        assertEquals(1224, blocks.stream().filter(cell -> cell.y() > 0).count());
        assertEquals(12250, IronFloatTestShape.footprint(large).size());
        assertEquals(9801, IronFloatTestShape.airVolume(large));
        assertTrue(blocks.contains(new IronFloatTestShape.Cell(-17, 9, 17)));
        assertTrue(blocks.contains(new IronFloatTestShape.Cell(17, 9, -17)));
        assertFalse(blocks.contains(new IronFloatTestShape.Cell(0, 1, 0)));
        assertFalse(blocks.contains(new IronFloatTestShape.Cell(0, 9, 0)));
        assertEquals(blocks.size(), new HashSet<>(blocks).size());
    }

    @Test
    void largeHullHasAConnectedDryInteriorAcrossChunkBoundaries() {
        final List<IronFloatTestShape.Cell> blocks = IronFloatTestShape.blocks(IronFloatTestShape.Mode.LARGE_HOLLOW);
        assertEquals(Set.of(-1, 0, 1), new HashSet<>(blocks.stream().map(cell -> Math.floorDiv(cell.x() + 8, 16)).toList()));
        assertEquals(Set.of(-1, 0, 1), new HashSet<>(blocks.stream().map(cell -> Math.floorDiv(cell.z() + 8, 16)).toList()));
        final List<PhysicsAssemblerCavity.Cavity> cavities = cavities(IronFloatTestShape.Mode.LARGE_HOLLOW);
        assertEquals(1089, cavities.size());
        assertEquals(9801, cavities.stream().mapToInt(cavity -> cavity.maxY() - cavity.minY() + 1).sum());
        assertTrue(cavities.stream().allMatch(cavity -> !cavity.sealed() && cavity.rimY() == 11));
    }

    @Test
    void largeHullCanFloatWithVanillaIronMassAndStillHasFreeboard() {
        final IronFloatTestShape.Mode large = IronFloatTestShape.Mode.LARGE_HOLLOW;
        final double mass = IronFloatTestShape.blockCount(large) * 4.0;
        final double gravity = 11.0;
        final double draft = IronFloatTestShape.equilibriumDraft(large);
        assertEquals(9796.0, mass);
        assertEquals(8.37753, draft, 0.00001);
        assertTrue(draft > 8.0 && draft < 9.0);
        assertTrue(large.height() - draft > 1.5);
        assertEquals(8, large.initialDepth());
        assertEquals(10, large.minimumWaterDepth());
        assertEquals(0.0, PhysicsAssemblerBuoyancyPhysics.force(0.0, mass, gravity));
        final double submergedBlocks = 1225 + 136 * (draft - 1);
        final double submergedCavity = 1089 * (draft - 1);
        assertEquals(mass * gravity, 10.5 * submergedBlocks
                + PhysicsAssemblerBuoyancyPhysics.force(submergedCavity, mass, gravity), 0.01);
        assertTrue(10.5 * IronFloatTestShape.blockCount(large)
                + PhysicsAssemblerBuoyancyPhysics.force(IronFloatTestShape.airVolume(large), mass, gravity) > mass * gravity);
        assertFalse(IronFloatTestShape.Mode.HOLLOW.large());
        assertFalse(IronFloatTestShape.Mode.SOLID.large());
        assertTrue(large.large());
    }

    @Test
    void occlusionCoversTheFloorAndWallsAsWellAsTheInteriorButNotTheRoofOrExterior() {
        for (final IronFloatTestShape.Mode mode : new IronFloatTestShape.Mode[]{IronFloatTestShape.Mode.HOLLOW, IronFloatTestShape.Mode.LARGE_HOLLOW}) {
            int interior = 0;
            int shell = 0;
            int occluded = 0;
            for (final IronFloatTestShape.Cell cell : IronFloatTestShape.footprint(mode)) {
                final boolean in = IronFloatTestShape.isInterior(mode, cell.x(), cell.y(), cell.z());
                final boolean wall = IronFloatTestShape.isShell(mode, cell.x(), cell.y(), cell.z());
                assertFalse(in && wall);
                assertEquals(in || wall, IronFloatTestShape.isOcclusionCell(mode, cell.x(), cell.y(), cell.z()));
                if (in) interior++;
                if (wall) shell++;
                if (IronFloatTestShape.isOcclusionCell(mode, cell.x(), cell.y(), cell.z())) occluded++;
            }
            assertEquals(IronFloatTestShape.airVolume(mode), interior);
            assertEquals(IronFloatTestShape.blockCount(mode), shell);
            assertEquals(IronFloatTestShape.footprint(mode).size(), occluded);
            assertFalse(IronFloatTestShape.isInterior(mode, 0, 0, 0));
            assertTrue(IronFloatTestShape.isOcclusionCell(mode, 0, 0, 0));
            assertTrue(IronFloatTestShape.isOcclusionCell(mode, mode.width() / 2, 1, 0));
            assertFalse(IronFloatTestShape.isOcclusionCell(mode, 0, -1, 0));
            assertFalse(IronFloatTestShape.isOcclusionCell(mode, 0, mode.height(), 0));
            assertFalse(IronFloatTestShape.isInterior(mode, mode.width() / 2, 1, 0));
            assertFalse(IronFloatTestShape.isOcclusionCell(mode, mode.width() / 2 + 1, 1, 0));
        }
        assertFalse(IronFloatTestShape.isInterior(IronFloatTestShape.Mode.SOLID, 0, 1, 0));
        assertFalse(IronFloatTestShape.isOcclusionCell(IronFloatTestShape.Mode.SOLID, 0, 0, 0));
    }

    @Test
    void cameraFogIsSuppressedOnlyInsideTheDryHullAtBlockBoundaries() {
        for (final IronFloatTestShape.Mode mode : new IronFloatTestShape.Mode[]{IronFloatTestShape.Mode.HOLLOW, IronFloatTestShape.Mode.LARGE_HOLLOW}) {
            final int halfWidth = mode.width() / 2;
            final int halfDepth = mode.depth() / 2;
            assertTrue(IronFloatTestShape.cameraInterior(mode, 0.0, 1.0, 0.0));
            assertTrue(IronFloatTestShape.cameraInterior(mode, 0.0, 2.62, 0.0));
            assertTrue(IronFloatTestShape.cameraInterior(mode, -halfWidth + 1.0, 1.0, -halfDepth + 1.0));
            assertTrue(IronFloatTestShape.cameraInterior(mode, halfWidth - 0.001, mode.height() - 0.001, halfDepth - 0.001));
            assertFalse(IronFloatTestShape.cameraInterior(mode, 0.0, 0.999, 0.0));
            assertFalse(IronFloatTestShape.cameraInterior(mode, 0.0, mode.height(), 0.0));
            assertFalse(IronFloatTestShape.cameraInterior(mode, -halfWidth + 0.999, 1.0, 0.0));
            assertFalse(IronFloatTestShape.cameraInterior(mode, halfWidth, 1.0, 0.0));
            assertFalse(IronFloatTestShape.cameraInterior(mode, 0.0, 1.0, halfDepth));
        }
        assertFalse(IronFloatTestShape.cameraInterior(IronFloatTestShape.Mode.SOLID, 0.0, 1.0, 0.0));
    }

    @Test
    void wallFloorAndRimOpeningsSeedOnlyInsideTheHull() {
        for (final IronFloatTestShape.Mode mode : new IronFloatTestShape.Mode[]{IronFloatTestShape.Mode.HOLLOW, IronFloatTestShape.Mode.LARGE_HOLLOW}) {
            final int edge = mode.width() / 2;
            assertEquals(new IronFloatTestShape.Cell(edge - 1, 1, 0), IronFloatTestShape.inlet(mode, edge, 1, 0));
            assertEquals(new IronFloatTestShape.Cell(-edge + 1, 1, 0), IronFloatTestShape.inlet(mode, -edge, 1, 0));
            assertEquals(new IronFloatTestShape.Cell(0, 1, 0), IronFloatTestShape.inlet(mode, 0, 0, 0));
            assertEquals(new IronFloatTestShape.Cell(edge - 1, mode.height() - 1, edge - 1),
                    IronFloatTestShape.inlet(mode, edge, mode.height(), edge));
            for (final IronFloatTestShape.Cell cell : IronFloatTestShape.blocks(mode)) {
                final IronFloatTestShape.Cell inlet = IronFloatTestShape.inlet(mode, cell.x(), cell.y(), cell.z());
                assertTrue(IronFloatTestShape.isInterior(mode, inlet.x(), inlet.y(), inlet.z()));
            }
            assertEquals(null, IronFloatTestShape.inlet(mode, edge + 1, 1, 0));
        }
        assertEquals(null, IronFloatTestShape.inlet(IronFloatTestShape.Mode.SOLID, 0, 0, 0));
    }

    @Test
    void waterModeIdsAndFloodingDistinguishHolesFromRimOverflow() {
        assertEquals(IronFloatTestShape.Mode.HOLLOW, IronFloatTestShape.waterMode(IronFloatTestShape.waterModeId(IronFloatTestShape.Mode.HOLLOW)));
        assertEquals(IronFloatTestShape.Mode.LARGE_HOLLOW, IronFloatTestShape.waterMode(IronFloatTestShape.waterModeId(IronFloatTestShape.Mode.LARGE_HOLLOW)));
        assertEquals(-1, IronFloatTestShape.waterModeId(IronFloatTestShape.Mode.SOLID));
        assertEquals(null, IronFloatTestShape.waterMode(-1));
        assertFalse(IronFloatTestShape.flooded(false, false, false));
        assertTrue(IronFloatTestShape.flooded(true, false, false));
        assertTrue(IronFloatTestShape.flooded(false, true, false));
        assertTrue(IronFloatTestShape.flooded(false, false, true));
        assertFalse(IronFloatTestShape.connectedWater(false, false));
        assertTrue(IronFloatTestShape.connectedWater(true, false));
        assertTrue(IronFloatTestShape.connectedWater(false, true));
    }

    private static List<PhysicsAssemblerCavity.Cavity> cavities(final IronFloatTestShape.Mode mode) {
        final int width = mode.width() + 2;
        final int height = mode.height() + 2;
        final int depth = mode.depth() + 2;
        final PhysicsAssemblerCavity.Cell[] grid = new PhysicsAssemblerCavity.Cell[width * height * depth];
        Arrays.fill(grid, AIR);
        for (final IronFloatTestShape.Cell cell : IronFloatTestShape.blocks(mode)) {
            final int x = cell.x() + mode.width() / 2 + 1;
            final int y = cell.y() + 1;
            final int z = cell.z() + mode.depth() / 2 + 1;
            grid[(y * depth + z) * width + x] = IRON;
        }
        return PhysicsAssemblerCavity.find(width, height, depth, grid);
    }
}
