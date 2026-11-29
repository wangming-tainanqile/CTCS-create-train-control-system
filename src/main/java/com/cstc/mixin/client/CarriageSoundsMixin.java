package com.cstc.mixin.client;

import com.cstc.CSTCMod;
import com.cstc.client.VvvfPlayback;
import com.cstc.train.TrainExtrasState;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.HashMap;
import java.util.Map;

/**
 * Hooks Create's CarriageSounds.tick() to drive our own speed-layered VVVF
 * sound group. The playable classes live in {@code com.cstc.client}, NOT in
 * this mixin package: Mixin forbids directly referencing classes inside a
 * declared mixin package and throws IllegalClassLoadError otherwise.
 */
@Mixin(value = CarriageSounds.class, remap = false)
public abstract class CarriageSoundsMixin {

    private static final Map<Integer, VvvfPlayback> PLAYBACKS = new HashMap<>();
    private static final Map<Integer, String> LAST_SOUND_KEY = new HashMap<>();
    /** Which carriage instance each playback belongs to; entity ids get reused. */
    private static final Map<Integer, CarriageContraptionEntity> TRACKED_ENTITY = new HashMap<>();

    @Accessor("entity")
    abstract CarriageContraptionEntity cstc$entity();

    @Inject(method = "tick", at = @At("HEAD"))
    private void cstc$updateRunningSound(CallbackInfo ci) {
        CarriageContraptionEntity entity = cstc$entity();
        if (entity == null || entity.trainId == null)
            return;

        // Only the carriage the player is actually sitting in should drive our
        // own loops. Create keeps its wheel/bogey sounds for every carriage;
        // playing 10 extra layers for a whole train (and leaving them running
        // after a relog, because entity ids are reused) piled up into a wall of
        // noise. Stopping here also cleans up stale instances from old worlds.
        Minecraft mc = Minecraft.getInstance();
        Entity vehicle = mc.player == null ? null : mc.player.getVehicle();
        if (vehicle != entity || entity.isRemoved() || entity.level() != mc.level) {
            cstc$stop(entity.getId());
            return;
        }

        // Single-player / LAN: read the LOCAL profile store directly so sound
        // never depends on the server status packet. That packet is skipped
        // whenever AtpController.publish() bails out (e.g. pos == null), which
        // left the client with an all-zero entry and therefore no sound at all.
        // Fall back to the synced mirror for dedicated-server clients.
        TrainExtrasState.Entry entry = TrainExtrasState.get(entity.trainId);
        TrainProfile local = TrainProfileStore.get(entity.trainId);
        int runSound = local != null ? local.runSound.ordinal() : entry.runSound();
        int startSound = local != null ? local.startSound.ordinal() : entry.startSound();
        String customSoundId = local != null ? local.customSoundId : entry.customSoundId();

        int id = entity.getId();
        String key = runSound + ":" + startSound + ":" + customSoundId;

        VvvfPlayback playback = PLAYBACKS.get(id);
        boolean wantVvvf = runSound == 1 || startSound == 2; // ELECTRIC
        boolean wantPlain = runSound == 2 || runSound == 3 || runSound == 4; // DIESEL/STEAM/CUSTOM
        if (!wantVvvf && !wantPlain) {
            cstc$stop(id);
            return;
        }

        if (playback != null
                && (!key.equals(LAST_SOUND_KEY.get(id)) || TRACKED_ENTITY.get(id) != entity)) {
            cstc$stop(id);
            playback = null;
        }
        if (playback == null) {
            playback = wantVvvf
                    ? VvvfPlayback.vvvf(entity)
                    : VvvfPlayback.single(desiredPlain(runSound, customSoundId), entity);
            PLAYBACKS.put(id, playback);
            LAST_SOUND_KEY.put(id, key);
            TRACKED_ENTITY.put(id, entity);
            CSTCMod.LOGGER.info("[CTCS] Started {}sound for train {} (run={}, start={})",
                    wantVvvf ? "VVVF " : "", entity.trainId, runSound, startSound);
        }

        // Driven from CarriageSounds.tick() (once per frame per carriage).
        playback.update();
    }

    /** Stop and forget the loops owned by one entity id. */
    private static void cstc$stop(int id) {
        VvvfPlayback playback = PLAYBACKS.remove(id);
        if (playback != null)
            playback.stopPlayback();
        LAST_SOUND_KEY.remove(id);
        TRACKED_ENTITY.remove(id);
    }

    private static SoundEvent desiredPlain(int runSound, String customSoundId) {
        return switch (runSound) {
            case 2 -> CSTCMod.DIESEL_LOOP.get();
            case 3 -> CSTCMod.STEAM_LOOP.get();
            case 4 -> {
                ResourceLocation res = ResourceLocation.tryParse(customSoundId);
                yield res == null ? CSTCMod.ELECTRIC_LOOP.get() : SoundEvent.createVariableRangeEvent(res);
            }
            default -> CSTCMod.ELECTRIC_LOOP.get();
        };
    }
}
