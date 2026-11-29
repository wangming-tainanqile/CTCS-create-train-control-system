package com.cstc.mixin;

import com.cstc.train.AtpController;
import com.cstc.train.PassingController;
import com.simibubi.create.content.trains.entity.Navigation;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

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

    /**
     * Right-hand passing siding: while a higher-priority train behind us has
     * asked us aside, override the navigation/manual selector with Create's own
     * RIGHT steering so the next fork takes the geometrically rightmost branch.
     * The request expires on its own, so normal navigation resumes afterwards.
     * No reversing is involved - travel() still receives a positive distance.
     */
    @Inject(method = "control", at = @At("HEAD"), cancellable = true)
    private void cstc_sidingSteer(TravellingPoint mp,
                                  CallbackInfoReturnable<TravellingPoint.ITrackSelector> cir) {
        if (train == null || train.id == null)
            return;
        if (!PassingController.shouldPullAside(train.id))
            return;
        // Same selector Create uses for manual RIGHT steering (trajectory x up).
        cir.setReturnValue(mp.steer(TravellingPoint.SteerDirection.RIGHT, new Vec3(0, 1, 0)));
    }
}
