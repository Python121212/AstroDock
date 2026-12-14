package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.astrodock.PhysicsAssemblerPlacement.Face;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class PhysicsAssemblerPlacementTest {
    @Test
    void directlyClickedWallFaceAlwaysWins() {
        for (final Face clicked : new Face[]{Face.NORTH, Face.EAST, Face.SOUTH, Face.WEST}) {
            final Face towardClicked = switch (clicked) {
                case NORTH -> Face.SOUTH;
                case EAST -> Face.WEST;
                case SOUTH -> Face.NORTH;
                case WEST -> Face.EAST;
                default -> throw new AssertionError(clicked);
            };
            assertEquals(towardClicked, facing(clicked, 0, 0, -1, towardClicked, Face.NORTH, Face.UP));
        }
    }

    @Test
    void floorAndCeilingCanAimAtAnyHorizontalNeighbor() {
        assertEquals(Face.NORTH, facing(Face.UP, 0, -0.1, -1, Face.DOWN, Face.NORTH));
        assertEquals(Face.EAST, facing(Face.UP, 1, 0, 0, Face.DOWN, Face.EAST));
        assertEquals(Face.SOUTH, facing(Face.DOWN, 0, 0.1, 1, Face.UP, Face.SOUTH));
        assertEquals(Face.WEST, facing(Face.DOWN, -1, 0, 0, Face.UP, Face.WEST));
    }

    @Test
    void mostAlignedNeighborWinsWhenThereAreSeveral() {
        assertEquals(Face.EAST, facing(Face.UP, 1, 0, -0.6, Face.DOWN, Face.NORTH, Face.EAST));
        assertEquals(Face.NORTH, facing(Face.UP, 0.6, 0, -1, Face.DOWN, Face.NORTH, Face.EAST));
        assertEquals(Face.SOUTH, facing(Face.DOWN, -0.6, 0, 1, Face.UP, Face.SOUTH, Face.WEST));
    }

    @Test
    void ignoresTargetsBehindThePlayerOrInvalidNeighbors() {
        assertEquals(Face.DOWN, facing(Face.UP, 0, 0, -1, Face.DOWN, Face.SOUTH));
        assertEquals(Face.UP, facing(Face.DOWN, 1, 0, 0, Face.UP, Face.WEST));
        assertEquals(Face.DOWN, facing(Face.UP, 0, 0, -1));
    }

    @Test
    void lookingSteeplyAtTheClickedFloorOrCeilingKeepsItsDirection() {
        assertEquals(Face.DOWN, facing(Face.UP, 0.1, -1, 0, Face.DOWN, Face.EAST, Face.UP));
        assertEquals(Face.UP, facing(Face.DOWN, 0.1, 1, 0, Face.UP, Face.EAST, Face.DOWN));
    }

    @Test
    void oppositeVerticalNeighborCanBeTheAimedTarget() {
        assertEquals(Face.UP, facing(Face.UP, 0, 1, 0, Face.DOWN, Face.UP));
        assertEquals(Face.DOWN, facing(Face.DOWN, 0, -1, 0, Face.UP, Face.DOWN));
        assertEquals(Face.UP, facing(Face.UP, 0, -0.1, 1, Face.DOWN, Face.UP));
        assertEquals(Face.DOWN, facing(Face.DOWN, 0, 0.1, 1, Face.UP, Face.DOWN));
    }

    @Test
    void invalidClickedWallCanFallBackToAnAimedNeighbor() {
        assertEquals(Face.NORTH, facing(Face.EAST, 0, 0, -1, Face.NORTH));
        assertEquals(Face.UP, facing(Face.EAST, 0, 1, 0, Face.UP));
        assertEquals(Face.WEST, facing(Face.EAST, 0, 0, -1));
    }

    @Test
    void missingOrInvalidLookKeepsTheClickedFace() {
        assertEquals(Face.DOWN, facing(Face.UP, 0, 0, 0, Face.NORTH));
        assertEquals(Face.UP, facing(Face.DOWN, Double.NaN, 0, 1, Face.SOUTH));
    }

    private static Face facing(final Face clicked, final double x, final double y, final double z,
                               final Face... targets) {
        final var valid = Arrays.asList(targets);
        return PhysicsAssemblerPlacement.facing(clicked, x, y, z, valid::contains);
    }
}
