package com.corne.mirage.mixin;

import com.corne.mirage.feature.VillagerCycle;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(Minecraft.class)
public abstract class VillageInputMixin {
    @Inject(method="pauseGame",at=@At("HEAD"),cancellable=true)
    private void mirage$backgroundTrade(boolean pause,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(!Minecraft.getInstance().isWindowActive() && VillagerCycle.running())ci.cancel();
    }
    @ModifyVariable(method="continueAttack",at=@At("HEAD"),argsOnly=true)
    private boolean mirage$mineLectern(boolean held){
        return held || VillagerCycle.mining();
    }
}
