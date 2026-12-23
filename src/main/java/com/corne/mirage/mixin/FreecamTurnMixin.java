package com.corne.mirage.mixin;

import com.corne.mirage.feature.Freecam;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class FreecamTurnMixin {
    @Inject(method="turn(DD)V", at=@At("HEAD"), cancellable=true)
    private void mirage$turnView(double dx, double dy, CallbackInfo ci) {
        if (Freecam.active() && (Object)this == Minecraft.getInstance().player) {
            Freecam.turn(dx,dy);
            ci.cancel();
        }
    }
}
