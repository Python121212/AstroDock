package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

class SuperGlueResourcesTest {
    @Test
    void recipeUsesTwoSlimeballsAndVanillaIronSubstitute() {
        final JsonObject recipe = resource("data/astrodock/recipe/super_glue.json");
        assertEquals("minecraft:crafting_shaped", recipe.get("type").getAsString());
        assertEquals("SI", recipe.getAsJsonArray("pattern").get(0).getAsString());
        assertEquals("NS", recipe.getAsJsonArray("pattern").get(1).getAsString());
        final JsonObject key = recipe.getAsJsonObject("key");
        assertEquals("minecraft:slime_ball", key.getAsJsonObject("S").get("item").getAsString());
        assertEquals("minecraft:iron_nugget", key.getAsJsonObject("N").get("item").getAsString());
        assertEquals("minecraft:iron_ingot", key.getAsJsonObject("I").get("item").getAsString());
        assertEquals("astrodock:super_glue", recipe.getAsJsonObject("result").get("id").getAsString());
    }

    @Test
    void itemModelTextureAndDurabilityEnchantmentsArePresent() throws Exception {
        final JsonObject model = resource("assets/astrodock/models/item/super_glue.json");
        assertEquals("minecraft:item/generated", model.get("parent").getAsString());
        assertEquals("astrodock:item/super_glue", model.getAsJsonObject("textures").get("layer0").getAsString());
        try (InputStream stream = getClass().getResourceAsStream("/assets/astrodock/textures/item/super_glue.png")) {
            assertNotNull(stream);
            final BufferedImage image = ImageIO.read(stream);
            assertEquals(16, image.getWidth());
            assertEquals(16, image.getHeight());
            assertTrue(image.getRGB(0, 0) >>> 24 == 0);
        }
        final JsonObject tag = resource("data/minecraft/tags/item/enchantable/durability.json");
        assertEquals("astrodock:super_glue", tag.getAsJsonArray("values").get(0).getAsString());
    }

    @Test
    void englishAndJapaneseExposeTheSameGlueMessages() {
        final JsonObject english = resource("assets/astrodock/lang/en_us.json");
        final JsonObject japanese = resource("assets/astrodock/lang/ja_jp.json");
        assertEquals("Super Glue", english.get("item.astrodock.super_glue").getAsString());
        assertEquals("超粘着剤", japanese.get("item.astrodock.super_glue").getAsString());
        for (final String key : english.keySet()) {
            if (key.startsWith("message.astrodock.super_glue.") || key.startsWith("tooltip.astrodock.super_glue.")) {
                assertTrue(japanese.has(key), key);
            }
        }
    }

    private static JsonObject resource(final String path) {
        final InputStream stream = SuperGlueResourcesTest.class.getResourceAsStream("/" + path);
        assertNotNull(stream, path);
        return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
