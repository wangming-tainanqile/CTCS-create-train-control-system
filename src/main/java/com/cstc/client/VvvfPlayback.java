package com.cstc.client;

import com.cstc.CSTCMod;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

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
    private static final float MASTER_VOLUME = 0.55F;
    /** Quiet inverter hum while the powered train is parked. */
    private static final float IDLE_VOLUME = MASTER_VOLUME * 0.10F;

    private final CarriageContraptionEntity entity;
    private final boolean layered;
    private final LoopingPlayback[] vvvf = new LoopingPlayback[8];
    private final LoopingPlayback[] motor = new LoopingPlayback[2];
    private final LoopingPlayback single;
    private final float[] volumes = new float[8];
    private boolean ended;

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
            single = null;
        } else {
            single = new LoopingPlayback(plain);
            Minecraft.getInstance().getSoundManager().play(single);
        }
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
        if (single != null) single.stopSound();
    }

    public void update(float speedKmh) {
        // NOTE: do NOT check entity.isRemoved() here. Client-side rendered
        // carriage entities can report removed transiently, which previously
        // called stopPlayback() every frame and left the train completely silent.
        if (ended)
            return;
        double x = entity.getX(), y = entity.getY(), z = entity.getZ();
        // Speed is supplied by TrainAudioTicker from client-side position deltas.
        // Carriage.train is null on the client (Create.RAILWAYS.trains is server
        // only), so reading it here always produced 0 km/h and total silence.

        if (!layered) {
            if (single != null) {
                single.setLocation(x, y, z);
                // Diesel / steam / custom loops must go quiet when the train is
                // parked. A constant full-volume loop was audible everywhere.
                single.setVolume(MASTER_VOLUME * Math.min(1.0F, speedKmh / 8.0F));
            }
            return;
        }

        // Shift each band by pitch as in CreateTrainControl.
        float sf = speedKmh * 1.2F; // driving frequency estimate
        for (LoopingPlayback p : vvvf) if (p != null) p.setLocation(x, y, z);
        for (LoopingPlayback p : motor) if (p != null) p.setLocation(x, y, z);

        if (sf <= 0.1F) {
            // Parked: keep one quiet inverter layer alive so a powered train is
            // audibly "on", instead of dropping every channel to zero volume.
            Arrays.fill(volumes, 0F);
            volumes[0] = IDLE_VOLUME;
            for (int i = 0; i < 8; i++) {
                vvvf[i].setVolume(volumes[i]);
                vvvf[i].setPitch(1.0F);
                motor[i % 2].setVolume(0F);
            }
            return;
        }

        float atten = 1.0F - Math.min(0.30F, sf / 400.0F);
        float motorVolume = MASTER_VOLUME * Math.min(1.0F, Math.max((sf - 8.0F) / 8.0F, 0.0F)) * atten * 0.8F;
        float vvvfVolume = MASTER_VOLUME * Math.min(1.0F, sf / 6.0F) * atten * 0.7F;

        // Two motor bands cross over at ~32 Hz.
        if (sf < 32F) {
            motor[0].setVolume(motorVolume);
            motor[1].setVolume(0F);
            motor[0].setPitch(sf / 16.0F);
        } else {
            motor[0].setVolume(0F);
            motor[1].setVolume(motorVolume);
            motor[1].setPitch(sf / 64.0F);
        }

        Arrays.fill(volumes, 0F);
        int active;
        float pitch = 1.0F;
        if (sf < 11F) {
            active = 0;                     // Async 200Hz
        } else if (sf < 27F) {
            active = 1; pitch = sf / 20.0F; // Sync 21
        } else if (sf < 36F) {
            active = 2; pitch = sf / 30.0F; // Sync 15
        } else if (sf < 52F) {
            active = 3; pitch = sf / 46.0F; // SHE 11
        } else if (sf < 57F) {
            active = 4; pitch = sf / 54.0F; // SHE 7
        } else if (sf < 64F) {
            active = 5; pitch = sf / 60.0F; // SHE 5
        } else if (sf < 70F) {
            active = 6; pitch = sf / 67.0F; // SHE 3
        } else {
            active = 7; pitch = sf / 80.0F; // Sync 1
        }
        volumes[active] = Math.max(vvvfVolume, IDLE_VOLUME * 0.5F);
        for (int i = 0; i < 8; i++) {
            vvvf[i].setVolume(volumes[i]);
            if (i == active && pitch > 0.05F)
                vvvf[i].setPitch(pitch);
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
