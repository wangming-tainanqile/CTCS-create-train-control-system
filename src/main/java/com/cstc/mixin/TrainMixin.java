package com.cstc.mixin;

import com.cstc.CSTCMod;
import com.cstc.train.AtpController;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.cstc.train.TrainStateTracker;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Per-train tuning and departure sounds. */
@Mixin(value = Train.class, remap = false)
public abstract class TrainMixin {

    @Inject(method = "acceleration", at = @At("RETURN"), cancellable = true)
    private void cstc_customAcceleration(CallbackInfoReturnable<Float> cir) {
        // NOTE: no Dist check here. In single-player the integrated server runs with
        // Dist == CLIENT, so a dist guard silently disabled every per-train setting.
        Train train = (Train) (Object) this;
        TrainProfile profile = TrainProfileStore.get(train.id);
        if (profile != null)
            cir.setReturnValue(profile.internalAcceleration());
    }

    @Inject(method = "maxSpeed", at = @At("RETURN"), cancellable = true)
    private void cstc_customMaxSpeed(CallbackInfoReturnable<Float> cir) {
        Train train = (Train) (Object) this;
        TrainProfile profile = TrainProfileStore.get(train.id);
        if (profile != null)
            cir.setReturnValue(profile.internalMaxSpeed());
    }

    /** 兜底限速：即使 Create 的手动速度系数放大了上限，也不让列车超过电脑设置的速度。 */
    @Inject(method = "tick", at = @At("RETURN"))
    private void cstc_enforceProfileSpeed(Level level, CallbackInfo ci) {
        if (level == null || level.isClientSide)
            return;
        Train train = (Train) (Object) this;
        TrainProfile profile = TrainProfileStore.get(train.id);
        if (profile == null)
            return;
        float limit = profile.internalMaxSpeed();
        if (limit <= 0)
            return;
        if (Math.abs(train.speed) > limit && Math.abs(train.targetSpeed) >= limit)
            train.targetSpeed = Math.signum(train.speed) * limit;
    }

    /**
     * Navigation.tick() returns immediately without a destination, so scheduled
     * trains are covered by NavigationMixin but manually driven ones need this hook.
     */
    @Inject(method = "tick", at = @At("RETURN"))
    private void cstc_manualAtpTick(Level level, CallbackInfo ci) {
        if (level == null || level.isClientSide)
            return;
        Train train = (Train) (Object) this;
        if (train.navigation != null && train.navigation.destination != null)
            return;
        try {
            AtpController.tick(level, train, train.currentlyBackwards);
        } catch (LinkageError | RuntimeException t) {
            // A failed ATP tick must never take the whole server tick loop down.
            CSTCMod.reportAtpFailure(t);
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void cstc_detectDeparture(Level level, CallbackInfo ci) {
        if (level == null || level.isClientSide)
            return;
        Train train = (Train) (Object) this;

        TrainProfile profile = TrainProfileStore.get(train.id);
        if (profile == null)
            return;

        double previous = TrainStateTracker.lastSpeed(train.id);
        double current = Math.abs(train.speed);
        TrainStateTracker.updateSpeed(train.id, current);

        if (profile.startSound == TrainProfile.StartSound.NONE)
            return;
        if (previous > 0.002 || current <= 0.02)
            return;
        // Only play the departure sound for a train actually standing in a station.
        if (train.getCurrentStation() == null)
            return;
        if (!TrainStateTracker.canPlaySound(train.id, level.getGameTime(), 120))
            return;

        Vec3 pos = null;
        if (train.carriages != null && !train.carriages.isEmpty() && train.graph != null) {
            TravellingPoint point = train.carriages.get(0).getLeadingPoint();
            if (point != null)
                pos = point.getPosition(train.graph);
        }
        if (pos == null)
            return;

        SoundEvent sound = profile.startSound == TrainProfile.StartSound.DIESEL
                ? CSTCMod.DIESEL_START.get()
                : CSTCMod.ELECTRIC_START.get();
        level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.BLOCKS, 0.9F, 1.0F);
    }
}
