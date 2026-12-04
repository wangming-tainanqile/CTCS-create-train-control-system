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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
 * <p>This ticker watches client-rendered carriage entities, builds one acoustic
 * source per train, derives speed from its per-tick displacement, applies
 * distance falloff, block occlusion and Doppler, and keeps exactly one sound
 * group per train.
 */
@EventBusSubscriber(value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME, modid = CSTCMod.MODID)
public final class TrainAudioTicker {

    /**
     * Distance fade band. Full volume only very close (NEAR_DIST), fading out
     * at FAR_DIST, then stop. The old 12 m near band reached full volume too
     * early: while a train ran the last few metres towards the listener the
     * loudness stopped changing and only the Doppler pitch moved, so a pass-by
     * read as "low to high sweep" instead of "quiet to loud to quiet".
     */
    private static final double NEAR_DIST = 4.0;
    private static final double FAR_DIST = 130.0;
    private static final double STOP_DIST_SQ = FAR_DIST * FAR_DIST;
    /** Carriages this far out still pull the acoustic centre of the train. */
    private static final double PROBE_DIST = 200.0;
    private static final double PROBE_DIST_SQ = PROBE_DIST * PROBE_DIST;

    /**
     * Deliberately much higher than the real 343 m/s. At Minecraft scale a
     * strong Doppler shift dominates the whole pass-by: the pitch climbs from
     * low to high as the train approaches, which reads as an inverter sweeping
     * rather than as a train getting louder. Keep the direction and the
     * "up then down" shape, but at roughly +/-8% so loudness carries the event.
     */
    private static final double SOUND_SPEED = 700.0;
    /** Closure rate cap, in m/s (~198 km/h) - protects against position glitches. */
    private static final double MAX_RADIAL = 55.0;

    private static final Map<UUID, VvvfPlayback> PLAYBACKS = new HashMap<>();
    private static final Map<UUID, String> SOUND_KEYS = new HashMap<>();
    private static final Map<UUID, PosSample> LAST_POS = new HashMap<>();
    private static final Map<UUID, Float> SMOOTH_SPEED = new HashMap<>();
    private static final Map<UUID, DistSample> DIST_HISTORY = new HashMap<>();
    private static final Map<UUID, Float> SMOOTH_DOPPLER = new HashMap<>();
    private static final Map<UUID, Float> SMOOTH_GAIN = new HashMap<>();
    private static final Set<UUID> SPEED_REPORTED = new HashSet<>();
    /** One-line, once-per-train diagnostics so a silent train can be traced. */
    private static final Set<UUID> SEEN_REPORTED = new HashSet<>();
    /** Once-per-train wind diagnostic during /ctcs fix, for the current pass-by. */
    private static final Set<UUID> WIND_REPORTED = new HashSet<>();

    /**
     * Scanning every rendered entity every client tick is pure overhead: the
     * set of carriage entities changes rarely, while their positions change
     * every tick. Refresh the entity list a few times per second instead.
     */
    private static final List<CarriageContraptionEntity> CARRIAGE_CACHE = new ArrayList<>();
    private static long lastCarriageScanTick = Long.MIN_VALUE;

    /**
     * Occlusion walks up to 160 block samples per train per tick. Walls do not
     * change that fast, so reuse the result for a few ticks unless the listener
     * or the train moved far enough for it to matter.
     */
    private static final Map<UUID, OcclusionSample> OCCLUSION_CACHE = new HashMap<>();
    private static final int OCCLUSION_TTL_TICKS = 5;
    private static final double OCCLUSION_MOVE_EPS_SQ = 64.0;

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
        WIND_REPORTED.clear();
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

        Entity vehicle = mc.player.getVehicle();
        Vec3 ear = mc.player.getEyePosition();
        long tick = level.getGameTime();

        // Collect every carriage in earshot, grouped per train. A train is not a
        // point source: using only the nearest carriage made the source position
        // (and therefore the level and Doppler) jump a whole car length every
        // time a different carriage became the nearest one.
        // The expensive part is walking entitiesForRendering(), not reading the
        // cached entities' positions, so refresh only every few ticks.
        if (tick - lastCarriageScanTick >= 5 || tick < lastCarriageScanTick) {
            CARRIAGE_CACHE.clear();
            for (Entity entity : level.entitiesForRendering()) {
                if (entity instanceof CarriageContraptionEntity carriage && carriage.trainId != null)
                    CARRIAGE_CACHE.add(carriage);
            }
            lastCarriageScanTick = tick;
        }

        Map<UUID, List<CarriageContraptionEntity>> byTrain = new HashMap<>();
        for (CarriageContraptionEntity carriage : CARRIAGE_CACHE) {
            if (carriage.trainId == null)
                continue;
            if (carriage != vehicle && carriage.distanceToSqr(mc.player) > PROBE_DIST_SQ)
                continue;
            byTrain.computeIfAbsent(carriage.trainId, key -> new ArrayList<>())
                    .add(carriage);
        }

        Set<UUID> audible = new HashSet<>();
        for (Map.Entry<UUID, List<CarriageContraptionEntity>> entry : byTrain.entrySet()) {
            UUID id = entry.getKey();
            List<CarriageContraptionEntity> cars = entry.getValue();

            CarriageContraptionEntity nearest = null;
            boolean ridden = false;
            double weightSum = 0, centreX = 0, centreY = 0, centreZ = 0, weightedDist = 0;
            for (CarriageContraptionEntity car : cars) {
                double distSq = car.distanceToSqr(mc.player);
                if (car == vehicle) {
                    ridden = true;
                    nearest = car;
                    break;
                }
                if (nearest == null || distSq < nearest.distanceToSqr(mc.player))
                    nearest = car;
                // Inverse-square weighting: the carriage beside the player
                // dominates, the rest of the train gently pulls the centre.
                double weight = 1.0 / (distSq + 36.0);
                weightSum += weight;
                centreX += weight * car.getX();
                centreY += weight * car.getY();
                centreZ += weight * car.getZ();
                weightedDist += weight * Math.sqrt(distSq);
            }
            if (nearest == null)
                continue;

            double dist = ridden ? 0D : weightedDist / weightSum;
            // Stop only past FAR_DIST, where the smooth gain has already reached
            // 0 - so the sound is silent by the time it is removed (no click).
            // isRemoved() is ignored: Create transiently reports client
            // contraptions as removed, which used to stop/restart sound every few ticks.
            if (!ridden && dist > FAR_DIST)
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

            Vec3 source = ridden
                    ? nearest.position()
                    : new Vec3(centreX / weightSum, centreY / weightSum, centreZ / weightSum);

            // Single-player reads the local profile store; on a dedicated server
            // fall back to the packet-mirrored entry.
            TrainProfile local = TrainProfileStore.get(id);
            TrainExtrasState.Entry synced = TrainExtrasState.get(id);
            int runSound = local != null ? local.runSound.ordinal() : synced.runSound();
            int startSound = local != null ? local.startSound.ordinal() : synced.startSound();
            String customId = local != null ? local.customSoundId : synced.customSoundId();
            boolean wantVvvf = runSound == 1 || startSound == 2; // ELECTRIC

            float gain = ridden ? 1F : distanceGain(dist);
            float muffle = ridden ? 0F : occlusionCached(id, level, ear, source, tick);
            // Occluded sound gets quieter, never silent. The layered VVVF stack
            // also loses its highs through the low-pass twins, so it needs less
            // brute-force attenuation here; plain loops keep the old curve.
            gain *= 1F - (wantVvvf ? 0.55F : 0.85F) * muffle;
            // Track the smoothed gain here so the non-layered loops (diesel,
            // steam, custom) get the same click-free behaviour as the VVVF stack.
            float previousGain = SMOOTH_GAIN.getOrDefault(id, gain);
            gain = previousGain + (gain - previousGain) * 0.25F;
            SMOOTH_GAIN.put(id, gain);
            float doppler = ridden ? 1F : doppler(id, dist, level.getGameTime());
            boolean wantPlain = runSound == 2 || runSound == 3 || runSound == 4;
            if (SEEN_REPORTED.add(id))
                report(String.format("§b[CTCS] 声音检测：列车 %s，距离 %.0f m，遮挡 %.0f%%，配置=%s，运行音=%d，起步音=%d，应播放=%s",
                        id, dist, muffle * 100F, local != null, runSound, startSound, wantVvvf || wantPlain));
            if (!wantVvvf && !wantPlain) {
                stop(id);
                continue;
            }

            float speedKmh = sampleSpeed(id, nearest, level);

            String key = runSound + ":" + startSound + ":" + customId;
            VvvfPlayback playback = PLAYBACKS.get(id);
            if (playback != null && !key.equals(SOUND_KEYS.get(id))) {
                stop(id);
                playback = null;
            }
            if (playback == null) {
                SoundEvent plain = wantVvvf ? null : plainSound(runSound, customId);
                playback = wantVvvf ? VvvfPlayback.vvvf(nearest) : VvvfPlayback.single(plain, nearest);
                PLAYBACKS.put(id, playback);
                SOUND_KEYS.put(id, key);
                report(String.format("§a[CTCS] 已启动%s音效：列车 %s（运行音=%d，起步音=%d）",
                        wantVvvf ? "VVVF " : "", id, runSound, startSound));
            }
            // One-shot wind diagnostic so "I heard no wind" can be traced to
            // the actual cause: not moving, sitting inside, too far, or muted.
            if (reportToChat && speedKmh > 3F && WIND_REPORTED.add(id)) {
                float low = Mth.clamp((speedKmh - 15F) / 75F, 0F, 1F);
                low *= low;
                float high = Mth.clamp((speedKmh - 55F) / 85F, 0F, 1F);
                high *= high;
                report(String.format("§e[CTCS] 风声诊断：列车 %s，速度 %.0f km/h，%s，"
                                + "低层 %.0f%%，高层 %.0f%%，距离衰减 %.0f%%",
                        id, speedKmh, ridden ? "车内(风声关闭)" : "车外",
                        low * 100F, high * 100F, gain * 100F));
            }
            // Non-layered loops have no low-pass twin; tell them the occlusion
            // was already handled by the gain curve above.
            playback.update(speedKmh, gain, doppler, wantVvvf ? muffle : 0F, ridden,
                    source.x, source.y, source.z);
        }

        for (UUID id : new ArrayList<>(PLAYBACKS.keySet())) {
            if (!audible.contains(id))
                stop(id);
        }
    }

    /**
     * Cached acoustic occlusion. Recompute at most every few ticks, or sooner
     * when the listener / train moved far enough that the old ray is stale.
     */
    private static float occlusionCached(UUID id, ClientLevel level, Vec3 ear, Vec3 source, long tick) {
        OcclusionSample sample = OCCLUSION_CACHE.get(id);
        if (sample != null && tick - sample.tick() < OCCLUSION_TTL_TICKS
                && ear.distanceToSqr(sample.ear()) < OCCLUSION_MOVE_EPS_SQ
                && source.distanceToSqr(sample.source()) < OCCLUSION_MOVE_EPS_SQ) {
            return sample.value();
        }
        float value = AudioEnvironment.occlusion(level, ear, source);
        OCCLUSION_CACHE.put(id, new OcclusionSample(tick, ear, source, value));
        return value;
    }

    /**
     * Pass-by pitch shift, derived from how fast the distance to the listener
     * changes: closing in raises the pitch, pulling away lowers it. This is the
     * single cue that makes a passing train sound like it is passing rather
     * than like a loop being faded in and out.
     */
    private static float doppler(UUID id, double distance, long tick) {
        DistSample previous = DIST_HISTORY.get(id);
        DIST_HISTORY.put(id, new DistSample(tick, distance));

        float target = 1F;
        if (previous != null && tick > previous.tick() && tick - previous.tick() <= 4) {
            double seconds = (tick - previous.tick()) / 20.0;
            double radial = (previous.distance() - distance) / seconds;
            if (Math.abs(radial) > MAX_RADIAL)
                radial = Math.copySign(MAX_RADIAL, radial);
            // f' = f * c / (c - v): v > 0 while closing in.
            target = (float) (SOUND_SPEED / (SOUND_SPEED - radial));
            target = Mth.clamp(target, 0.90F, 1.10F);
        }
        float smoothed = SMOOTH_DOPPLER.getOrDefault(id, 1F);
        smoothed += (target - smoothed) * 0.12F;
        SMOOTH_DOPPLER.put(id, smoothed);
        return smoothed;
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
        boolean displacementValid = last != null && last.carriage == carriage && tick == last.tick + 1;
        if (displacementValid) {
            double dx = carriage.getX() - last.x;
            double dz = carriage.getZ() - last.z;
            instant = Math.min(600F, (float) Math.sqrt(dx * dx + dz * dz) * 72F);
        }
        LAST_POS.put(id, new PosSample(tick, carriage.getX(), carriage.getZ(), carriage));

        float serverSpeed = AtpHudState.get(id).speedKmh; // -1 means "no packet yet"
        boolean authoritative = serverSpeed >= 0F;
        float source = authoritative ? Math.abs(serverSpeed) : instant;

        Float previous = SMOOTH_SPEED.get(id);
        float smoothed;
        if (previous == null) {
            // A train entering earshot is usually already at line speed. Starting
            // the filter at 0 made the VVVF pitch climb from zero over ~1 s, so
            // every pass-by sounded like a standing start. Snap to the FIRST
            // trustworthy reading instead - but do not mark it primed until we
            // actually have one (the first client tick has no position delta).
            if (!authoritative && !displacementValid)
                return 0F;
            smoothed = source;
        } else {
            // ~1 second time constant at 20 Hz for genuine acceleration/braking.
            smoothed = previous * 0.93F + source * 0.07F;
        }
        if (smoothed < 0.15F)
            smoothed = 0F;
        SMOOTH_SPEED.put(id, smoothed);
        if (smoothed > 3F && SPEED_REPORTED.add(id))
            report(String.format("§7[CTCS] 车速检测：列车 %s，%.1f km/h（来源：%s）",
                    id, smoothed, authoritative ? "服务端" : "客户端位移"));
        return smoothed;
    }

    /**
     * Smooth distance loudness with a steep near-field slope. Inverse-square
     * would be physically right but reaches full volume basically at contact
     * and is inaudible change beyond ~20 m; the cosine ease used before was
     * flat inside 12 m. This curve keeps changing all the way in, so an
     * approaching train grows steadily louder instead of merely changing pitch.
     */
    private static float distanceGain(double dist) {
        if (dist <= NEAR_DIST)
            return 1F;
        if (dist >= FAR_DIST)
            return 0F;
        double t = (dist - NEAR_DIST) / (FAR_DIST - NEAR_DIST);
        // pow 0.7 rises quickly at first then keeps climbing gently towards
        // the listener - no plateau over the last few blocks.
        return (float) Math.pow(1.0 - t, 0.7);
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
        DIST_HISTORY.remove(id);
        SMOOTH_DOPPLER.remove(id);
        SMOOTH_GAIN.remove(id);
        OCCLUSION_CACHE.remove(id);
        SPEED_REPORTED.remove(id);
        WIND_REPORTED.remove(id);
    }

    private static void stopAll() {
        for (UUID id : new ArrayList<>(PLAYBACKS.keySet()))
            stop(id);
        OCCLUSION_CACHE.clear();
        CARRIAGE_CACHE.clear();
        lastCarriageScanTick = Long.MIN_VALUE;
    }

    private record PosSample(long tick, double x, double z, CarriageContraptionEntity carriage) {
    }

    private record DistSample(long tick, double distance) {
    }

    private record OcclusionSample(long tick, Vec3 ear, Vec3 source, float value) {
    }
}
