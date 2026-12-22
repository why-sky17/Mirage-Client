package com.corne.mirage.gui;

import static com.corne.mirage.gui.ClickGuiScreen.*;
import com.corne.mirage.Profiles;
import com.corne.mirage.module.Modules;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class ProfileEditor extends Screen {
    private final LibraryScreen parent;
    private final String original;
    private final Properties draft;
    private String material,pattern,error="";
    private boolean modern;
    private int tab,page,x,y,w,h,mx,my;
    private EditBox name,hex,search;
    private record Hit(int x,int y,int w,int h,Runnable action){}
    private final List<Hit> hits=new ArrayList<>();
    private static final List<String> PATTERNS=List.of("Peaks","Bricks","Waves","Plain");
    private static final int[] SWATCH={0xb46bff,0x697cff,0x38bdf8,0x3bdcb0,0x9acf52,0xffba57,0xff7357,0xf574af};

    ProfileEditor(LibraryScreen parent,String original) throws IOException {
        super(Component.literal("Edit config"));
        this.parent=parent;
        this.original=original;
        draft=Profiles.draft(original);
        material=cover(draft);
        pattern=pattern(draft);
        modern=Boolean.parseBoolean(draft.getProperty("theme.anarchy"));
    }
    static String cover(Properties p){
        String key=p.getProperty("profile.cover",BookCover.PLAIN);
        return key.matches("[a-z0-9_]{1,96}")?key:BookCover.PLAIN;
    }
    static String pattern(Properties p){
        String value=p.getProperty("profile.banner","Peaks");
        return PATTERNS.contains(value)?value:"Peaks";
    }
    static int color(Properties p){
        try{return Integer.parseInt(p.getProperty("themeColor","B46BFF"),16)&0xffffff;}
        catch(NumberFormatException e){return 0xb46bff;}
    }
    private EditBox field(int a,int b,int width,int limit,String value,String hint){
        var field=new EditBox(font,x+a,y+b,width,12,Component.literal(hint));
        field.setMaxLength(limit);field.setBordered(false);formatField(field);
        field.setHint(ui(hint));field.setValue(value);
        return addRenderableWidget(field);
    }
    @Override protected void init(){
        w=Math.min(364,width-8);h=Math.min(218,height-6);x=(width-w)/2;y=(height-h)/2;
        name=field(16,87,w-118,32,name==null?original:name.getValue(),"Config name");
        hex=field(w-83,87,68,7,hex==null?String.format("%06X",color(draft)):hex.getValue(),"Hex");
        search=field(16,62,w-32,80,search==null?"":search.getValue(),"Search block textures");
        search.setResponder(s->page=0);
        view(tab);
    }
    private void view(int next){
        tab=next;page=0;error="";
        name.visible=hex.visible=tab==0;search.visible=tab==1;
        setFocused(tab==1?search:null);
    }
    private int accent(){
        String s=hex.getValue().strip();
        return s.matches("#?[0-9a-fA-F]{6}")?Integer.parseInt(s.replace("#",""),16):-1;
    }
    private void save(){
        try{
            if(accent()<0)throw new IOException("Enter six hex digits");
            draft.setProperty("themeColor",String.format("%06X",accent()));
            draft.setProperty("theme.anarchy",Boolean.toString(modern));
            draft.setProperty("profile.cover",material);
            draft.setProperty("profile.banner",pattern);
            draft.remove("profile.icon");
            String next=name.getValue().strip();
            Profiles.edit(original,next,draft);
            parent.edited(original,next);
            onClose();
        }catch(IOException ex){error=ex.getMessage();}
    }
    private void text(GuiGraphicsExtractor g,String s,int a,int b,int color){
        g.text(font,ui(s),x+a,y+b,color,false);
    }
    private boolean hit(int a,int b,int width,int height,Runnable action){
        hits.add(new Hit(a,b,width,height,action));
        return mx>=a && mx<a+width && my>=b && my<b+height;
    }
    private void button(GuiGraphicsExtractor g,int a,int b,int width,String label,boolean on,Runnable action){
        boolean over=hit(a,b,width,17,action);
        round(g,x+a,y+b,width,17,over?0xff434858:on?ROW_ON:0xff282c38);
        text(g,label,a+(width-font.width(ui(label)))/2,b+4,on?TEXT_DIMON:TEXT_ON);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g,int a,int b,float d){}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        refreshTheme();hits.clear();mx=mouseX-x;my=mouseY-y;
        g.fill(0,0,width,height,0x8804070d);
        round(g,x-1,y-1,w+2,h+2,PANEL_EDGE);round(g,x,y,w,h,0xff151821);
        text(g,"Edit config",10,7,TEXT_ON);
        button(g,w-30,3,22,"X",false,this::onClose);
        int part=(w-16)/3;
        for(int i=0;i<3;i++){
            int t=i;
            button(g,8+i*part,25,part-2,List.of("Style","Cover","Modules").get(i),tab==i,()->view(t));
        }
        if(tab==0){
            int rgb=accent()<0?color(draft):accent();
            BookCover.banner(g,x+8,y+46,w-16,29,rgb,pattern);
            BookCover.draw(g,material,x+14,y+52);
            text(g,font.plainSubstrByWidth(name.getValue(),w-120),37,56,TEXT_ON);
            button(g,w-91,52,76,"Pick cover",false,()->view(1));
            round(g,x+8,y+81,w-106,19,0xff282e3a);
            round(g,x+w-93,y+81,85,19,0xff282e3a);
            g.fill(x+w-93,y+82,x+w-90,y+99,0xff000000|rgb);
            int half=(w-20)/2;
            button(g,8,105,half,"Theme / "+(modern?"Anarchy":"Minecraft"),false,()->{modern=!modern;SwitchFeedback.click();});
            button(g,12+half,105,half,"Banner / "+pattern,false,()->pattern=PATTERNS.get((PATTERNS.indexOf(pattern)+1)%PATTERNS.size()));
            int sw=(w-16)/SWATCH.length;
            for(int i=0;i<SWATCH.length;i++){
                int c=SWATCH[i],left=8+sw*i;
                if(hit(left,128,sw,16,()->hex.setValue(String.format("%06X",c))) || c==rgb)
                    round(g,x+left,y+128,sw-2,16,0xffffffff);
                round(g,x+left+2,y+130,sw-6,12,0xff000000|c);
            }
        }else if(tab==1){
            round(g,x+8,y+56,w-16,19,0xff282e3a);
            String query=search.getValue().strip().toLowerCase(Locale.ROOT).replace(' ','_');
            var keys=BookCover.choices().stream().filter(k->k.contains(query)).toList();
            int cols=(w-16)/24,count=cols*Math.max(1,(h-128)/24);
            pages(g,keys.size(),count);
            String hint=BookCover.label(material);
            for(int i=0;i<count && page*count+i<keys.size();i++){
                String key=keys.get(page*count+i);
                int a=8+i%cols*24,b=79+i/cols*24;
                boolean over=hit(a,b,23,23,()->{material=key;view(0);});
                if(over)hint=BookCover.label(key);
                round(g,x+a,y+b,22,22,over?ROW_HOVER:key.equals(material)?ROW_ON:0xff222633);
                BookCover.draw(g,key,x+a+3,y+b+3);
            }
            text(g,font.plainSubstrByWidth(keys.isEmpty()?"No matches":hint,w-20),10,45,TEXT_LABEL);
        }else{
            int count=2*Math.max(1,(h-96)/18);
            var modules=Modules.ALL.stream().filter(m->m!=Modules.THEME).toList();
            pages(g,modules.size(),count);
            for(int i=0;i<count && page*count+i<modules.size();i++){
                var m=modules.get(page*count+i);
                String key="module."+m.id;
                boolean on=Boolean.parseBoolean(draft.getProperty(key));
                button(g,8+(i%2)*(w-16)/2,47+i/2*18,(w-20)/2,(on?"[+] ":"[-] ")+m.name,on,
                    ()->{draft.setProperty(key,Boolean.toString(!on));SwitchFeedback.click();});
            }
        }
        if(!error.isEmpty())text(g,font.plainSubstrByWidth(error,w-136),9,h-18,0xffff998b);
        else if(tab==0)text(g,"Changes apply on load",9,h-18,TEXT_LABEL);
        button(g,w-130,h-22,53,"Cancel",false,this::onClose);
        button(g,w-73,h-22,65,"Save",true,this::save);
        super.extractRenderState(g,mouseX,mouseY,delta);
    }
    private void pages(GuiGraphicsExtractor g,int total,int count){
        int last=Math.max(0,(total-1)/count);
        page=Math.clamp(page,0,last);
        button(g,8,h-43,27,"<",false,()->page--);
        text(g,(page+1)+" / "+(last+1),42,h-39,TEXT_LABEL);
        button(g,105,h-43,27,">",false,()->page++);
    }
    @Override public boolean mouseScrolled(double a,double b,double horizontal,double vertical){
        if(tab!=0)page-=Double.compare(vertical,0);
        return true;
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean twice){
        if(event.button()==InputConstants.MOUSE_BUTTON_LEFT)for(var hit:hits){
            double a=event.x()-x,b=event.y()-y;
            if(a>=hit.x && b>=hit.y && a<hit.x+hit.w && b<hit.y+hit.h){hit.action.run();return true;}
        }
        return super.mouseClicked(event,twice);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
