package com.cstc.mixin;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets trains carrying an ATP module ignore Create's vanilla signal red light.
 *
 * <p>Create treats a whole connected rail graph as ONE signal block: if any
 * other train is registered in it, the entry signal goes red and the train
 * parks -- even when nothing is physically on the rails ahead. That is useless
 * on a large network with many trains. ATP-equipped trains use our own per-train
 * spacing (AtpController) instead, so we report the block as free for them.
 *
 * <p>Only affects the Train overload used by navigation/dispatch. The
 * SignalBoundary overload (which colours the visible signal / CRN map) is left
 * untouched; a train already holding the block is still seen by others.
 */
@Mixin(value = SignalEdgeGroup.class, remap = false)
public abstract class SignalEdgeGroupMixin {

    /** Set if CTCS classes cannot be linked; keep the guard dependency-free. */
    private static boolean cstc_signalBypassUnavailable;

    @Inject(method = "isOccupiedUnless(Lcom/simibubi/create/content/trains/entity/Train;)Z",
            at = @At("HEAD"), cancellable = true)
    private void cstc_atpIgnoreVanillaSignal(Train train, CallbackInfoReturnable<Boolean> cir) {
        if (train == null || train.id == null || cstc_signalBypassUnavailable)
            return;
        try {
            if (!com.cstc.config.CSTCConfig.atpEnabled
                    || !com.cstc.config.CSTCConfig.atpIgnoreVanillaSignals)
                return;
            // Scan the persistent carriage NBT directly instead of trusting
            // profile.atpInstalled. That cache used to stay MISSING forever
            // (hasAtp returned true without writing it back), so this bypass
            // silently never engaged and ATP trains stayed parked at vanilla
            // red signals. hasAtp() also refreshes the cache as a side effect.
            if (com.cstc.train.TrainModules.hasAtp(train))
                cir.setReturnValue(false);
        } catch (Throwable t) {
            // Never let the signal check take the server tick loop down.
            cstc_signalBypassUnavailable = true;
            System.err.println("[CTCS] vanilla signal bypass disabled: " + t);
        }
    }
}
