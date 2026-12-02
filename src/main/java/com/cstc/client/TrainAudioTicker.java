package com.cstc.client;

import com.cstc.CSTCMod;
import com.cstc.train.AtpHudState;
import com.cstc.train.TrainExtrasState;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Drives CTCS traction sounds independently of Create's CarriageSounds mixin.
 *
 * <p>Two problems made the old mixin-based approach silent in practice:
 * <ol>
 *   <li>It only played for {@code player.getVehicle() == carriage}, which never
 *       matches when the player stands on a carriage instead of riding it.</li>
 *   <li>Read speed from {@code carriage.train.speed}, but on the client
 *       {@code Carriage.train} is null - the railway manager is server-side.</li>
 * </ol>
 *
 * <p>This ticker instead watches client-rendered carriage entities, picks the
 * nearest carriage per train (ridden one wins), derives speed from its
 * per-tick displacement, and keeps exactly one sound group per train.
 */
@EventBusSubscriber(value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME, modid = CSTCMod.MODID)
public final class TrainAudioTicker {

    /**
     * Distance fade band. Full volume inside NEAR_DIST, smoothly down to silence
     * at FAR_DIST, then stop. Replaces the old hard 64/96 m gate, which simply
     * cut the sound off and read as "volume drops all of a sudden".
     */
    private static final double NEAR_DIST = 12.0;
    private static final double FAR_DIST = 96.0;
    private static final double STOP_DIST_SQ = FAR_DIST * FAR_DIST;

    private static final Map<UUID, VvvfPlayback> PLAYBACKS = new HashMap<>();
    private static final Map<UUID, String> SOUND_KEYS = new HashMap<>();
    private static final Map<UUID, PosSample> LAST_POS = new HashMap<>();
    private static final Map<UUID, Float> SMOOTH_SPEED = new HashMap<>();
    private static final Set<UUID> SPEED_REPORTED = new HashSet<>();
    /** One-line, once-per-train diagnostics so a silent train can be traced. */
    private static final Set<UUID> SEEN_REPORTED = new HashSet<>();

    /** Set by /ctcs fix: send one-shot diagnostics to the player's chat, not latest.log. */
    private static boolean reportToChat = false;
    private static int reportTicks = 0;

    private TrainAudioTicker() {
    }

    /** Called on the client when the server answers /ctcs fix. */
    public static void requestDiagnostics() {
        stopAll();
        SEEN_REPORTED.clear();
        SPEED_REPORTED.clear();
        reportToChat = true;
        reportTicks = 100;
        // Audible proof that the sound pipeline works at all: if this beep is
        // missing, the problem is the game's audio/volume settings, not trains.
        Minecraft.getInstance().getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        CSTCMod.STATION_ALERT.get(), 1.0F, 0.8F));
    }

    private static void report(String text) {
        if (reportToChat) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null)
                mc.player.displayClientMessage(Component.literal(text), false);
        } else {
            CSTCMod.LOGGER.info(text);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (reportTicks > 0 && --reportTicks == 0)
            reportToChat = false;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.level instanceof ClientLevel level) || mc.player == null) {
            stopAll();
            return;
        }

        // Pick one representative carriage per train: the one the player rides,
        // otherwise the closest one within earshot.
        Entity vehicle = mc.player.getVehicle();
        Map<UUID, CarriageContraptionEntity> chosen = new HashMap<>();
        Map<UUID, Double> chosenDist = new HashMap<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof CarriageContraptionEntity carriage) || carriage.trainId == null)
                continue;
            double dist = vehicle == carriage ? -1D : carriage.distanceToSqr(mc.player);
            UUID id = carriage.trainId;
            Double previous = chosenDist.get(id);
            if (previous == null || dist < previous) {
                chosen.put(id, carriage);
                chosenDist.put(id, dist);
            }
        }

        Set<UUID> audible = new HashSet<>();
        for (Map.Entry<UUID, CarriageContraptionEntity> entry : chosen.entrySet()) {
            UUID id = entry.getKey();
            CarriageContraptionEntity carriage = entry.getValue();
            double distSq = chosenDist.get(id);
            // Stop only past FAR_DIST, where the smooth gain has already reached
            // 0 - so the sound is silent by the time it is removed (no click).
            // isRemoved() is ignored: Create transiently reports client
            // contraptions as removed, which used to stop/restart sound every few ticks.
            if (distSq > STOP_DIST_SQ)
                continue;
            // A crashed train is not "idling" - it must be silent. Create
            // releases the graph on crash, but the carriage entity can still
            // be rendered, so without this the VVVF loops keep humming at the
            // wreck forever.
            if (AtpHudState.get(id).derailed) {
                stop(id);
                continue;
            }
            audible.add(id);
            // Smooth 0..1 distance gain: full inside NEAR_DIST, eased to 0 at
            // FAR_DIST. Ridden trains (dist == -1) stay at full volume.
            float distanceGain = distanceGain(distSq);

            // Single-player reads the local profile store; on a dedicated server
            // fall back to the packet-mirrored entry.
            TrainProfile local = TrainProfileStore.get(id);
            TrainExtrasState.Entry synced = TrainExtrasState.get(id);
            int runSound = local != null ? local.runSound.ordinal() : synced.runSound();
            int startSound = local != null ? local.startSound.ordinal() : synced.startSound();
            String customId = local != null ? local.customSoundId : synced.customSoundId();

            boolean wantVvvf = runSound == 1 || startSound == 2; // ELECTRIC
            boolean wantPlain = runSound == 2 || runSound == 3 || runSound == 4;
            if (SEEN_REPORTED.add(id))
                report(String.format("§b[CTCS] 声音检测：列车 %s，距离 %.0f m，配置=%s，运行音=%d，起步音=%d，应播放=%s",
                        id, Math.sqrt(Math.max(0D, chosenDist.get(id))),
                        local != null, runSound, startSound, wantVvvf || wantPlain));
            if (!wantVvvf && !wantPlain) {
                stop(id);
                continue;
            }

            float speedKmh = sampleSpeed(id, carriage, level);

            String key = runSound + ":" + startSound + ":" + customId;
            VvvfPlayback playback = PLAYBACKS.get(id);
            if (playback != null && !key.equals(SOUND_KEYS.get(id))) {
                stop(id);
                playback = null;
            }
            if (playback == null) {
                SoundEvent plain = wantVvvf ? null : plainSound(runSound, customId);
                playback = wantVvvf ? VvvfPlayback.vvvf(carriage) : VvvfPlayback.single(plain, carriage);
                PLAYBACKS.put(id, playback);
                SOUND_KEYS.put(id, key);
                report(String.format("§a[CTCS] 已启动%s音效：列车 %s（运行音=%d，起步音=%d）",
                        wantVvvf ? "VVVF " : "", id, runSound, startSound));
            }
            playback.update(speedKmh, distanceGain);
        }

        for (UUID id : new ArrayList<>(PLAYBACKS.keySet())) {
            if (!audible.contains(id))
                stop(id);
        }
    }

    /**
     * Returns a stable km/h reading for the audio pitch.
     *
     * <p>The server publishes its authoritative train speed every 5 ticks in
     * the ATP/status packet, even when ATP is disabled or not installed. Use
     * that first: the old client-side displacement sample jumped whenever
     * Create swapped the rendered carriage instance, which made the VVVF pitch
     * lurch up and down like a modem error tone. Displacement remains only a
     * fallback for the rare case no status packet has arrived yet.
     */
    private static float sampleSpeed(UUID id, CarriageContraptionEntity carriage, ClientLevel level) {
        long tick = level.getGameTime();
        PosSample last = LAST_POS.get(id);
        float instant = 0F;
        // Only compare consecutive ticks of the SAME entity. When Create swaps
        // the client carriage instance, the position jumps by tens of blocks and
        // used to produce bogus 450 km/h readings.
        if (last != null && last.carriage == carriage && tick == last.tick + 1) {
            double dx = carriage.getX() - last.x;
            double dz = carriage.getZ() - last.z;
            instant = Math.min(600F, (float) Math.sqrt(dx * dx + dz * dz) * 72F);
        }
        LAST_POS.put(id, new PosSample(tick, carriage.getX(), carriage.getZ(), carriage));

        float serverSpeed = AtpHudState.get(id).speedKmh; // -1 means "no packet yet"
        boolean authoritative = serverSpeed >= 0F;
        float source = authoritative ? Math.abs(serverSpeed) : instant;

        // ~1 second time constant at 20 Hz. A real train takes seconds to
        // change speed; a slightly lagging pitch is far better than a jittery
        // one. The old 0.85/0.15 filter followed every client-side jump.
        float smoothed = SMOOTH_SPEED.getOrDefault(id, 0F) * 0.93F + source * 0.07F;
        if (smoothed < 0.15F)
            smoothed = 0F;
        SMOOTH_SPEED.put(id, smoothed);
        if (smoothed > 3F && SPEED_REPORTED.add(id))
            report(String.format("§7[CTCS] 车速检测：列车 %s，%.1f km/h（来源：%s）",
                    id, smoothed, authoritative ? "服务端" : "客户端位移"));
        return smoothed;
    }

    /**
     * Smooth distance loudness. Uses a cosine ease so the transition is gentle
     * at both ends (no audible "step" when crossing the near threshold).
     * A ridden carriage reports distSq == -1 and is always full volume.
     */
    private static float distanceGain(double distSq) {
        if (distSq < 0D)
            return 1F;
        double dist = Math.sqrt(distSq);
        if (dist <= NEAR_DIST)
            return 1F;
        if (dist >= FAR_DIST)
            return 0F;
        double t = (dist - NEAR_DIST) / (FAR_DIST - NEAR_DIST);
        return (float) (0.5 + 0.5 * Math.cos(Math.PI * t));
    }

    private static SoundEvent plainSound(int runSound, String customId) {
        return switch (runSound) {
            case 2 -> CSTCMod.DIESEL_LOOP.get();
            case 3 -> CSTCMod.STEAM_LOOP.get();
            case 4 -> {
                ResourceLocation res = ResourceLocation.tryParse(customId);
                // A typo'd sound id used to play a missing event => silence.
                yield res != null && BuiltInRegistries.SOUND_EVENT.containsKey(res)
                        ? SoundEvent.createVariableRangeEvent(res)
                        : CSTCMod.ELECTRIC_LOOP.get();
            }
            default -> CSTCMod.ELECTRIC_LOOP.get();
        };
    }

    private static void stop(UUID id) {
        VvvfPlayback playback = PLAYBACKS.remove(id);
        if (playback != null)
            playback.stopPlayback();
        SOUND_KEYS.remove(id);
        LAST_POS.remove(id);
        SMOOTH_SPEED.remove(id);
        SPEED_REPORTED.remove(id);
    }

    private static void stopAll() {
        for (UUID id : new ArrayList<>(PLAYBACKS.keySet()))
            stop(id);
    }

    private record PosSample(long tick, double x, double z, CarriageContraptionEntity carriage) {
    }
}
