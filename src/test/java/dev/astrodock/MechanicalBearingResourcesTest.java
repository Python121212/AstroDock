package dev.astrodock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class MechanicalBearingResourcesTest {
    private static final String BLOCK = "astrodock:mechanical_bearing";

    @Test
    void recipeCraftsTheBearing() throws Exception {
        final String recipe = read("data/astrodock/recipe/mechanical_bearing.json");
        assertTrue(recipe.contains("minecraft:oak_slab"), recipe);
        assertTrue(recipe.contains("minecraft:redstone"), recipe);
        assertTrue(recipe.contains("minecraft:iron_ingot"), recipe);
        assertTrue(recipe.contains("\"id\": \"" + BLOCK + "\""), recipe);
        assertTrue(recipe.contains("\"category\": \"redstone\""), recipe);
    }

    @Test
    void assetsDescribeEveryPlacement() throws Exception {
        final String blockstate = read("assets/astrodock/blockstates/mechanical_bearing.json");
        for (final String direction : new String[] {"up", "down", "north", "south", "east", "west"}) {
            assertTrue(blockstate.contains("facing=" + direction), direction);
        }
        assertTrue(read("assets/astrodock/models/block/mechanical_bearing.json")
                .contains("astrodock:block/assembler_metal"), "block model uses the metal texture");
        assertTrue(read("assets/astrodock/models/item/mechanical_bearing.json")
                .contains("astrodock:block/mechanical_bearing"), "item model parents the block model");
        assertTrue(read("data/astrodock/loot_table/blocks/mechanical_bearing.json").contains(BLOCK), "loot drops it");
    }

    @Test
    void pickaxeAndStoneTierTagsIncludeTheBearing() throws Exception {
        assertTrue(read("data/minecraft/tags/block/mineable/pickaxe.json").contains(BLOCK), "pickaxe tag");
        assertTrue(read("data/minecraft/tags/block/needs_stone_tool.json").contains(BLOCK), "stone tier tag");
    }

    @Test
    void languagesNameTheBearing() throws Exception {
        for (final String language : new String[] {"en_us", "ja_jp"}) {
            final String lang = read("assets/astrodock/lang/" + language + ".json");
            assertTrue(lang.contains("\"block.astrodock.mechanical_bearing\""), language);
            assertTrue(lang.contains("\"item.astrodock.mechanical_bearing\""), language);
            assertTrue(lang.contains("tooltip.astrodock.mechanical_bearing.power"), language);
            assertTrue(lang.contains("tooltip.astrodock.mechanical_bearing.physical"), language);
        }
    }

    @Test
    void readmeDocumentsTheBearing() throws Exception {
        final String readme = Files.readString(Path.of("README.md"), StandardCharsets.UTF_8);
        assertTrue(readme.contains("## Mechanical Bearing"), "README has a bearing section");
        assertTrue(readme.contains("レッドストーン"), "README documents redstone power");
        assertTrue(readme.contains("astrodock-1.12.3.jar"), "README names the current build output");
    }

    @Test
    void blockstateRotationsMatchTheModelDefault() throws Exception {
        // The model faces south; every other direction is expressed with the equivalent left-hand rotation.
        final String blockstate = read("assets/astrodock/blockstates/mechanical_bearing.json");
        assertTrue(blockstate.contains("\"facing=south\""), "south is a variant");
        assertTrue(blockstate.contains("\"facing=north\"") && blockstate.contains("\"y\": 180"), "north = y180");
        assertTrue(blockstate.contains("\"facing=east\"") && blockstate.contains("\"y\": 270"), "east = y270");
        assertTrue(blockstate.contains("\"facing=west\"") && blockstate.contains("\"y\": 90"), "west = y90");
        assertTrue(blockstate.contains("\"facing=up\"") && blockstate.contains("\"x\": 90"), "up = x90");
        assertTrue(blockstate.contains("\"facing=down\"") && blockstate.contains("\"x\": 270"), "down = x270");
        assertTrue(blockstate.split("\"y\": 180").length == 2, "north is the only y180 variant");
        assertTrue(blockstate.split("\"y\": 270").length == 2, "east is the only y270 variant");
        assertTrue(blockstate.split("\"y\": 90").length == 2, "west is the only y90 variant");
        assertTrue(blockstate.split("\"x\": 90").length == 2, "up is the only x90 variant");
        assertTrue(blockstate.split("\"x\": 270").length == 2, "down is the only x270 variant");
    }

    @Test
    void resultIdMatchesTheRegisteredBlock() throws Exception {
        final String recipe = read("data/astrodock/recipe/mechanical_bearing.json");
        assertEquals(1, recipe.split("\"id\": \"" + BLOCK + "\"", -1).length - 1, "recipe names the bearing once");
    }

    private static String read(final String classpath) throws Exception {
        try (InputStream stream = MechanicalBearingResourcesTest.class.getResourceAsStream("/" + classpath)) {
            assertNotNull(stream, classpath);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
