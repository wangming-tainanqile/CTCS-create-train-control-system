package com.cstc.train;

/** ATP state sent to the client dashboard. */
public class AtpStatus {

    public enum Zone {
        CLEAR, SLOWDOWN, EMERGENCY, STOP
    }

    public final Zone zone;
    public final double distance;
    /** Current ATP-imposed speed limit in km/h. */
    public final float limitKmh;
    /** The train's configured top speed in km/h, mirrored from the server. */
    public final float maxSpeedKmh;
    /** Live speed from the server train, in km/h. Negative means "unknown". */
    public final float speedKmh;

    public AtpStatus(Zone zone, double distance, float limitKmh, float maxSpeedKmh) {
        this(zone, distance, limitKmh, maxSpeedKmh, -1F);
    }

    public AtpStatus(Zone zone, double distance, float limitKmh, float maxSpeedKmh, float speedKmh) {
        this.zone = zone;
        this.distance = distance;
        this.limitKmh = limitKmh;
        this.maxSpeedKmh = maxSpeedKmh;
        this.speedKmh = speedKmh;
    }

    public static final AtpStatus CLEAR =
            new AtpStatus(Zone.CLEAR, Double.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);
}
