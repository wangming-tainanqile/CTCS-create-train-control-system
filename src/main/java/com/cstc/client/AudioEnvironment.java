package com.cstc.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Crude but cheap acoustic occlusion for train sounds.
 *
 * <p>Minecraft's own sound engine has no occlusion at all - a sound is either
 * audible at full strength or not - so a train behind a concrete wall sounds
 * exactly like one in the open. This walks the line from the listener's ear to
 * the source, adds up the thickness of material it crosses, and turns that into
 * a volume factor.
 *
 * <p>Thickness, not "did the ray hit", is what matters: one 1-block wall should
 * muffle, a wall stack or a hillside should almost silence. Sampling every
 * 0.75 m keeps a single-block wall from slipping between samples.
 */
public final class AudioEnvironment {

    /** Sample spacing along the ray, in blocks. */
    private static final double STEP = 0.75;
    /** Never cast further than this - beyond it the sound is already gone. */
    private static final double MAX_RAY = 128.0;
    /** How fast the crossed material eats the volume. */
    private static final double MUFFLE = 1.1;
    /** Glass and other see-through solids still cut some sound. */
    private static final double GLASS_FACTOR = 0.25;
    /** The last stretch is the train itself, not a wall. */
    private static final double STOP_SHORT = 0.9;

    private AudioEnvironment() {
    }

    /**
     * @return 0 for a clear line of sight, approaching 1 when the source is
     *         buried behind walls.
     */
    public static float occlusion(Level level, Vec3 ear, Vec3 source) {
        Vec3 delta = source.subtract(ear);
        double length = delta.length();
        if (length < 1.5)
            return 0F;

        double usable = Math.min(length * STOP_SHORT, MAX_RAY);
        int samples = (int) Math.max(6, Math.min(160, usable / STEP));
        double step = usable / samples;
        Vec3 direction = delta.scale(1.0 / length);

        double thickness = 0;
        boolean anySolid = false;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int i = 1; i < samples; i++) {
            double along = i * step;
            double x = ear.x + direction.x * along;
            double y = ear.y + direction.y * along;
            double z = ear.z + direction.z * along;
            probe.set(x, y, z);
            if (!level.isLoaded(probe))
                continue;
            BlockState state = level.getBlockState(probe);
            if (state.isAir())
                continue;
            double weight;
            if (state.canOcclude())
                weight = 1.0;
            else if (state.isSolidRender(level, probe))
                weight = GLASS_FACTOR; // glass, ice and similar
            else
                continue; // fences, torches, leaves: barely a barrier
            thickness += weight * step;
            anySolid = true;
        }
        if (!anySolid)
            return 0F;
        return (float) Math.min(0.95, 1.0 - Math.exp(-MUFFLE * thickness));
    }
}
