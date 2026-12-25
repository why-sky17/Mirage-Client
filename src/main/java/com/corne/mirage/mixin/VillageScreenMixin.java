package com.corne.mirage.mixin;

import com.corne.mirage.feature.VillagerCycle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
public abstract class VillageScreenMixin {
    @Inject(method="onClose",at=@At("HEAD"),cancellable=true)
    private void mirage$guardTrade(CallbackInfo ci){
        if(VillagerCycle.locked(this))ci.cancel();
    }
    @Inject(method="extractRenderState",at=@At("TAIL"))
    private void mirage$tradeBanner(GuiGraphicsExtractor g,int mx,int my,float delta,CallbackInfo ci){
        String text=VillagerCycle.banner(this);
        if(text==null)return;
        var mc=Minecraft.getInstance();
        int center=mc.getWindow().getGuiScaledWidth()/2;
        boolean matched=VillagerCycle.matchedScreen(this);
        int w=mc.font.width(text)/2+7+(matched?8:0);
        g.fill(center-w,3,center+w,20,0xfa10231d);
        g.fill(center-w,19,center+w,20,0xff64efb3);
        if(matched)com.corne.mirage.gui.TradeIcons.check(g,center-w+5,5);
        g.text(mc.font,text,center-mc.font.width(text)/2+(matched?8:0),8,0xff8affbc,false);
    }
}
