package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class IronHandleResourcesTest {
    @Test
    void recipeUsesVanillaAndesiteWithOptionalCreateAlloy() {
        final JsonObject recipe = resource("data/astrodock/recipe/iron_handle.json");
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString());
        assertEquals("N", recipe.getAsJsonArray("pattern").get(0).getAsString());
        assertEquals("A", recipe.getAsJsonArray("pattern").get(1).getAsString());
        assertEquals("minecraft:iron_nugget", recipe.getAsJsonObject("key").getAsJsonObject("N").get("item").getAsString());
        assertEquals("astrodock:iron_handle_base", recipe.getAsJsonObject("key").getAsJsonObject("A").get("tag").getAsString());
        assertEquals("astrodock:iron_handle", recipe.getAsJsonObject("result").get("id").getAsString());
        final JsonArray values = resource("data/astrodock/tags/item/iron_handle_base.json").getAsJsonArray("values");
        assertEquals("minecraft:andesite", values.get(0).getAsString());
        assertEquals("create:andesite_alloy", values.get(1).getAsJsonObject().get("id").getAsString());
        assertFalse(values.get(1).getAsJsonObject().get("required").getAsBoolean());
    }

    @Test
    void lootTagsAndPhysicsPropertiesArePresent() {
        final JsonObject loot = resource("data/astrodock/loot_table/blocks/iron_handle.json");
        assertEquals("astrodock:iron_handle", loot.getAsJsonArray("pools").get(0).getAsJsonObject()
                .getAsJsonArray("entries").get(0).getAsJsonObject().get("name").getAsString());
        assertTrue(resource("data/minecraft/tags/block/mineable/pickaxe.json").getAsJsonArray("values").toString().contains("astrodock:iron_handle"));
        assertTrue(resource("data/minecraft/tags/block/needs_stone_tool.json").getAsJsonArray("values").toString().contains("astrodock:iron_handle"));
        final JsonObject physics = resource("data/astrodock/physics_block_properties/iron_handle.json");
        assertEquals("astrodock:iron_handle", physics.get("selector").getAsString());
        assertEquals(1.0, physics.getAsJsonObject("properties").get("sable:mass").getAsDouble());
        assertEquals(0.1875, physics.getAsJsonObject("properties").get("sable:volume").getAsDouble());
    }

    @Test
    void allTwelveFacingAndAxisModelsHaveAnOpenCenterAndTwoBolts() {
        final JsonObject variants = resource("assets/astrodock/blockstates/iron_handle.json").getAsJsonObject("variants");
        assertEquals(12, variants.size());
        for (final String facing : new String[]{"up", "down", "north", "south", "east", "west"}) {
            for (final boolean along : new boolean[]{false, true}) {
                final String key = "axis_along_first=" + along + ",facing=" + facing;
                final JsonObject variant = variants.getAsJsonObject(key);
                assertNotNull(variant, key);
                final String name = variant.get("model").getAsString().replace("astrodock:block/", "");
                final JsonObject model = resource("assets/astrodock/models/block/" + name + ".json");
                assertEquals("minecraft:block/block", model.get("parent").getAsString());
                final JsonArray elements = model.getAsJsonArray("elements");
                assertEquals(12, elements.size());
                int bolts = 0;
                for (int i = 0; i < elements.size(); i++) {
                    final JsonObject element = elements.get(i).getAsJsonObject();
                    for (final String face : element.getAsJsonObject("faces").keySet()) {
                        final JsonObject data = element.getAsJsonObject("faces").getAsJsonObject(face);
                        if (data.get("texture").getAsString().equals("#bolt")) {
                            bolts++;
                            assertEquals(facing, face, key);
                        }
                    }
                    for (int j = i + 1; j < elements.size(); j++) {
                        assertFalse(overlap(element, elements.get(j).getAsJsonObject()), key + ": " + i + "/" + j);
                    }
                }
                assertEquals(2, bolts, key);
                final JsonObject top = elements.get(7).getAsJsonObject();
                final String axis = facing.equals("up") || facing.equals("down") ? (along ? "x" : "z")
                        : facing.equals("north") || facing.equals("south") ? (along ? "x" : "y") : (along ? "y" : "z");
                final int index = axis.equals("x") ? 0 : axis.equals("y") ? 1 : 2;
                assertEquals(8.0, coord(top, "to", index) - coord(top, "from", index), key);
                assertTrue(model.getAsJsonObject("textures").has("particle"));
            }
        }
    }

    @Test
    void itemIsThreeDimensionalAndTexturesArePixelArt() throws Exception {
        final JsonObject item = resource("assets/astrodock/models/item/iron_handle.json");
        assertEquals("astrodock:block/iron_handle", item.get("parent").getAsString());
        assertTrue(item.getAsJsonObject("display").has("gui"));
        for (final String name : new String[]{"metal", "rail", "inner", "bolt"}) {
            try (InputStream stream = getClass().getResourceAsStream("/assets/astrodock/textures/block/iron_handle_" + name + ".png")) {
                assertNotNull(stream, name);
                final BufferedImage image = ImageIO.read(stream);
                assertEquals(16, image.getWidth());
                assertEquals(16, image.getHeight());
                assertEquals(255, image.getRGB(8, 8) >>> 24);
            }
        }
    }

    @Test
    void localizationAndClientPoseAreRegistered() {
        final JsonObject english = resource("assets/astrodock/lang/en_us.json");
        final JsonObject japanese = resource("assets/astrodock/lang/ja_jp.json");
        assertEquals(english.keySet(), japanese.keySet());
        assertEquals("Iron Handle", english.get("block.astrodock.iron_handle").getAsString());
        assertEquals("Iron Handle", japanese.get("item.astrodock.iron_handle").getAsString());
        for (final String suffix : new String[]{"hold", "move", "release"}) {
            assertTrue(english.get("tooltip.astrodock.iron_handle." + suffix).getAsString().length() > 10);
            assertTrue(japanese.get("tooltip.astrodock.iron_handle." + suffix).getAsString().length() > 10);
        }
        assertTrue(resource("astrodock.mixins.json").getAsJsonArray("client").toString().contains("IronHandlePoseMixin"));
    }

    private static boolean overlap(final JsonObject first, final JsonObject second) {
        for (int axis = 0; axis < 3; axis++) {
            if (Math.min(coord(first, "to", axis), coord(second, "to", axis))
                    <= Math.max(coord(first, "from", axis), coord(second, "from", axis))) {
                return false;
            }
        }
        return true;
    }

    private static double coord(final JsonObject element, final String key, final int axis) {
        return element.getAsJsonArray(key).get(axis).getAsDouble();
    }

    private static JsonObject resource(final String path) {
        final InputStream stream = IronHandleResourcesTest.class.getResourceAsStream("/" + path);
        assertNotNull(stream, path);
        return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
