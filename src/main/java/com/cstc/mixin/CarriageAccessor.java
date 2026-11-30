package com.cstc.mixin;

import com.simibubi.create.content.trains.entity.Carriage;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes the persistent entity NBT of a carriage.
 *
 * <p>Create keeps the assembled contraption (including our ATP module block)
 * in {@code serialisedEntity}, which is written to disk in create_tracks.dat
 * and survives chunk unloads. Reading it is reliable, unlike the weak entity
 * reference which is null whenever the carriage is outside loaded chunks.
 */
@Mixin(value = Carriage.class, remap = false)
public interface CarriageAccessor {

    @Accessor("serialisedEntity")
    CompoundTag cstc$getSerialisedEntity();
}
