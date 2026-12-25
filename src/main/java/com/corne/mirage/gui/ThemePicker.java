package com.corne.mirage.gui;

import java.awt.Color;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Logical GUI coordinates, relative to the row below Style. */
final class ThemePicker {
    static final int HEIGHT=84, FIELD_Y=64, FIELD_H=14, RESET_X=82;
    private static final int LEFT=6, TOP=5, PAD_X=37, RIGHT=122, PAD_H=39, HUE_Y=49, HUE_H=9;
    private static final int EDGE=0xff07070a, WHITE=0xffffffff;
    private float hue,saturation,value;
    private int rgb=-1;
    private enum Drag { PAD, HUE }
    private Drag drag;
    private int originX,originY;

    void sync(int color){
        color&=0xffffff;
        if(color==rgb)return;
        float[] hsv=Color.RGBtoHSB(color>>16,color>>8&255,color&255,null);
        // Keep the chosen hue through grey, and keep both controls through black.
        if(hsv[1]>0)hue=hsv[0];
        if(hsv[2]>0)saturation=hsv[1];
        value=hsv[2];
        rgb=color;
    }

    boolean begin(int x,int y,double mx,double my){
        double u=mx-x,v=my-y;
        if(u>=PAD_X-2 && u<RIGHT+2 && v>=TOP-2 && v<TOP+PAD_H+2)drag=Drag.PAD;
        else if(u>=LEFT-2 && u<RIGHT+2 && v>=HUE_Y-2 && v<HUE_Y+HUE_H+2)drag=Drag.HUE;
        else return false;
        originX=x;originY=y;
        return true;
    }

    boolean dragging(){return drag!=null;}
    void end(){drag=null;}
    private static float fraction(double n,int length){
        return (float)Math.clamp(n/(length-1),0,1);
    }
    int move(double mx,double my){
        if(drag==Drag.HUE)hue=fraction(mx-originX-LEFT,RIGHT-LEFT);
        if(drag==Drag.PAD){
            saturation=fraction(mx-originX-PAD_X,RIGHT-PAD_X);
            value=1-fraction(my-originY-TOP,PAD_H);
        }
        return rgb=Color.HSBtoRGB(hue,saturation,value)&0xffffff;
    }

    void draw(GuiGraphicsExtractor g,int x,int y){
        g.fill(x+LEFT-1,y+TOP-1,x+PAD_X-4,y+TOP+PAD_H+1,EDGE);
        g.fill(x+LEFT,y+TOP,x+PAD_X-5,y+TOP+PAD_H,0xff000000|rgb);
        g.fill(x+PAD_X-1,y+TOP-1,x+RIGHT+1,y+TOP+PAD_H+1,EDGE);
        for(int i=PAD_X;i<RIGHT;i++){
            int top=Color.HSBtoRGB(hue,fraction(i-PAD_X,RIGHT-PAD_X),1);
            g.fillGradient(x+i,y+TOP,x+i+1,y+TOP+PAD_H,top,0xff000000);
        }
        int cx=x+PAD_X+Math.round(saturation*(RIGHT-PAD_X-1));
        int cy=y+TOP+Math.round((1-value)*(PAD_H-1));
        g.outline(cx-3,cy-3,7,7,EDGE);
        g.outline(cx-2,cy-2,5,5,WHITE);
        g.fill(x+LEFT-1,y+HUE_Y-1,x+RIGHT+1,y+HUE_Y+HUE_H+1,EDGE);
        for(int i=LEFT;i<RIGHT;i++)
            g.fill(x+i,y+HUE_Y,x+i+1,y+HUE_Y+HUE_H,Color.HSBtoRGB(fraction(i-LEFT,RIGHT-LEFT),1,1));
        int hx=x+LEFT+Math.round(hue*(RIGHT-LEFT-1));
        g.fill(hx-2,y+HUE_Y-2,hx+3,y+HUE_Y+HUE_H+2,EDGE);
        g.fill(hx-1,y+HUE_Y-1,hx+2,y+HUE_Y+HUE_H+1,WHITE);
    }
}
