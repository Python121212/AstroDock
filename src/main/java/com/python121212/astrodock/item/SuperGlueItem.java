package com.python121212.astrodock.item;

import net.minecraft.world.item.Item;

/**
 * Super Glue: a 99-use tube used to glue areas of blocks together.
 *
 * <p>Right-clicking two corners selects an area (shown as a green box);
 * every block inside becomes one piece, so a Physics Assembler
 * physicalizes the whole glued group at once. Punching a glued area while
 * holding the glue removes it. The interaction handling lives in the
 * client glue events plus the glue packets; this class is just the item
 * (durability comes from its properties).</p>
 */
public class SuperGlueItem extends Item {
    public SuperGlueItem(Properties properties) {
        super(properties);
    }
}
