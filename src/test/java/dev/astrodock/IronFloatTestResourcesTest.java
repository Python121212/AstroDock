package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class IronFloatTestResourcesTest {
    @Test
    void recipeProducesTheReusableItemFromIronAndRedstone() {
        final JsonObject recipe = resource("data/astrodock/recipe/iron_float_test.json");
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString());
        assertEquals("IR", recipe.getAsJsonArray("pattern").get(0).getAsString());
        assertEquals("minecraft:iron_block", recipe.getAsJsonObject("key").getAsJsonObject("I").get("item").getAsString());
        assertEquals("minecraft:redstone", recipe.getAsJsonObject("key").getAsJsonObject("R").get("item").getAsString());
        assertEquals("astrodock:iron_float_test", recipe.getAsJsonObject("result").get("id").getAsString());
    }

    @Test
    void blockUsesVanillaIronAppearanceAndMassButHasNoLoot() {
        final JsonObject state = resource("assets/astrodock/blockstates/iron_float_test_block.json");
        assertEquals("astrodock:block/iron_float_test_block", state.getAsJsonObject("variants").getAsJsonObject("").get("model").getAsString());
        assertEquals("minecraft:block/iron_block", resource("assets/astrodock/models/block/iron_float_test_block.json").get("parent").getAsString());
        final JsonObject physics = resource("data/astrodock/physics_block_properties/iron_float_test_block.json");
        assertEquals("astrodock:iron_float_test_block", physics.get("selector").getAsString());
        assertEquals(4.0, physics.getAsJsonObject("properties").get("sable:mass").getAsDouble());
        assertEquals(1.0, physics.getAsJsonObject("properties").get("sable:volume").getAsDouble());
        assertEquals(0, resource("data/astrodock/loot_table/blocks/iron_float_test_block.json").getAsJsonArray("pools").size());
        assertTrue(resource("data/minecraft/tags/block/mineable/pickaxe.json").getAsJsonArray("values").toString().contains("astrodock:iron_float_test_block"));
        assertTrue(resource("data/minecraft/tags/block/needs_stone_tool.json").getAsJsonArray("values").toString().contains("astrodock:iron_float_test_block"));
    }

    @Test
    void itemIconIsTransparentAndEnglishJapaneseKeysMatch() throws Exception {
        final JsonObject model = resource("assets/astrodock/models/item/iron_float_test.json");
        assertEquals("minecraft:item/generated", model.get("parent").getAsString());
        assertEquals("astrodock:item/iron_float_test", model.getAsJsonObject("textures").get("layer0").getAsString());
        try (InputStream stream = getClass().getResourceAsStream("/assets/astrodock/textures/item/iron_float_test.png")) {
            assertNotNull(stream);
            final BufferedImage image = ImageIO.read(stream);
            assertEquals(16, image.getWidth());
            assertEquals(16, image.getHeight());
            assertEquals(0, image.getRGB(0, 0) >>> 24);
            assertTrue(image.getRGB(8, 8) >>> 24 > 0);
        }
        final JsonObject english = resource("assets/astrodock/lang/en_us.json");
        final JsonObject japanese = resource("assets/astrodock/lang/ja_jp.json");
        assertEquals(english.keySet(), japanese.keySet());
        assertEquals("Iron Buoyancy Test", english.get("item.astrodock.iron_float_test").getAsString());
        assertEquals("鉄の浮力テスト", japanese.get("item.astrodock.iron_float_test").getAsString());
        assertTrue(english.get("tooltip.astrodock.iron_float_test.use").getAsString().contains("35×35×10"));
        assertTrue(japanese.get("tooltip.astrodock.iron_float_test.small").getAsString().contains("5×5×3"));
        assertTrue(english.get("tooltip.astrodock.iron_float_test.water").getAsString().contains("holes"));
        assertTrue(japanese.get("tooltip.astrodock.iron_float_test.water").getAsString().contains("穴"));
        assertTrue(english.has("message.astrodock.iron_float_test.shallow"));
        assertTrue(japanese.has("message.astrodock.iron_float_test.spawned_large"));
        for (final String key : english.keySet()) {
            if (key.contains("iron_float_test")) {
                assertTrue(japanese.has(key), key);
                assertFalse(japanese.get(key).getAsString().isBlank(), key);
            }
        }
    }

    @Test
    void clientMixinForSableWaterFogIsRegistered() throws Exception {
        final JsonObject mixins = resource("astrodock.mixins.json");
        assertEquals("dev.astrodock.mixin", mixins.get("package").getAsString());
        assertTrue(mixins.get("required").getAsBoolean());
        assertEquals("JAVA_21", mixins.get("compatibilityLevel").getAsString());
        assertEquals("CameraWaterFogMixin", mixins.getAsJsonArray("client").get(0).getAsString());
        assertEquals(1, mixins.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        try (InputStream stream = getClass().getResourceAsStream("/META-INF/neoforge.mods.toml")) {
            assertNotNull(stream);
            final String metadata = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(metadata.contains("[[mixins]]"));
            assertTrue(metadata.contains("config=\"astrodock.mixins.json\""));
        }
    }

    private static JsonObject resource(final String path) {
        final InputStream stream = IronFloatTestResourcesTest.class.getResourceAsStream("/" + path);
        assertNotNull(stream, path);
        return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
