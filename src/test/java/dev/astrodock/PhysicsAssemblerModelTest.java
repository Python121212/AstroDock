package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class PhysicsAssemblerModelTest {
    @Test
    void everyFacingAndOrientationHasAnUprightVariant() {
        final JsonObject variants = resource("blockstates/physics_assembler.json").getAsJsonObject("variants");
        assertEquals(48, variants.size());
        for (final boolean active : new boolean[]{false, true}) {
            for (final String facing : new String[]{"north", "east", "south", "west", "up", "down"}) {
                for (final String orientation : new String[]{"north", "east", "south", "west"}) {
                    final String key = "active=" + active + ",facing=" + facing + ",orientation=" + orientation;
                    final JsonObject variant = variants.getAsJsonObject(key);
                    assertNotNull(variant, key);
                    assertFalse(variant.has("x"), key);
                    final String suffix = active ? "_active" : "";
                    final String model = facing.equals("up") || facing.equals("down")
                            ? "physics_assembler_" + facing + suffix : "physics_assembler" + suffix;
                    assertEquals("astrodock:block/" + model, variant.get("model").getAsString(), key);
                    final String yaw = facing.equals("up") || facing.equals("down") ? orientation : facing;
                    final int expected = switch (yaw) {
                        case "east" -> 90;
                        case "south" -> 180;
                        case "west" -> 270;
                        default -> 0;
                    };
                    assertEquals(expected, variant.has("y") ? variant.get("y").getAsInt() : 0, key);
                }
            }
        }
    }

    @Test
    void horizontalSuctionFacesNorthWhileThePanelFacesSouth() {
        for (final String suffix : new String[]{"", "_active"}) {
            final JsonObject model = resource("models/block/physics_assembler" + suffix + ".json");
            final JsonArray elements = model.getAsJsonArray("elements");
            final JsonObject ring = elements.get(11).getAsJsonObject();
            assertEquals(0.25, ring.getAsJsonArray("from").get(2).getAsDouble());
            assertEquals(1.25, ring.getAsJsonArray("to").get(2).getAsDouble());
            assertEquals("#suction", ring.getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
            assertEquals("#metal", ring.getAsJsonObject("faces").getAsJsonObject("east").get("texture").getAsString());
            final JsonObject panel = elements.get(9).getAsJsonObject();
            assertEquals(13, panel.getAsJsonArray("from").get(2).getAsInt());
            assertEquals("#panel", panel.getAsJsonObject("faces").getAsJsonObject("south").get("texture").getAsString());
        }
    }

    @Test
    void verticalModelsMoveOnlyTheSuctionCupAndKeepTheBaseUpright() {
        for (final String suffix : new String[]{"", "_active"}) {
            for (final String direction : new String[]{"up", "down"}) {
                final JsonObject model = resource("models/block/physics_assembler_" + direction + suffix + ".json");
                final JsonArray elements = model.getAsJsonArray("elements");
                final JsonObject base = elements.get(0).getAsJsonObject();
                assertEquals(0.25, base.getAsJsonArray("from").get(1).getAsDouble());
                assertEquals(3, base.getAsJsonArray("to").get(1).getAsInt());
                final JsonObject ring = elements.get(11).getAsJsonObject();
                assertEquals(direction.equals("down") ? 0.25 : 14.75, ring.getAsJsonArray("from").get(1).getAsDouble());
                assertEquals(direction.equals("down") ? 1.25 : 15.75, ring.getAsJsonArray("to").get(1).getAsDouble());
                assertEquals("#suction", ring.getAsJsonObject("faces").getAsJsonObject(direction).get("texture").getAsString());
                assertEquals("#metal", ring.getAsJsonObject("faces").getAsJsonObject("east").get("texture").getAsString());
                assertTrue(elements.get(12).getAsJsonObject().getAsJsonArray("from").get(1).getAsInt() >= 13);
            }
        }
    }

    @Test
    void suctionTextureIsOnlyOnTheOutwardFace() {
        for (final String suffix : new String[]{"", "_active"}) {
            for (final String direction : new String[]{"north", "up", "down"}) {
                final String model = direction.equals("north") ? "physics_assembler" : "physics_assembler_" + direction;
                final JsonArray elements = resource("models/block/" + model + suffix + ".json").getAsJsonArray("elements");
                final JsonObject faces = elements.get(11).getAsJsonObject().getAsJsonObject("faces");
                for (final String face : new String[]{"north", "east", "south", "west", "up", "down"}) {
                    if (faces.has(face)) {
                        final String texture = faces.getAsJsonObject(face).get("texture").getAsString();
                        assertEquals(face.equals(direction) ? "#suction" : "#metal", texture, model + suffix + ":" + face);
                    }
                }
            }
        }
    }

    @Test
    void modelElementsDoNotOverlapOrRenderDuplicateCoplanarFaces() {
        for (final String name : new String[]{"physics_assembler", "physics_assembler_active", "physics_assembler_up",
                "physics_assembler_up_active", "physics_assembler_down", "physics_assembler_down_active"}) {
            final JsonArray elements = resource("models/block/" + name + ".json").getAsJsonArray("elements");
            for (int i = 0; i < elements.size(); i++) {
                final JsonObject first = elements.get(i).getAsJsonObject();
                for (int j = i + 1; j < elements.size(); j++) {
                    final JsonObject second = elements.get(j).getAsJsonObject();
                    assertFalse(volumeOverlap(first, second), name + ": volume " + i + "/" + j);
                    assertFalse(coplanarOverlap(first, second), name + ": face " + i + "/" + j);
                }
            }
        }
    }

    private static boolean volumeOverlap(final JsonObject first, final JsonObject second) {
        for (int axis = 0; axis < 3; axis++) {
            if (Math.min(coord(first, "to", axis), coord(second, "to", axis))
                    <= Math.max(coord(first, "from", axis), coord(second, "from", axis))) {
                return false;
            }
        }
        return true;
    }

    private static boolean coplanarOverlap(final JsonObject first, final JsonObject second) {
        final JsonObject firstFaces = first.getAsJsonObject("faces");
        final JsonObject secondFaces = second.getAsJsonObject("faces");
        for (final String face : new String[]{"north", "east", "south", "west", "up", "down"}) {
            if (!firstFaces.has(face)) {
                continue;
            }
            final int axis = switch (face) { case "east", "west" -> 0; case "up", "down" -> 1; default -> 2; };
            final boolean high = face.equals("east") || face.equals("south") || face.equals("up");
            final double plane = coord(first, high ? "to" : "from", axis);
            for (final String other : new String[]{"north", "east", "south", "west", "up", "down"}) {
                if (!secondFaces.has(other)) {
                    continue;
                }
                final int otherAxis = switch (other) { case "east", "west" -> 0; case "up", "down" -> 1; default -> 2; };
                if (axis != otherAxis) {
                    continue;
                }
                final boolean otherHigh = other.equals("east") || other.equals("south") || other.equals("up");
                if (plane != coord(second, otherHigh ? "to" : "from", otherAxis)) {
                    continue;
                }
                boolean overlap = true;
                for (int a = 0; a < 3; a++) {
                    if (a != axis && Math.min(coord(first, "to", a), coord(second, "to", a))
                            <= Math.max(coord(first, "from", a), coord(second, "from", a))) {
                        overlap = false;
                    }
                }
                if (overlap) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double coord(final JsonObject element, final String key, final int axis) {
        return element.getAsJsonArray(key).get(axis).getAsDouble();
    }

    private static JsonObject resource(final String path) {
        final InputStream stream = PhysicsAssemblerModelTest.class.getResourceAsStream("/assets/astrodock/" + path);
        assertNotNull(stream, path);
        return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
