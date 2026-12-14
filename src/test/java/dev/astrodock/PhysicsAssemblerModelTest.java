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
            assertEquals(0, ring.getAsJsonArray("from").get(2).getAsInt());
            assertEquals(1, ring.getAsJsonArray("to").get(2).getAsInt());
            assertEquals("#suction", ring.getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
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
                assertEquals(0, base.getAsJsonArray("from").get(1).getAsInt());
                assertEquals(3, base.getAsJsonArray("to").get(1).getAsInt());
                final JsonObject ring = elements.get(11).getAsJsonObject();
                assertEquals(direction.equals("down") ? 0 : 15, ring.getAsJsonArray("from").get(1).getAsInt());
                assertEquals(direction.equals("down") ? 1 : 16, ring.getAsJsonArray("to").get(1).getAsInt());
                assertEquals("#suction", ring.getAsJsonObject("faces").getAsJsonObject(direction).get("texture").getAsString());
                assertTrue(elements.get(12).getAsJsonObject().getAsJsonArray("from").get(1).getAsInt() >= 13);
            }
        }
    }

    private static JsonObject resource(final String path) {
        final InputStream stream = PhysicsAssemblerModelTest.class.getResourceAsStream("/assets/astrodock/" + path);
        assertNotNull(stream, path);
        return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
