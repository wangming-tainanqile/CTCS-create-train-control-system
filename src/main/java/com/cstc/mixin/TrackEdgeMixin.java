package com.cstc.mixin;

import com.cstc.config.CSTCConfig;
import com.simibubi.create.content.trains.graph.TrackEdge;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Relaxes the turn limit Create applies while path finding.
 *
 * <p>{@code TrackEdge.canTravelTo} refuses any junction where the incoming and
 * outgoing tangents differ by more than ~29 degrees (dot product {@code > 7/8}).
 * The limit exists so automatic trains only pick routes that look smooth, but it
 * is applied silently: when every continuation of the current edge is sharper
 * than that, {@code Navigation.search} simply finds nothing, the train keeps
 * state {@code PRE_TRANSIT}, and the destination never gets set. A train parked
 * inside a station throat built with sharp points therefore can never leave,
 * even though a player can drive the exact same route by hand.
 *
 * <p>Because the check compares two edges with no reference to a train, the fix
 * has to be global. That is safe here: {@code canTravelTo} is only consulted by
 * path finding, and steering a moving train goes through
 * {@code TravellingPoint.ITrackSelector} instead. Turning the config off
 * restores vanilla behaviour.
 */
@Mixin(value = TrackEdge.class, remap = false)
public abstract class TrackEdgeMixin {

    @Shadow
    public abstract Vec3 getDirection(boolean fromFirst);

    @Shadow
    public abstract boolean isInterDimensional();

    @Inject(method = "canTravelTo", at = @At("HEAD"), cancellable = true)
    private void cstc_relaxJunctionTurn(TrackEdge other, CallbackInfoReturnable<Boolean> cir) {
        if (!CSTCConfig.relaxPathTurns || other == null)
            return;
        if (isInterDimensional() || other.isInterDimensional()) {
            cir.setReturnValue(true);
            return;
        }
        double dot = getDirection(false).dot(other.getDirection(true));
        if (dot > CSTCConfig.pathTurnThreshold)
            cir.setReturnValue(true);
        // Nothing else to do: leaving the callback uncancelled lets Create run
        // its own check, which rejects the turn exactly as before.
    }
}
