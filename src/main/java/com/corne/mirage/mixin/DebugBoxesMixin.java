package com.corne.mirage.mixin;

import com.corne.mirage.MirageConfig;
import com.corne.mirage.feature.Combat;
import com.corne.mirage.Mirage;
import com.corne.mirage.module.Modules;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityHitboxDebugRenderer.class)
public abstract class DebugBoxesMixin {
    // When ESP is active the per-frame pass owns the whole F3+B display.
    @Inject(method="emitGizmos",at=@At("HEAD"),cancellable=true)
    private void mirage$filter(CallbackInfo ci){
        if(Mirage.active(Modules.ESP))ci.cancel();
    }
    @ModifyExpressionValue(method="showHitboxes",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;",ordinal=0))
    private AABB mirage$outline(AABB box,Entity e,float partial,boolean server){
        return server || MirageConfig.hbInvisible?box:Combat.pickBox(e,box);
    }
}
