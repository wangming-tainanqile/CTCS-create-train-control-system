package com.cstc.client;

import com.cstc.CSTCMod;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

import java.util.Arrays;

/**
 * Owns the VVVF / traction-motor sound instances for one carriage.
 *
 * <p>This deliberately lives OUTSIDE {@code com.cstc.mixin.*}: Mixin forbids
 * directly referencing a class inside a declared mixin package
 * (IllegalClassLoadError), so every playable class must be a normal client
 * class. Create's own CarriageSounds fields are left untouched - they get
 * re-mixed by finalizeSharedVolume() every tick and end up near-silent while
 * seated.
 *
 * <p>Audio from CreateTrainControl (MIT - see licenses/ in project root).
 */
public final class VvvfPlayback {

    /** Audible over wheel noise while seated, without drowning the game. */
    private static final float MASTER_VOLUME = 0.48F;
    /** Audible inverter hum while the powered train is parked. */
    private static final float IDLE_VOLUME = MASTER_VOLUME * 0.28F;
    /**
     * Aerodynamic wind ceiling. Close to the traction layers at speed: real
     * high-speed pass-bys are wind-dominated. The wind sample is broadband
     * noise with a low RMS (~0.22), so it needs a higher volume number than
     * the pitched motor loops to be audible at all.
     */
    private static final float WIND_VOLUME = 0.50F;

    private final CarriageContraptionEntity entity;
    private final boolean layered;
    private final LoopingPlayback[] vvvf = new LoopingPlayback[8];
    private final LoopingPlayback[] motor = new LoopingPlayback[2];
    private final LoopingPlayback single;
    /**
     * Occlusion twins of vvvf_1 / motor_1. Both are zero-phase filtered copies
     * of the same base waveform, so they stay sample-aligned with the open-air
     * layers at any pitch and can be crossfaded without comb filtering.
     */
    private final LoopingPlayback vvvfMuffled;
    private final LoopingPlayback motorMuffled;
    /**
     * Wind is common to ALL power types (electric, diesel, steam) and is
     * created outside the layered/single split below. Low = body airflow,
     * high = bright rushing edge that only appears at speed.
     */
    private final LoopingPlayback windLow;
    private final LoopingPlayback windHigh;
    private final float[] windTarget = new float[2];
    private final float[] windSmooth = new float[2];
    private final float[] windPitchTarget = { 1F, 1F };
    private final float[] windPitchSmooth = { 1F, 1F };
    /**
     * Per-layer volume/pitch ramp state. Handing a band straight to the sound
     * engine makes every gear change a click; real inverters glide between
     * modulation modes, so the layers are eased instead of switched.
     */
    private final float[] targetVolume = new float[8];
    private final float[] smoothVolume = new float[8];
    private final float[] targetPitch = { 1F, 1F, 1F, 1F, 1F, 1F, 1F, 1F };
    private final float[] smoothPitch = { 1F, 1F, 1F, 1F, 1F, 1F, 1F, 1F };
    private final float[] motorTarget = new float[2];
    private final float[] motorSmooth = new float[2];
    private final float[] motorPitchTarget = { 1F, 1F };
    private final float[] motorPitchSmooth = { 1F, 1F };
    /** Crossfade weights/smoothing for the two low-pass twins. */
    private final float[] muffledTarget = new float[2];
    private final float[] muffledSmooth = new float[2];
    private final float[] muffledPitchTarget = { 1F, 1F };
    private final float[] muffledPitchSmooth = { 1F, 1F };
    /**
     * Fundamental baked into each generated VVVF sample. Playback pitch is
     * speed / base, and every sample carries 40 switching periods, so the
     * heard carrier is 40 * speed for ALL bands. Crossfading between bands
     * therefore changes timbre only - never pitch.
     */
    private static final float[] BAND_BASE = { 10F, 20F, 30F, 46F, 54F, 60F, 67F, 80F };
    /** ~0.5 s for volume, ~1 s for pitch at 20 Hz: no audible mode switch. */
    private static final float VOLUME_RAMP = 0.09F;
    private static final float PITCH_RAMP = 0.06F;
    private boolean ended;
    /** First update snaps to target instead of sliding up from pitch 1.0. */
    private boolean rampPrimed;
    private boolean windPrimed;
    /** Smooth distance-based loudness from TrainAudioTicker (0..1). */
    private float distanceGain = 1F;

    private VvvfPlayback(CarriageContraptionEntity entity, boolean layered, SoundEvent plain) {
        this.entity = entity;
        this.layered = layered;
        if (layered) {
            SoundEvent[] v = {
                    CSTCMod.VVVF_1.get(), CSTCMod.VVVF_2.get(), CSTCMod.VVVF_3.get(), CSTCMod.VVVF_4.get(),
                    CSTCMod.VVVF_5.get(), CSTCMod.VVVF_6.get(), CSTCMod.VVVF_7.get(), CSTCMod.VVVF_8.get()
            };
            SoundEvent[] m = { CSTCMod.MOTOR_1.get(), CSTCMod.MOTOR_2.get() };
            for (int i = 0; i < 8; i++) {
                vvvf[i] = new LoopingPlayback(v[i]);
                Minecraft.getInstance().getSoundManager().play(vvvf[i]);
            }
            for (int i = 0; i < 2; i++) {
                motor[i] = new LoopingPlayback(m[i]);
                Minecraft.getInstance().getSoundManager().play(motor[i]);
            }
            vvvfMuffled = new LoopingPlayback(CSTCMod.VVVF_MUFFLED.get());
            motorMuffled = new LoopingPlayback(CSTCMod.MOTOR_MUFFLED.get());
            Minecraft.getInstance().getSoundManager().play(vvvfMuffled);
            Minecraft.getInstance().getSoundManager().play(motorMuffled);
            single = null;
        } else {
            single = new LoopingPlayback(plain);
            Minecraft.getInstance().getSoundManager().play(single);
            vvvfMuffled = null;
            motorMuffled = null;
        }
        windLow = new LoopingPlayback(CSTCMod.WIND_LOW.get());
        windHigh = new LoopingPlayback(CSTCMod.WIND_HIGH.get());
        Minecraft.getInstance().getSoundManager().play(windLow);
        Minecraft.getInstance().getSoundManager().play(windHigh);
    }

    public static VvvfPlayback vvvf(CarriageContraptionEntity entity) {
        return new VvvfPlayback(entity, true, null);
    }

    public static VvvfPlayback single(SoundEvent event, CarriageContraptionEntity entity) {
        return new VvvfPlayback(entity, false, event);
    }

    public void stopPlayback() {
        ended = true;
        for (LoopingPlayback p : vvvf) if (p != null) p.stopSound();
        for (LoopingPlayback p : motor) if (p != null) p.stopSound();
        if (vvvfMuffled != null) vvvfMuffled.stopSound();
        if (motorMuffled != null) motorMuffled.stopSound();
        if (single != null) single.stopSound();
        windLow.stopSound();
        windHigh.stopSound();
    }

    public void update(float speedKmh, float gain, float doppler, float muffle, boolean inside,
                       double x, double y, double z) {
        // NOTE: do NOT check entity.isRemoved() here. Client-side rendered
        // carriage entities can report removed transiently, which previously
        // called stopPlayback() every frame and left the train completely silent.
        if (ended)
            return;
        this.distanceGain = Math.max(0F, Math.min(1F, gain));
        float passBy = Math.max(0.5F, Math.min(1.6F, doppler));
        // 0 = open air (normal layers), 1 = buried behind walls (low-pass twins).
        float occlusion = Math.max(0F, Math.min(1F, muffle));

        // ---- Aerodynamic wind: OUTSIDE listener only ------------------------
        // A passenger inside a carriage is insulated from the airflow; wind is
        // what a bystander hears as the train tears past. Ridden trains keep
        // their traction sound but get zero wind, regardless of speed.
        // No pitched content, so a pass-by reads as a rising/falling whoosh
        // instead of another note layered on the inverter.
        windLow.setLocation(x, y, z);
        windHigh.setLocation(x, y, z);
        if (inside) {
            windTarget[0] = 0F;
            windTarget[1] = 0F;
        } else {
            // Wind scales with speed, but a cubic curve pushed the audible
            // range so high that ordinary line speeds were effectively silent.
            // Quadratic keeps the v^2-ish growth while staying hearable from
            // ~30 km/h. Low air stirs first; the bright edge arrives later.
            float lowLevel = Mth.clamp((speedKmh - 15F) / 75F, 0F, 1F);
            lowLevel = lowLevel * lowLevel;
            float highLevel = Mth.clamp((speedKmh - 55F) / 85F, 0F, 1F);
            highLevel = highLevel * highLevel;
            // `gain` already carries the overall occlusion attenuation; these
            // extra factors only tilt the wind spectrum (walls eat the hiss first).
            windTarget[0] = WIND_VOLUME * lowLevel * distanceGain * (1F - 0.15F * occlusion);
            windTarget[1] = WIND_VOLUME * highLevel * distanceGain * (1F - 0.55F * occlusion);
        }
        // Noise has no fundamental, so only a gentle Doppler tilt is useful.
        float windPass = 1F + (passBy - 1F) * 0.5F;
        windPitchTarget[0] = windPass;
        windPitchTarget[1] = windPass;

        // Speed comes from TrainAudioTicker, which prefers the server's
        // authoritative reading. Carriage.train is null on the client
        // (Create.RAILWAYS.trains is server only), so it cannot be read here.
        // The position is the train's acoustic centre, not one carriage: a
        // single carriage made the source jump a car length at a time.

        if (!layered) {
            if (single != null) {
                single.setLocation(x, y, z);
                // Keep a small idle rumble when parked so a powered train still
                // sounds alive, but scale up quickly once it starts moving.
                float motion = Math.min(1.0F, speedKmh / 8.0F);
                single.setVolume(MASTER_VOLUME * Math.max(0.08F, motion) * distanceGain);
                // Diesel and steam rise in pitch with engine speed; custom loops
                // only get the pass-by shift.
                float engine = 0.9F + 0.3F * Math.min(1.0F, speedKmh / 80.0F);
                single.setPitch(passBy * engine);
            }
            applyWindRamp();
            return;
        }

        // Shift each band by pitch as in CreateTrainControl.
        float sf = speedKmh * 1.2F; // driving frequency estimate
        for (LoopingPlayback p : vvvf) if (p != null) p.setLocation(x, y, z);
        for (LoopingPlayback p : motor) if (p != null) p.setLocation(x, y, z);
        vvvfMuffled.setLocation(x, y, z);
        motorMuffled.setLocation(x, y, z);

        // Occlusion crossfade: the open layers and their low-pass twins share
        // the same base frequency, so a single `occlusion` weight keeps pitch
        // identical on both sides of the fade - only the timbre changes.
        float clarity = 1F - occlusion;

        if (sf <= 0.1F) {
            // Parked: keep one quiet inverter layer alive so a powered train is
            // audibly "on", instead of dropping every channel to zero volume.
            Arrays.fill(targetVolume, 0F);
            targetVolume[0] = IDLE_VOLUME * distanceGain * clarity;
            Arrays.fill(targetPitch, passBy);
            Arrays.fill(motorTarget, 0F);
            Arrays.fill(motorPitchTarget, passBy);
            muffledTarget[0] = IDLE_VOLUME * distanceGain * occlusion;
            muffledTarget[1] = 0F;
            Arrays.fill(muffledPitchTarget, passBy);
            applyRamp();
            return;
        }

        float atten = 1.0F - Math.min(0.30F, sf / 400.0F);
        float motorVolume = MASTER_VOLUME * Math.min(1.0F, Math.max((sf - 8.0F) / 8.0F, 0.0F)) * atten * 0.8F;
        float vvvfVolume = MASTER_VOLUME * Math.min(1.0F, sf / 6.0F) * atten * 0.7F;

        // Pitch EVERY layer from the same speed, then bend all of them by the
        // same pass-by factor, so the Doppler sweep moves the whole machine and
        // never detunes the crossfade. Previously only the active layer was
        // retuned, so a fading layer kept its old pitch and the crossfade slid.
        for (int i = 0; i < 8; i++)
            targetPitch[i] = Math.max(0.1F, sf / BAND_BASE[i]) * passBy;
        motorPitchTarget[0] = Math.max(0.1F, sf / 16.0F) * passBy;
        motorPitchTarget[1] = Math.max(0.1F, sf / 64.0F) * passBy;

        // Two motor bands cross over at ~32 Hz.
        Arrays.fill(motorTarget, 0F);
        motorTarget[sf < 32F ? 0 : 1] = motorVolume;

        Arrays.fill(targetVolume, 0F);
        int active;
        if (sf < 11F) {
            active = 0;   // pull-away, softest modulation
        } else if (sf < 27F) {
            active = 1;
        } else if (sf < 36F) {
            active = 2;
        } else if (sf < 52F) {
            active = 3;
        } else if (sf < 57F) {
            active = 4;
        } else if (sf < 64F) {
            active = 5;
        } else if (sf < 70F) {
            active = 6;
        } else {
            active = 7;
        }
        targetVolume[active] = Math.max(vvvfVolume, IDLE_VOLUME * 0.5F) * distanceGain * clarity;
        motorTarget[sf < 32F ? 0 : 1] = motorTarget[sf < 32F ? 0 : 1] * distanceGain * clarity;

        // Twins are built from vvvf_1 / motor_1 (base 10 / 20 Hz). Using their
        // own bases keeps the fundamental at `sf` just like the open layers,
        // so the crossfade stays pitch-aligned while the highs disappear.
        muffledTarget[0] = vvvfVolume * distanceGain * occlusion;
        muffledTarget[1] = motorVolume * distanceGain * occlusion;
        muffledPitchTarget[0] = Math.max(0.1F, sf / 10F) * passBy;
        muffledPitchTarget[1] = Math.max(0.1F, sf / 20F) * passBy;

        applyRamp();
    }

    /**
     * Eases every layer towards its target instead of assigning it directly.
     * Without this each modulation-mode change is an instant cut, which is the
     * single biggest reason the old set sounded like switching between eight
     * effects rather than one machine changing speed.
     */
    private void applyRamp() {
        if (!rampPrimed) {
            System.arraycopy(targetVolume, 0, smoothVolume, 0, 8);
            System.arraycopy(targetPitch, 0, smoothPitch, 0, 8);
            System.arraycopy(motorTarget, 0, motorSmooth, 0, 2);
            System.arraycopy(motorPitchTarget, 0, motorPitchSmooth, 0, 2);
            System.arraycopy(muffledTarget, 0, muffledSmooth, 0, 2);
            System.arraycopy(muffledPitchTarget, 0, muffledPitchSmooth, 0, 2);
            rampPrimed = true;
        }
        for (int i = 0; i < 8; i++) {
            smoothVolume[i] += (targetVolume[i] - smoothVolume[i]) * VOLUME_RAMP;
            smoothPitch[i] += (targetPitch[i] - smoothPitch[i]) * PITCH_RAMP;
            vvvf[i].setVolume(smoothVolume[i]);
            vvvf[i].setPitch(smoothPitch[i]);
        }
        for (int i = 0; i < 2; i++) {
            motorSmooth[i] += (motorTarget[i] - motorSmooth[i]) * VOLUME_RAMP;
            motorPitchSmooth[i] += (motorPitchTarget[i] - motorPitchSmooth[i]) * VOLUME_RAMP;
            motor[i].setVolume(motorSmooth[i]);
            motor[i].setPitch(motorPitchSmooth[i]);
        }
        for (int i = 0; i < 2; i++) {
            muffledSmooth[i] += (muffledTarget[i] - muffledSmooth[i]) * VOLUME_RAMP;
            muffledPitchSmooth[i] += (muffledPitchTarget[i] - muffledPitchSmooth[i]) * PITCH_RAMP;
            LoopingPlayback twin = i == 0 ? vvvfMuffled : motorMuffled;
            twin.setVolume(muffledSmooth[i]);
            twin.setPitch(muffledPitchSmooth[i]);
        }
        applyWindRamp();
    }

    /** Ease the two wind bands; called from both the layered and plain paths. */
    private void applyWindRamp() {
        // Own primed flag: the plain (diesel/steam/custom) path never calls
        // applyRamp(), so sharing `rampPrimed` would freeze wind at frame one.
        if (!windPrimed) {
            System.arraycopy(windTarget, 0, windSmooth, 0, 2);
            System.arraycopy(windPitchTarget, 0, windPitchSmooth, 0, 2);
            for (int i = 0; i < 2; i++) {
                LoopingPlayback band = i == 0 ? windLow : windHigh;
                band.setVolume(windSmooth[i]);
                band.setPitch(windPitchSmooth[i]);
            }
            windPrimed = true;
            return;
        }
        for (int i = 0; i < 2; i++) {
            windSmooth[i] += (windTarget[i] - windSmooth[i]) * VOLUME_RAMP;
            windPitchSmooth[i] += (windPitchTarget[i] - windPitchSmooth[i]) * PITCH_RAMP;
            LoopingPlayback band = i == 0 ? windLow : windHigh;
            band.setVolume(windSmooth[i]);
            band.setPitch(windPitchSmooth[i]);
        }
    }

    /**
     * A looping instance owned by us; Create cannot overwrite its volume.
     *
     * <p>CRITICAL: {@code SoundEngine.play()} silently discards any instance
     * whose volume is zero unless {@link #canStartSilent()} returns true (the
     * message is logged at DEBUG level, so it never shows in latest.log). We
     * therefore start every channel at a tiny non-zero volume AND allow silent
     * starts; {@link #update(float)} then sets the real volume on the next tick.
     */
    private static final class LoopingPlayback extends AbstractTickableSoundInstance {
        LoopingPlayback(SoundEvent sound) {
            super(sound, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
            this.looping = true;
            this.delay = 0;
            this.attenuation = Attenuation.NONE;
            this.volume = 0.001F;
            this.pitch = 1.0F;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        void setLocation(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        void setVolume(float v) {
            this.volume = Math.max(0.0F, Math.min(1.0F, v));
        }

        void setPitch(float p) {
            this.pitch = Math.max(0.1F, Math.min(4.0F, p));
        }

        void stopSound() {
            Minecraft.getInstance().getSoundManager().stop(this);
        }

        @Override
        public void tick() {
            // Volumes/locations are pushed from update(); nothing to do here.
        }
    }
}
