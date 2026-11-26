package com.cstc.mixin.client;

import com.cstc.CSTCMod;
import com.cstc.train.TrainExtrasState;
import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Applies the per-train running sound from the train computer.
 *
 * Only Create's main train rumble is replaced; the bogey and seated wheel loops
 * are left alone. The cached loop is recreated whenever the mode changes so
 * updates take effect immediately.
 *
 * Deliberately avoids ModifyVariable on CarriageSounds#playIfMissing: that
 * private overload resolves to zero injection points under Mixin 0.8.7 and
 * hard-crashes the client. The tick hook is the stable injection point.
 */
@Mixin(value = CarriageSounds.class, remap = false)
public abstract class CarriageSoundsMixin {

    private static final String LOOP_CLASS =
            "com.simibubi.create.content.trains.entity.CarriageSounds$LoopingSound";
    private static final Map<Integer, String> LAST_SOUND_KEY = new HashMap<>();

    @Accessor("entity")
    abstract CarriageContraptionEntity cstc$entity();

    @Inject(method = "tick", at = @At("HEAD"))
    private void cstc$applyRunningSound(CallbackInfo ci) {
        CarriageContraptionEntity entity = cstc$entity();
        if (entity == null || entity.trainId == null)
            return;

        TrainExtrasState.Entry entry = TrainExtrasState.get(entity.trainId);
        String key = entry.runSound() + ":" + entry.customSoundId();
        int id = entity.getId();
        if (key.equals(LAST_SOUND_KEY.get(id)))
            return;
        LAST_SOUND_KEY.put(id, key);

        Object oldLoop = readField(this, "minecartEsqueSound");
        if (oldLoop != null) {
            try {
                Method stop = oldLoop.getClass().getDeclaredMethod("stopSound");
                stop.setAccessible(true);
                stop.invoke(oldLoop);
            } catch (ReflectiveOperationException ignored) {
                // A stale loop is preferable to a crash.
            }
        }

        try {
            Class<?> loopClass = Class.forName(LOOP_CLASS);
            Constructor<?> ctor = loopClass.getDeclaredConstructor(
                    SoundEvent.class, SoundSource.class, boolean.class);
            ctor.setAccessible(true);
            Object loop = ctor.newInstance(desiredSound(entry), SoundSource.NEUTRAL, false);
            Minecraft.getInstance().getSoundManager().play((SoundInstance) loop);
            writeField(this, "minecartEsqueSound", loop);
        } catch (ReflectiveOperationException ignored) {
            // Reflection failed - keep Create's own loop rather than break the client.
        }
    }

    private static SoundEvent desiredSound(TrainExtrasState.Entry entry) {
        return switch (entry.runSound()) {
            case 1 -> CSTCMod.ELECTRIC_LOOP.get();
            case 2 -> CSTCMod.DIESEL_LOOP.get();
            case 3 -> CSTCMod.STEAM_LOOP.get();
            case 4 -> {
                ResourceLocation id = ResourceLocation.tryParse(entry.customSoundId());
                yield id == null ? AllSoundEvents.TRAIN.getMainEvent()
                        : SoundEvent.createVariableRangeEvent(id);
            }
            default -> AllSoundEvents.TRAIN.getMainEvent();
        };
    }

    private static Object readField(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static void writeField(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException ignored) {
            // Best effort only.
        }
    }
}
