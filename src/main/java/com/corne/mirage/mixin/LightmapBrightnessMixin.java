package com.corne.mirage.mixin;

import com.corne.mirage.module.Modules;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.Lightmap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Lightmap.class)
public abstract class LightmapBrightnessMixin {
    @Shadow @Final private GpuTexture texture;
    @Unique private boolean mirage$white;

    // The lightmap shader computes its own ramp. Substitute the actual sampled texture.
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void mirage$fullbright(CallbackInfo ci) {
        if (!Modules.FULLBRIGHT.enabled) {
            mirage$white = false;
            return; // Normal lighting returns on the next vanilla lightmap update.
        }
        if (!mirage$white) {
            RenderSystem.getDevice().createCommandEncoder().clearColorTexture(texture, new org.joml.Vector4f(1.0F));
            mirage$white = true;
        }
        ci.cancel();
    }
}
