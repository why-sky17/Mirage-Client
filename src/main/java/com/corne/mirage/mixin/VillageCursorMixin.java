package com.corne.mirage.mixin;

import com.corne.mirage.feature.VillagerCycle;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class VillageCursorMixin {
    // Each merchant close normally grabs and centers the mouse, even between rolls.
    @Inject(method="grabMouse",at=@At("HEAD"),cancellable=true)
    private void mirage$freeTradeCursor(CallbackInfo ci){
        if(VillagerCycle.freeCursor())ci.cancel();
    }
}
