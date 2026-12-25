package com.corne.mirage.gui;

import static com.corne.mirage.gui.ClickGuiScreen.*;
import static com.corne.mirage.MirageConfig.pots;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.feature.PotionRun;
import com.corne.mirage.feature.PotPlan.Effect;
import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import java.util.Arrays;
import com.corne.mirage.MouseBind;
import com.corne.mirage.feature.PotPlan.Variant;
import net.minecraft.resources.Identifier;
import net.minecraft.client.renderer.RenderPipelines;

final class PotScreen extends Screen {
    private static final String[] NAMES={"Empty","Instant Health","Speed","Strength","Fire Resistance","Regeneration",
        "Jump Boost","Water Breathing","Night Vision","Invisibility","Slow Falling","Turtle Master"};
    private static final Identifier[] ICONS=Arrays.stream(new String[]{"","instant_health","speed","strength","fire_resistance",
        "regeneration","jump_boost","water_breathing","night_vision","invisibility","slow_falling","resistance"})
        .map(name->Identifier.withDefaultNamespace("textures/mob_effect/"+name+".png")).toArray(Identifier[]::new);
    private final Variant[] variants;
    private final Screen parent;
    private final Module module;
    private final boolean hp;
    private final Effect[] slots;
    private int x,y,mx,my,selected;
    private boolean binding,testing;
    private String detected;
    private long hideResult;
    private void report(String key){testing=false;detected=key;hideResult=System.nanoTime()+2_000_000_000L;}
    PotScreen(Screen parent,Module m){
        super(Component.literal(m.name));
        this.parent=parent;module=m;hp=m==Modules.HP_POT;slots=hp?pots.hp:pots.buffs;variants=hp?pots.hpType:pots.buffType;
        for(int i=0;i<9;i++)if(slots[i]!=Effect.NONE){selected=i;break;}
    }
    private int size(){return hp?226:238;}
    @Override protected void init(){x=(width-312)/2;y=(height-size())/2;}
    private boolean hit(int a,int b,int w,int h){return mx>=a && mx<a+w && my>=b && my<b+h;}
    private void label(GuiGraphicsExtractor g,String s,int a,int b,int color){g.text(font,ui(s),x+a,y+b,color,false);}
    private void button(GuiGraphicsExtractor g,int a,int b,int w,String s,boolean on){
        round(g,x+a,y+b,w,17,on?0xff384658:hit(a,b,w,17)?0xff363948:0xff262934);
        if(on)g.fill(x+a,y+b+15,x+a+w,y+b+17,ACCENT);
        label(g,s,a+(w-font.width(ui(s)))/2,b+4,on?TEXT_ON:TEXT_LABEL);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g,int a,int b,float d){}
    private void icon(GuiGraphicsExtractor g,int id,int a,int b,int w){
        if(id!=0)g.blit(RenderPipelines.GUI_TEXTURED,ICONS[id],x+a,y+b,0f,0f,w,w,w,w);
    }
    private int variantY(){return hp?85:151;}
    private String variantLabel(Variant v){
        if(slots[selected]==Effect.TURTLE_MASTER){
            if(v==Variant.NORMAL)return "Regular";
            if(v==Variant.STRONG)return "Strong";
        }
        return v.label;
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int a,int b,float d){
        mx=a-x;my=b-y;
        if(detected!=null && System.nanoTime()>=hideResult)detected=null;
        int n=(int)Arrays.stream(slots).filter(v->v!=Effect.NONE).count();
        round(g,x-1,y-1,314,size()+2,0xff3a3f51);
        round(g,x,y,312,size(),0xfc12151e);
        g.fill(x+10,y+8,x+13,y+19,ACCENT);
        label(g,hp?"Healing potions":"Buff potions",19,9,TEXT_ON);
        label(g,n+" / 9 slots",209,9,TEXT_LABEL);
        button(g,284,5,18,"X",false);
        for(int i=0;i<9;i++){
            int left=10+i*33,id=slots[i].ordinal();
            boolean on=i==selected;
            round(g,x+left,y+29,28,30,on?0xff3c465e:hit(left,29,28,30)?0xff31394a:0xff202532);
            if(on)g.fill(x+left,y+57,x+left+28,y+59,ACCENT);
            label(g,""+(i+1),left+3,31,on?TEXT_ON:TEXT_LABEL);
            if(id!=0)icon(g,id,left+9,39,16);
            else label(g,"+",left+12,43,TEXT_LABEL);
        }
        int id=slots[selected].ordinal();
        String desc=id==0?(hp?"Click a slot to add healing":"Choose an effect below"):NAMES[id]+"  /  "+variantLabel(variants[selected]);
        label(g,"Slot "+(selected+1),10,68,ACCENT);
        label(g,desc,55,68,TEXT_ON);
        if(id!=0)button(g,255,63,47,"Clear",false);
        if(!hp)for(int i=0;i<10;i++){
            int left=10+i%2*148,top=84+i/2*13;
            boolean chosen=id==i+2;
            if(chosen || hit(left,top,144,13))g.fill(x+left,y+top,x+left+144,y+top+13,chosen?0xff303c52:0xff242937);
            icon(g,i+2,left+3,top,12);
            label(g,NAMES[i+2],left+20,top+2,chosen?TEXT_ON:TEXT_LABEL);
        }
        int by=variantY();
        if(id!=0){
            int count=0;
            for(var v:Variant.values())if(v.valid(slots[selected]))count++;
            int offset=10;
            for(var v:Variant.values())if(v.valid(slots[selected])){
                button(g,offset,by,296/count-4,variantLabel(v),variants[selected]==v);
                offset+=296/count;
            }
        }else label(g,"Select a potion to choose its type",10,by+4,TEXT_LABEL);
        if(hp){
            button(g,10,106,144,"Manual",!pots.auto);
            button(g,158,106,144,"Auto Throw",pots.auto);
        }else{
            button(g,10,170,96,pots.above?"Aim up":"Aim down",false);
        }
        int delayY=hp?150:170;
        int delay=hp?pots.hpInterval:pots.interval;
        if(hp)label(g,"Potion timing",10,154,TEXT_LABEL);
        button(g,117,delayY,20,"-",false);
        label(g,"Delay   "+delay*50+" ms",155,delayY+4,TEXT_ON);
        button(g,282,delayY,20,"+",false);
        if(hp){
            button(g,10,128,144,"Health gate  "+(pots.gateHp?"ON":"OFF"),pots.gateHp);
            button(g,158,128,20,"-",false);
            label(g,"Below "+pots.hpBelow+" HP",194,132,pots.gateHp?TEXT_ON:TEXT_LABEL);
            button(g,282,128,20,"+",false);
        }else button(g,10,189,292,"Skip active effects  "+(pots.skipActive?"ON":"OFF"),pots.skipActive);
        if(hp){
            button(g,10,172,78,testing?"Cancel":"Test input",testing);
            if(testing)label(g,"Press a thumb button or key",96,176,TEXT_ON);
            else if(detected!=null)label(g,"Received  "+detected,96,176,ACCENT);
            else {
                button(g,96,172,72,"Bind F10",module.key==InputConstants.KEY_F10);
                label(g,"DPI key fallback",177,176,TEXT_LABEL);
            }
        }
        g.fill(x+10,y+size()-31,x+302,y+size()-30,0xff303647);
        String key=module.key<0?"None":keyName(module.key);
        button(g,10,size()-25,hp?116:173,binding?"Press key / mouse":"Bind   "+key,binding);
        if(hp)button(g,130,size()-25,53,"Mouse 6",MouseBind.matches(module.key,6));
        button(g,188,size()-25,114,PotionRun.running(module)?"Stop":"Play now",true);
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        mx=(int)e.x()-x;my=(int)e.y()-y;
        if(testing && e.button()!=InputConstants.MOUSE_BUTTON_LEFT){
            report("Mouse "+MouseBind.number(e.button()));return true;
        }
        if(binding && MouseBind.capture(module,e.button())){
            binding=false;MirageConfig.save();return true;
        }
        if(e.button()!=InputConstants.MOUSE_BUTTON_LEFT)return false;
        binding=false;
        if(hp && hit(10,172,78,17)){testing=!testing;detected=null;return true;}
        if(hp && !testing && detected==null && hit(96,172,72,17)){
            module.key=InputConstants.KEY_F10;module.keyWasDown=true;MirageConfig.save();return true;
        }
        testing=false;detected=null;
        if(hit(284,5,18,17)){onClose();return true;}
        if(hit(188,size()-25,114,17)){
            MirageConfig.save();
            minecraft.gui.setScreen(null);
            PotionRun.play(module);
            return true;
        }
        if(hit(10,size()-25,hp?116:173,17))binding=true;
        if(hp && hit(130,size()-25,53,17)){MouseBind.bind(module,6);MirageConfig.save();return true;}
        for(int i=0;i<9;i++)if(hit(10+i*33,29,28,30)){
            selected=i;
            if(hp)slots[i]=Effect.HEAL;
        }
        if(hit(255,63,47,17)){
            slots[selected]=Effect.NONE;variants[selected]=Variant.ANY;
        }
        if(slots[selected]!=Effect.NONE){
            int count=0;
            for(var v:Variant.values())if(v.valid(slots[selected]))count++;
            int offset=10;
            for(var v:Variant.values())if(v.valid(slots[selected])){
                if(hit(offset,variantY(),296/count-4,17))variants[selected]=v;
                offset+=296/count;
            }
        }
        if(hp){
            if(hit(10,128,144,17))pots.gateHp=!pots.gateHp;
            if(hit(158,128,20,17))pots.hpBelow=Math.max(1,pots.hpBelow-1);
            if(hit(282,128,20,17))pots.hpBelow=Math.min(20,pots.hpBelow+1);
            if(hit(10,106,144,17))pots.auto=false;
            if(hit(158,106,144,17))pots.auto=true;
        }else{
            for(int i=0;i<10;i++)if(hit(10+i%2*148,84+i/2*13,144,13)){
                slots[selected]=Effect.values()[i+2];
                if(!variants[selected].valid(slots[selected]))variants[selected]=Variant.ANY;
            }
            if(hit(10,189,292,17))pots.skipActive=!pots.skipActive;
            if(hit(10,170,96,17))pots.above=!pots.above;
        }
        int delayY=hp?150:170;
        int delta=hit(117,delayY,20,17)?-1:hit(282,delayY,20,17)?1:0;
        if(hp)pots.hpInterval=Math.max(1,Math.min(12,pots.hpInterval+delta));
        else pots.interval=Math.max(1,Math.min(12,pots.interval+delta));
        return true;
    }
    @Override public boolean keyPressed(KeyEvent event){
        if(testing){
            if(event.key()==InputConstants.KEY_ESCAPE)testing=false;
            else report(keyName(event.key()));
            return true;
        }
        if(!binding)return super.keyPressed(event);
        module.key=event.key()==InputConstants.KEY_ESCAPE?-1:event.key();
        module.keyWasDown=true;binding=false;return true;
    }
    @Override public void onClose(){MirageConfig.save();minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
