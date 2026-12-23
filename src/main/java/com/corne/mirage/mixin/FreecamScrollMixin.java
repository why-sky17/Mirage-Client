package com.corne.mirage.mixin;

import com.corne.mirage.feature.Freecam;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class FreecamScrollMixin {
    @Inject(method="onScroll(JDD)V", at=@At("HEAD"), cancellable=true)
    private void mirage$flightSpeed(long window,double horizontal,double vertical,CallbackInfo ci){
        Minecraft mc=Minecraft.getInstance();
        if(!Freecam.active() || mc.gui.screen()!=null || mc.player==null || vertical==0)return;
        if(Freecam.scroll(vertical))
            mc.gui.hud.setOverlayMessage(Component.literal("Freecam  "+Freecam.speedLabel()),false);
        ci.cancel();
    }
}
