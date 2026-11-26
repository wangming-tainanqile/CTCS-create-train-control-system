package com.cstc.mixin;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.infrastructure.config.AllConfigs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Create clamps manual driving to {@code maxSpeed() * manualTrainSpeedModifier}
 * (default 0.75), which is why a 100 km/h setting only ever reached 75 km/h.
 * Scaling the value we hand back by the inverse keeps the configured top speed
 * reachable at full throttle, while automatic schedules are left untouched.
 */
@Mixin(value = CarriageContraptionEntity.class, remap = false)
public class CarriageControlMixin {

    @Redirect(method = "control", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/trains/entity/Train;maxSpeed()F"))
    private float cstc_restoreManualTopSpeed(Train train) {
        float max = train.maxSpeed();
        float modifier = 0.75F;
        try {
            modifier = AllConfigs.server().trains.manualTrainSpeedModifier.getF();
        } catch (Throwable ignored) {
            // Server config can be unavailable on a pure client; keep Create's default.
        }
        return modifier <= 0.01F ? max : max / modifier;
    }
}
