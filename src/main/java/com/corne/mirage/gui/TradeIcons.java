package com.corne.mirage.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class TradeIcons {
    private TradeIcons(){}
    private static final net.minecraft.resources.Identifier CHECK=
            net.minecraft.resources.Identifier.withDefaultNamespace("pending_invite/accept");

    public static void check(GuiGraphicsExtractor g,int x,int y){
        // The native 18px sprite has a 14x12 visible check centered on the caller's 12px slot.
        g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,CHECK,x-3,y-3,18,18);
    }
    static void action(GuiGraphicsExtractor g,int x,int y,boolean stop,boolean hover){
        g.fill(x,y,x+14,y+10,stop?0xff542531:0xff164331);
        int color=hover?0xffffffff:stop?0xffff9292:0xff8affbc;
        if(stop)g.fill(x+4,y+2,x+10,y+8,color);
        else for(int i=0;i<4;i++)g.fill(x+5,y+1+i,x+6+2*i,y+9-i,color);
    }
}
