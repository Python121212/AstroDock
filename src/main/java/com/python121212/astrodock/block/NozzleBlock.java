package com.python121212.astrodock.block;

import net.minecraft.core.Direction;

/**
 * The big high-output thruster: the same directional thrust as
 * {@link ThrusterBlock}, but at full block size (16x16 body) and with a
 * much larger nozzle, so it needs no gap-filling connection properties.
 * Its thrust strength is set at registration time.
 */
public class NozzleBlock extends AbstractThrusterBlock {

    public NozzleBlock(Properties properties, double thrust) {
        super(properties, thrust);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.SOUTH));
    }
}
