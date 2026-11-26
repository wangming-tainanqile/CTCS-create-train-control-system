package com.cstc.train;

/**
 * Per-train tuning data set by the Train Computer block.
 */
public class TrainProfile {

    public enum StartSound {
        NONE, DIESEL, ELECTRIC;

        public static StartSound fromId(int id) {
            StartSound[] values = values();
            return values[Math.max(0, Math.min(values.length - 1, id))];
        }
    }

    public enum TrainSound {
        VANILLA, ELECTRIC, DIESEL, STEAM, CUSTOM;

        public static TrainSound fromId(int id) {
            TrainSound[] values = values();
            return values[Math.max(0, Math.min(values.length - 1, id))];
        }
    }

    /** Acceleration in m/s^2 (Create default: 3). */
    public float acceleration = 3.0F;
    /** Top speed in km/h (Create default: ~100.8). */
    public float maxSpeedKmh = 100.0F;
    /** Sound played when leaving a station. */
    public StartSound startSound = StartSound.NONE;
    /** Sound used for the train's running loop. */
    public TrainSound runSound = TrainSound.VANILLA;
    /** Namespaced sound id used when runSound is CUSTOM. */
    public String customSoundId = "";

    public TrainProfile() {
    }

    public TrainProfile(float acceleration, float maxSpeedKmh, StartSound startSound,
                        TrainSound runSound, String customSoundId) {
        this.acceleration = acceleration;
        this.maxSpeedKmh = maxSpeedKmh;
        this.startSound = startSound;
        this.runSound = runSound;
        this.customSoundId = customSoundId == null ? "" : customSoundId;
    }

    public TrainProfile copy() {
        return new TrainProfile(acceleration, maxSpeedKmh, startSound, runSound, customSoundId);
    }

    /** Convert km/h to Create's internal speed unit (blocks/tick). */
    public float internalMaxSpeed() {
        return maxSpeedKmh / 72.0F;
    }

    /** Convert m/s^2 to Create's internal acceleration unit (blocks/tick^2). */
    public float internalAcceleration() {
        return acceleration / 400.0F;
    }
}
