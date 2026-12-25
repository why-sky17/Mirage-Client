package com.corne.mirage.mixin;

import com.corne.mirage.MouseBind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseBindMixin {
    @Inject(method="onButton",at=@At("HEAD"))
    private void mirage$press(long window,MouseButtonInfo info,int action,CallbackInfo ci){
        var mc=Minecraft.getInstance();
        if(action==1 && mc.player!=null && mc.gui.screen()==null && mc.isWindowActive())
            MouseBind.press(info.button());
    }
}
