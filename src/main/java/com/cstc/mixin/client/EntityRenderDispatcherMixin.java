package com.cstc.mixin.client;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Defensive guard against "entityrenderer is null" crashes in the shadow pass.
 *
 * Some worlds contain leftover entities from mods that are no longer installed
 * (e.g. mekanism / trafficcraft). Such entities have an EntityType with no
 * registered client renderer. Vanilla EntityRenderDispatcher.shouldRender()
 * dereferences the renderer without a null check, and Iris' ShadowRenderer
 * calls it on every entity -> NullPointerException -> hard crash.
 *
 * Skip renderer-less entities instead of crashing. This does not affect any
 * entity that renders normally, so the shader image is unchanged.
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void cstc$skipMissingRenderer(Entity entity, Frustum frustum, double camX, double camY, double camZ,
                                          CallbackInfoReturnable<Boolean> cir) {
        EntityRenderDispatcher dispatcher = (EntityRenderDispatcher) (Object) this;
        if (entity != null && dispatcher.getRenderer(entity) == null) {
            cir.setReturnValue(false);
        }
    }
}
