package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SuperGlueRegionsTest {
    @Test
    void selectionUsesStrict24MetresAnd3150InclusiveCells() {
        assertEquals(SuperGlueRegions.Status.VALID, SuperGlueRegions.status(p(0, 0, 0), p(23, 0, 0)));
        assertEquals(SuperGlueRegions.Status.TOO_FAR, SuperGlueRegions.status(p(0, 0, 0), p(24, 0, 0)));
        assertEquals(SuperGlueRegions.Status.VALID, SuperGlueRegions.status(p(0, 0, 0), p(14, 13, 14)));
        assertEquals(3150, box(p(0, 0, 0), p(14, 13, 14)).volume());
        assertEquals(SuperGlueRegions.Status.TOO_LARGE, SuperGlueRegions.status(p(0, 0, 0), p(14, 14, 14)));
        assertEquals(SuperGlueRegions.Status.VALID, SuperGlueRegions.status(p(10, 0, 0), p(10, 0, 0)));
    }

    @Test
    void overlappingAreasMergeAndKeepTheirShape() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        assertTrue(regions.add(box(p(0, 0, 0), p(2, 0, 0))));
        assertTrue(regions.add(box(p(2, 0, 0), p(2, 2, 0))));
        assertEquals(2, regions.boxes().size());
        assertTrue(regions.contains(p(2, 2, 0)));
        assertFalse(regions.contains(p(0, 2, 0)));
        assertTrue(regions.removeAt(p(2, 1, 0)));
        assertTrue(regions.isEmpty());
    }

    @Test
    void duplicateOrContainedAreaDoesNotConsumeAnotherApplication() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        assertTrue(regions.add(box(p(0, 0, 0), p(3, 3, 3))));
        assertFalse(regions.add(box(p(1, 1, 1), p(2, 2, 2))));
        assertFalse(regions.add(box(p(0, 0, 0), p(3, 3, 3))));
        assertEquals(1, regions.boxes().size());
    }

    @Test
    void adjacentButNonOverlappingAreasRemainIndependent() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        regions.add(box(p(0, 0, 0), p(1, 0, 0)));
        regions.add(box(p(2, 0, 0), p(3, 0, 0)));
        assertTrue(regions.removeAt(p(0, 0, 0)));
        assertTrue(regions.contains(p(3, 0, 0)));
    }

    @Test
    void ungluedTargetRemainsSingleAndOnlyConnectedGluedBlocksAreGathered() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        final Set<SuperGlueRegions.Point> solid = Set.of(p(0, 0, 0), p(1, 0, 0), p(2, 0, 0), p(5, 0, 0));
        assertEquals(List.of(p(0, 0, 0)), regions.gather(p(0, 0, 0), solid::contains, 20).blocks());
        regions.add(box(p(0, 0, 0), p(2, 0, 0)));
        regions.add(box(p(5, 0, 0), p(5, 0, 0)));
        assertEquals(List.of(p(0, 0, 0), p(1, 0, 0), p(2, 0, 0)),
                regions.gather(p(0, 0, 0), solid::contains, 20).blocks());
        assertEquals(List.of(p(5, 0, 0)), regions.gather(p(5, 0, 0), solid::contains, 20).blocks());
    }

    @Test
    void disconnectedBlocksInsideTheSameBoxAreNotGathered() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        regions.add(box(p(0, 0, 0), p(4, 0, 0)));
        final Set<SuperGlueRegions.Point> solid = Set.of(p(0, 0, 0), p(1, 0, 0), p(4, 0, 0));
        assertEquals(List.of(p(0, 0, 0), p(1, 0, 0)), regions.gather(p(0, 0, 0), solid::contains, 20).blocks());
    }

    @Test
    void edgeContactMatchesSableButCornerOnlyContactDoesNot() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        regions.add(box(p(0, 0, 0), p(2, 2, 2)));
        final Set<SuperGlueRegions.Point> solid = Set.of(p(0, 0, 0), p(1, 1, 0), p(2, 2, 1));
        assertEquals(2, regions.gather(p(0, 0, 0), solid::contains, 20).blocks().size());
    }

    @Test
    void transferDoesNotMutateUntilCommittedAndClipsPartialGroups() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        final SuperGlueRegions.Box original = box(p(0, 0, 0), p(4, 0, 0));
        regions.add(original);
        final Set<SuperGlueRegions.Point> solid = Set.of(p(0, 0, 0), p(1, 0, 0), p(3, 0, 0), p(4, 0, 0));
        final SuperGlueRegions.Transfer transfer = regions.plan(List.of(p(0, 0, 0), p(1, 0, 0)), solid::contains);
        assertEquals(List.of(original), regions.boxes());
        assertEquals(List.of(box(p(3, 0, 0), p(4, 0, 0))), transfer.remaining());
        assertEquals(List.of(box(p(0, 0, 0), p(1, 0, 0))), transfer.moved());
        regions.apply(transfer);
        assertEquals(List.of(box(p(3, 0, 0), p(4, 0, 0))), regions.boxes());
        final SuperGlueRegions destination = new SuperGlueRegions();
        assertTrue(destination.importBoxes(transfer.moved(), point -> p(point.x() + 10, point.y(), point.z())));
        assertTrue(destination.contains(p(11, 0, 0)));
        assertFalse(destination.contains(p(12, 0, 0)));
    }

    @Test
    void completeTransferPreservesOriginalAirAndOutlineShape() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        final SuperGlueRegions.Box original = box(p(0, 0, 0), p(4, 2, 0));
        regions.add(original);
        final Set<SuperGlueRegions.Point> solid = Set.of(p(0, 0, 0), p(4, 2, 0));
        final SuperGlueRegions.Transfer transfer = regions.plan(solid, solid::contains);
        assertEquals(List.of(original), transfer.moved());
        assertTrue(transfer.remaining().isEmpty());
        regions.apply(transfer);
        assertTrue(regions.isEmpty());
    }

    @Test
    void gatheringStopsAtTheAssemblerRestoreLimit() {
        final SuperGlueRegions regions = new SuperGlueRegions();
        regions.add(box(p(0, 0, 0), p(2, 0, 0)));
        assertTrue(regions.gather(p(0, 0, 0), point -> true, 2).tooLarge());
        assertFalse(regions.gather(p(0, 0, 0), point -> true, 3).tooLarge());
    }

    private static SuperGlueRegions.Point p(final int x, final int y, final int z) {
        return new SuperGlueRegions.Point(x, y, z);
    }

    private static SuperGlueRegions.Box box(final SuperGlueRegions.Point first, final SuperGlueRegions.Point second) {
        return SuperGlueRegions.Box.between(first, second);
    }
}
