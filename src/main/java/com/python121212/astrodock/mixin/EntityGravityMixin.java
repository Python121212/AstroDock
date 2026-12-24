package com.python121212.astrodock.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.python121212.astrodock.space.SpaceDimensions;

import net.minecraft.world.entity.Entity;

/**
 * Zero gravity inside the space dimension.
 *
 * <p>Minecraft 1.21.1 has no public gravity setter on {@link Entity}
 * ({@code getGravity()} is protected and gravity is only applied
 * through it), so the only clean way to make the whole dimension
 * weightless &mdash; for players, items and ships alike, on both the
 * server and the client &mdash; is to make {@code getGravity()} (and
 * {@code getFinalGravity()}, which applies effects on top of it)
 * return 0 while the entity is in {@code astrodock:space}.</p>
 */
@Mixin(Entity.class)
public class EntityGravityMixin {
    @Inject(method = "getGravity", at = @At("HEAD"), cancellable = true)
    private void astrodock$zeroGravity(CallbackInfoReturnable<Double> cir) {
        if (this instanceof Entity entity && entity.level() != null
                && entity.level().dimension().equals(SpaceDimensions.SPACE_KEY)) {
            cir.setReturnValue(0.0);
        }
    }

    @Inject(method = "getFinalGravity", at = @At("HEAD"), cancellable = true)
    private void astrodock$zeroFinalGravity(CallbackInfoReturnable<Double> cir) {
        if (this instanceof Entity entity && entity.level() != null
                && entity.level().dimension().equals(SpaceDimensions.SPACE_KEY)) {
            cir.setReturnValue(0.0);
        }
    }
}
