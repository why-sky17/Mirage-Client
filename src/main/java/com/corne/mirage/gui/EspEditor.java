package com.corne.mirage.gui;

import static com.corne.mirage.gui.ClickGuiScreen.*;
import com.corne.mirage.EspStyles;
import com.corne.mirage.MirageConfig;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class EspEditor extends Screen {
    private final Screen parent;
    private final EspStyles styles;
    private final String id;
    private Boolean outline,lines;
    private EditBox hex;
    private int x,y;
    private String error="";
    private static final int[] COLORS={0xff606c,0xffac41,0xffeb73,0x68ef95,0x47dafa,0x788eff,0xc779ff,0xffffff};

    EspEditor(Screen parent,EspStyles styles,String id,String name){
        super(Component.literal(name));
        this.parent=parent;this.styles=styles;this.id=id;
        var style=styles.get(id);
        outline=style.outline();lines=style.lines();
    }
    @Override protected void init(){
        x=(width-240)/2;y=(height-168)/2;
        Integer rgb=styles.get(id).rgb();
        String old=hex!=null?hex.getValue():rgb==null?"":String.format("%06X",rgb);
        hex=new EditBox(font,x+16,y+83,81,12,Component.literal("Outline and tracer color"));
        hex.setMaxLength(7);hex.setBordered(false);formatField(hex);
        hex.setHint(ui("Theme"));hex.setValue(old);hex.setResponder(s->error="");
        addRenderableWidget(hex);
    }
    private void save(){
        String s=hex.getValue().strip();
        if(!s.isEmpty() && !s.matches("#?[0-9a-fA-F]{6}")){error="Enter six hex digits";return;}
        Integer rgb=s.isEmpty()?null:Integer.valueOf(s.replace("#",""),16);
        styles.put(id,new EspStyles.Style(outline,lines,rgb));
        String warning=MirageConfig.save();
        if(warning==null)onClose();else error=warning;
    }
    private void button(GuiGraphicsExtractor g,int a,int b,int w,String label,boolean on){
        round(g,x+a,y+b,w,17,on?ROW_ON:0xff2b2d39);
        g.text(font,ui(label),x+a+(w-font.width(ui(label)))/2,y+b+4,on?TEXT_DIMON:TEXT_ON,false);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g,int a,int b,float d){}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta){
        refreshTheme();
        g.fill(0,0,width,height,0x77070a12);
        round(g,x-1,y-1,242,170,PANEL_EDGE);round(g,x,y,240,168,0xff14161d);
        g.text(font,ui(font.plainSubstrByWidth(title.getString(),190)),x+10,y+8,TEXT_ON,false);
        button(g,208,4,22,"X",false);
        for(int i=0;i<3;i++){
            Boolean value=choice(i);
            button(g,10+74*i,26,72,i==0?"Default":i==1?"Model":"Outline",java.util.Objects.equals(outline,value));
            button(g,10+74*i,47,72,i==0?"Default":i==1?"Tracers off":"Tracers on",java.util.Objects.equals(lines,value));
        }
        g.text(font,ui("Outline and tracer color"),x+10,y+68,TEXT_LABEL,false);
        round(g,x+10,y+79,90,18,0xff262a35);
        String s=hex.getValue();
        int rgb=s.matches("#?[0-9a-fA-F]{6}")?Integer.parseInt(s.replace("#",""),16):MirageConfig.espColor;
        g.fill(x+105,y+80,x+121,y+96,0xff000000|rgb);
        button(g,128,79,102,"Use theme",false);
        for(int i=0;i<COLORS.length;i++)g.fill(x+10+28*i,y+102,x+34+28*i,y+115,0xff000000|COLORS[i]);
        String hint="Default: "+(styles.outline?"Outline":"Model")+" / Tracers "+(styles.lines?"on":"off");
        g.text(font,ui(error.isEmpty()?hint:font.plainSubstrByWidth(error,219)),x+10,y+122,error.isEmpty()?TEXT_LABEL:0xffff9999,false);
        button(g,10,140,106,"Reset",false);button(g,124,140,106,"Save",true);
        super.extractRenderState(g,mx,my,delta);
    }
    private static Boolean choice(int i){if(i==0)return null;return i==2;}
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        int a=(int)e.x()-x,b=(int)e.y()-y;
        if(e.button()!=InputConstants.MOUSE_BUTTON_LEFT || a<10 || a>=230)return super.mouseClicked(e,twice);
        if(b>=4 && b<21 && a>=208)onClose();
        else if(b>=26 && b<43)outline=choice((a-10)/74);
        else if(b>=47 && b<64)lines=choice((a-10)/74);
        else if(b>=79 && b<96 && a>=128)hex.setValue("");
        else if(b>=102 && b<115 && (a-10)%28<24)hex.setValue(String.format("%06X",COLORS[(a-10)/28]));
        else if(b>=140 && b<157 && a<116){outline=lines=null;hex.setValue("");}
        else if(b>=140 && b<157 && a>=124)save();
        else return super.mouseClicked(e,twice);
        return true;
    }
    @Override public boolean keyPressed(KeyEvent key){
        if(key.key()==InputConstants.KEY_RETURN || key.key()==InputConstants.KEY_NUMPADENTER){save();return true;}
        return super.keyPressed(key);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
