package com.cstc.mixin;

import com.cstc.train.AtpController;
import com.simibubi.create.content.trains.entity.Navigation;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs after Create has finished its own speed calculation for this tick,
 * so ATP always has the final say (same injection point as Create: Dynamic Blocking).
 */
@Mixin(value = Navigation.class, remap = false)
public abstract class NavigationMixin {

    @Shadow
    public Train train;

    @Inject(method = "tick", at = @At("RETURN"))
    private void cstc_atpTick(Level level, CallbackInfo ci) {
        if (train == null)
            return;
        AtpController.tick(level, train, train.currentlyBackwards);
    }
}
