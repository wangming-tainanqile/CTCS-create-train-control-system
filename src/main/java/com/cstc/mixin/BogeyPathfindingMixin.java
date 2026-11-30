package com.cstc.mixin;

import com.cstc.config.CSTCConfig;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.bogey.BogeyStyle;
import com.simibubi.create.content.trains.track.TrackMaterial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.Set;

/**
 * Lets a train path over any track material that exists in the pack.
 *
 * <p>Create hard-codes {@code getValidPathfindingTypes()} to a single
 * {@link TrackMaterial.TrackType} per bogey block - a standard bogey yields
 * {@code {STANDARD}} only. {@code Navigation.search()} drops every candidate
 * edge whose type is not in that set, silently, so a train can be sealed inside
 * a short island of standard track with no visible reason: the schedule stays
 * {@code PRE_TRANSIT}, the destination stays {@code null}, speed stays zero.
 *
 * <p>Other mods add extra track types. Railways' {@code railways:tieless} and
 * {@code railways:phantom} tracks use its {@code UNIVERSAL} type, which is
 * meant to be drivable by every bogey, but {@code UNIVERSAL} is a different
 * {@code TrackType} instance, so {@code Set.contains()} rejects it for a
 * Create bogey. Players build station throats and yard leads out of exactly
 * those decorative materials, which is how a whole consist gets stranded on a
 * platform.
 *
 * <p>Replacing the returned set with every type registered in
 * {@link TrackMaterial#ALL} makes those decorative tracks traversable again.
 * Nothing about the physics changes - {@code TravellingPoint} does not gate on
 * track type, this is path finding only.
 */
@Mixin(value = AbstractBogeyBlock.class, remap = false)
public abstract class BogeyPathfindingMixin {

    private static volatile Set<TrackMaterial.TrackType> cstc_allTypes;

    @Inject(method = "getValidPathfindingTypes", at = @At("RETURN"), cancellable = true)
    private void cstc_allowEveryTrackType(BogeyStyle style,
                                          CallbackInfoReturnable<Set<TrackMaterial.TrackType>> cir) {
        if (!CSTCConfig.allowAllTrackTypes)
            return;
        Set<TrackMaterial.TrackType> all = cstc_collect();
        if (!all.isEmpty())
            cir.setReturnValue(all);
    }

    private static Set<TrackMaterial.TrackType> cstc_collect() {
        Set<TrackMaterial.TrackType> cached = cstc_allTypes;
        if (cached != null)
            return cached;
        Set<TrackMaterial.TrackType> built = new HashSet<>();
        try {
            for (TrackMaterial material : TrackMaterial.ALL.values()) {
                if (material == null || material.trackType == null)
                    continue;
                built.add(material.trackType);
            }
        } catch (Throwable ignored) {
            // Fall through: an empty set makes the mixin a no-op rather than
            // starving path finding of every type.
        }
        built.add(TrackMaterial.TrackType.STANDARD);
        cstc_allTypes = built;
        return built;
    }
}
