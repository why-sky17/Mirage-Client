package com.corne.mirage.gui;

import static com.corne.mirage.gui.ClickGuiScreen.*;
import static com.corne.mirage.MirageConfig.*;
import com.corne.mirage.Mirage;
import com.corne.mirage.feature.VillagerCycle;
import com.corne.mirage.module.Modules;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;

final class VillageScreen extends Screen {
    private record Choice(String id,String name,int max,Item icon){}
    private final Screen parent;
    private final List<Choice> choices=new ArrayList<>();
    private List<Choice> results=List.of();
    private Choice target;
    private EditBox search,price,presetName;
    private final List<TradeGoal> goals=new ArrayList<>(tradeGoals);
    private boolean auto=tradeAuto,noFocus=tradeNoFocus,exact,editing;
    private int index;
    private boolean preset,autoDelete=tradeAutoDelete;
    private static final Item[] ICONS={Items.ENCHANTED_BOOK,Items.EMERALD,Items.LECTERN,Items.DIAMOND_SWORD,
            Items.DIAMOND_PICKAXE,Items.DIAMOND_CHESTPLATE,Items.GOLDEN_APPLE,Items.TOTEM_OF_UNDYING};
    private int selectedPreset=Math.max(0,activeTradePreset),icon;
    private String confirm="";
    private int mouseX,mouseY;
    private int panelHeight(){return editing?220:preset?tradePresets.isEmpty()?113:123+20*current().goals().size():goals.isEmpty()?136:118+20*goals.size();}
    private void center(){y=(height-panelHeight())/2;}
    private boolean hover(int a,int b,int w,int h){
        return mouseX>=a && mouseX<a+w && mouseY>=b && mouseY<b+h;
    }
    private int level=1,x,y,page;
    private String error="";
    VillageScreen(Screen parent){
        super(Component.literal("TradingBot"));this.parent=parent;
    }
    private void filter(String s){
        page=0;
        String q=s.strip().toLowerCase(Locale.ROOT);
        results=choices.stream().filter(c->c.name.toLowerCase(Locale.ROOT).contains(q)||c.id.contains(q)).toList();
    }
    @Override protected void init(){
        x=(width-300)/2;center();
        String query=search==null?"":search.getValue(),amount=price==null?Integer.toString(DEFAULT_TRADE_PRICE):price.getValue();
        choices.clear();
        if(minecraft.level!=null)minecraft.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements()
            .forEach(h->choices.add(new Choice("enchant:"+h.getRegisteredName(),h.value().description().getString(),
                    h.value().getMaxLevel(),Items.ENCHANTED_BOOK)));
        for(var item:BuiltInRegistries.ITEM)if(item!=Items.AIR)
            choices.add(new Choice("item:"+BuiltInRegistries.ITEM.getKey(item),new ItemStack(item).getHoverName().getString(),0,item));
        choices.sort(Comparator.comparing((Choice c)->c.max==0).thenComparing(Choice::name));

        search=field(14,29,270,80,query);search.setHint(ui("Search enchantments or items"));
        search.setResponder(this::filter);filter(query);
        price=field(258,145,26,2,amount);
        presetName=field(39,35,135,32,presetName==null?"":presetName.getValue());
        presetName.setHint(ui("Preset name"));

        fields();
    }
    private Choice choice(TradeGoal goal){
        return choices.stream().filter(c->c.id.equals(goal.id())).findFirst().orElse(null);
    }
    private void fields(){
        center();
        search.setY(y+29);price.setY(y+145);
        search.visible=price.visible=editing;
        presetName.setY(y+35);
        presetName.visible=preset;
        setFocused(editing?search:null);
    }
    private void edit(int i){
        index=i;
        TradeGoal goal=i<goals.size()?goals.get(i):null;
        target=goal==null?null:choice(goal);
        exact=goal!=null && goal.exact();
        level=goal==null?1:goal.level();
        search.setValue("");
        price.setValue(goal==null?Integer.toString(DEFAULT_TRADE_PRICE):""+goal.price());
        editing=true;fields();
    }
    private void label(GuiGraphicsExtractor g,String text,int a,int b,int color){
        g.text(font,ui(text),x+a,y+b,color,false);
    }
    private String fit(String name,int pixels){
        if(font.width(ui(name))<=pixels)return name;
        while(!name.isEmpty() && font.width(ui(name+"..."))>pixels)
            name=name.substring(0,name.offsetByCodePoints(name.length(),-1));
        return name+"...";
    }
    private void card(GuiGraphicsExtractor g,int b,Item icon,String title,String hint){
        boolean hot=hover(10,b,280,34);
        round(g,x+10,y+b,280,34,hot?BIND_ACTIVE:0xff20232d);
        round(g,x+15,y+b+5,24,24,0xff14161d);
        g.item(new ItemStack(icon),x+19,y+b+9);
        label(g,title,46,b+6,hot?TEXT_DIMON:TEXT_ON);
        label(g,hint,46,b+19,TEXT_OFF);
        label(g,">",275,b+13,ACCENT);
    }
    private TradePreset current(){return tradePresets.get(selectedPreset);}
    private void browse(int selected){
        preset=true;confirm="";error="";
        selectedPreset=tradePresets.isEmpty()?0:Math.floorMod(selected,tradePresets.size());
        icon=tradePresets.isEmpty()?0:Math.floorMod(current().icon(),ICONS.length);
        presetName.setValue(tradePresets.isEmpty()?"":current().name());
        fields();
    }
    private void library(GuiGraphicsExtractor g){
        round(g,x+10,y+30,21,19,hover(10,30,21,19)?BIND_ACTIVE:0xff2b2d39);
        g.item(new ItemStack(ICONS[icon]),x+12,y+31);
        round(g,x+34,y+30,146,19,0xff262a35);
        button(g,184,31,106,"Save current",false);
        if(tradePresets.isEmpty()){
            label(g,goals.isEmpty()?"Add a target before saving a preset.":"Name your layout and click Save current.",10,59,TEXT_LABEL);
            button(g,10,87,64,"Back",false);
            if(!error.isEmpty())label(g,fit(error,205),81,91,0xffff9999);
            return;
        }
        var p=current();
        button(g,10,54,22,"<",false);button(g,268,54,22,">",false);
        label(g,fit((selectedPreset+1)+"/"+tradePresets.size()+"  "+p.name(),138),38,58,TEXT_ON);
        label(g,(p.auto()?(p.noFocus()?"Auto + Free":"Auto"):"Manual")+(p.autoDelete()?" / AD":""),181,58,TEXT_LABEL);
        for(int i=0;i<p.goals().size();i++)row(g,p.goals().get(i),75+20*i,true);
        int b=panelHeight()-26;
        String hint="Load to edit targets. Update saves changes.";
        if(hover(10,30,21,19))hint="Click to change the icon";
        if(hover(184,31,106,17))hint="Save your current targets under a new name";
        if(hover(10,b,68,17))hint="Rename this preset and save its icon";
        if(hover(82,b,65,17))hint="Replace preset with current targets and modes";
        if(!confirm.isEmpty())hint=confirm.equals("Delete")?"Delete this preset? Click again.":"Replace with current layout? Click again.";
        label(g,fit(error.isEmpty()?hint:error,278),10,b-15,error.isEmpty()?TEXT_OFF:0xffff9999);
        button(g,10,b,68,"Rename",false);
        button(g,82,b,65,confirm.equals("Update")?"Confirm":"Update",confirm.equals("Update"));
        button(g,151,b,64,confirm.equals("Delete")?"Confirm":"Delete",confirm.equals("Delete"));
        button(g,219,b,71,"Load",true);
    }
    private void storePreset(String action){
        String name=presetName.getValue().strip();
        boolean create=action.equals("New"),rename=action.equals("Rename");
        if(!rename && goals.isEmpty()){error="Add a target first";return;}
        if(create && tradePresets.size()>=64){error="Delete a preset first (64 saved)";return;}
        if(name.isEmpty()){error="Enter a preset name";return;}
        for(int i=0;i<tradePresets.size();i++)if((create || selectedPreset!=i) && tradePresets.get(i).name().equalsIgnoreCase(name)){
            error="Choose a new name or use Update";return;
        }
        TradePreset value=rename?new TradePreset(name,current().goals(),current().auto(),current().noFocus(),current().autoDelete(),icon)
                :new TradePreset(name,goals,auto,noFocus,autoDelete,icon);
        if(create){selectedPreset=tradePresets.size();tradePresets.add(value);}
        else tradePresets.set(selectedPreset,value);
        if(!rename)activeTradePreset=selectedPreset;
        browse(selectedPreset);save();
    }
    private boolean libraryClick(int a,int b){
        String prior=confirm;confirm="";
        if(b>=30 && b<49 && a<31)icon=(icon+1)%ICONS.length;
        else if(b>=30 && b<49 && a>=34 && a<180)return false;
        else if(b>=31 && b<48 && a>=184)storePreset("New");
        else if(tradePresets.isEmpty()){if(b>=87 && b<104 && a<74)onClose();}
        else if(b>=54 && b<71 && (a<32 || a>=268))browse(selectedPreset+(a<32?-1:1));
        else if(b>=panelHeight()-26 && b<panelHeight()-9){
            if(a<78)storePreset("Rename");
            else if(a>=82 && a<147){
                if(prior.equals("Update"))storePreset("Update");else confirm="Update";
            }else if(a>=151 && a<215){
                if(prior.equals("Delete")){
                    tradePresets.remove(selectedPreset);
                    if(activeTradePreset==selectedPreset)activeTradePreset=-1;
                    else if(activeTradePreset>selectedPreset)activeTradePreset--;
                    browse(Math.max(0,selectedPreset-1));save();
                }else confirm="Delete";
            }else if(a>=219){
                var p=current();
                goals.clear();goals.addAll(p.goals());
                auto=p.auto();noFocus=p.noFocus();autoDelete=p.autoDelete();
                activeTradePreset=selectedPreset;onClose();save();
            }
        }
        return true;
    }
    private void list(GuiGraphicsExtractor g){
        button(g,268,4,22,"X",false);
        if(preset){library(g);return;}
        if(goals.isEmpty()){
            label(g,"Choose your first target",10,33,TEXT_LABEL);
            card(g,49,Items.WRITABLE_BOOK,"Add target","Choose an item or enchantment and price");
            card(g,87,Items.ENCHANTED_BOOK,"Presets","Browse your saved trade layouts");
            if(!error.isEmpty())label(g,error,10,124,0xffff9999);
            return;
        }
        String stats=VillagerCycle.stats();
        if(!stats.equals("0 rolls  /  0:00"))label(g,stats,258-font.width(ui(stats)),8,TEXT_OFF);
        label(g,"Targets  "+goals.size()+"/5",14,32,TEXT_LABEL);
        button(g,90,28,58,"Presets",false);
        label(g,"Price",159,32,TEXT_LABEL);
        label(g,"Best",221,32,TEXT_LABEL);
        for(int i=0;i<goals.size();i++)row(g,goals.get(i),45+20*i,false);
        int b=panelHeight()-70;
        if(goals.size()<5)button(g,10,b,84,"+ Add target",false);
        else label(g,"5 / 5 targets",14,b+4,TEXT_OFF);
        button(g,98,b,90,"AutoDelete "+(autoDelete?"ON":"OFF"),autoDelete);
        if(auto)button(g,192,b,98,"No Focus Mode",noFocus);
        g.fill(x+10,y+b+23,x+290,y+b+24,PANEL_EDGE);
        String hint=auto?(noFocus?"Cursor free. Return to Minecraft and press Esc.":"Cycles in background. Esc stops the run."):"Holds a matching trade open for 5 seconds.";
        if(hover(10,45,280,20*goals.size()))hint=mouseX>=268?"Remove this target":"Click to edit this target";
        boolean ready=goals.stream().anyMatch(goal->!goal.completed());
        if(!ready)hint="All done. Click a check to search again.";
        if(hover(98,b,90,17))hint="Check off matches and skip them next time";
        if(hover(192,b,98,17) && auto)hint="Release your cursor while the bot runs";
        if(hover(10,45,254,goals.size()*20) && goals.get((mouseY-45)/20).completed())hint="Click to search for this trade again";
        label(g,fit(error.isEmpty()?hint:error,278),10,b+30,error.isEmpty()?TEXT_OFF:0xffff9999);
        button(g,10,b+44,59,"Manual",!auto);
        button(g,71,b+44,46,"Auto",auto);
        int top=y+b+42;
        boolean hot=hover(128,b+42,162,21);
        round(g,x+128,top,162,21,!ready?0xff303441:hot?0xff67e8a4:0xff47cf8d);
        if(ready){
            g.fill(x+130,top+19,x+288,top+21,0xff238253);
            for(int i=0;i<6;i++)g.fill(x+140+i,top+5+i,x+141+i,top+16-i,0xff0a271c);
        }
        String action=!ready?"All targets found":auto?"START TRADING BOT":"START WATCHING";
        label(g,action,214-font.width(ui(action))/2,b+48,ready?0xff0a271c:TEXT_OFF);
    }
    private void row(GuiGraphicsExtractor g,TradeGoal goal,int b,boolean preview){
        var c=choice(goal);
        boolean hot=!preview && hover(10,b,254,19);
        round(g,x+10,y+b,preview?280:254,19,goal.completed()?0xff183c30:hot?BIND_ACTIVE:0xff20232d);
        if(hot)g.fill(x+10,y+b,x+12,y+b+19,ACCENT);
        if(goal.completed()){
            TradeIcons.check(g,x+16,y+b+3);
        }else if(c!=null)g.item(new ItemStack(c.icon),x+14,y+b+1);
        String lvl=goal.id().startsWith("enchant:")?" "+switch(goal.level()){
            case 1->"I";case 2->"II";case 3->"III";case 4->"IV";case 5->"V";default->""+goal.level();
        }:"";
        label(g,fit(c==null?goal.id():c.name,116-font.width(ui(lvl)))+lvl,34,b+5,TEXT_ON);
        int pos=preview?215:153;
        g.item(new ItemStack(Items.EMERALD),x+pos,y+b+1);
        label(g,(goal.exact()?"= ":"Max ")+goal.price(),pos+18,b+5,TEXT_ON);
        if(preview)return;
        String best=goal.completed()?"Done":VillagerCycle.best(goal);
        label(g,best,232-font.width(ui(best))/2,b+5,best.equals("-")?TEXT_OFF:0xff8affbc);
        boolean remove=hover(268,b+1,22,17);
        round(g,x+268,y+b+1,22,17,remove?0xff65323e:0xff262933);
        g.fill(x+275,y+b+9,x+283,y+b+11,remove?0xffffa1ad:TEXT_OFF);
    }
    private EditBox field(int a,int b,int w,int max,String s){
        var box=new EditBox(font,x+a,y+b,w,12,Component.empty());
        box.setMaxLength(max);box.setBordered(false);formatField(box);box.setValue(s);addRenderableWidget(box);
        return box;
    }
    private void button(GuiGraphicsExtractor g,int a,int b,int w,String text,boolean on){
        boolean hot=hover(a,b,w,17);
        round(g,x+a,y+b,w,17,on?BIND_ACTIVE:hot?0xff393e4d:0xff292c36);
        if(on)g.fill(x+a+1,y+b+16,x+a+w-1,y+b+17,ACCENT);
        if(hot && on)round(g,x+a,y+b,w,17,ROW_HOVER);
        g.text(font,ui(text),x+a+(w-font.width(ui(text)))/2,y+b+4,on?TEXT_DIMON:TEXT_ON,false);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g,int a,int b,float d){}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta){
        refreshTheme();
        g.fill(0,0,width,height,0x77070a12);
        center();mouseX=mx-x;mouseY=my-y;
        int h=panelHeight();
        round(g,x+2,y+3,300,h,SHADOW);
        round(g,x-1,y-1,302,h+2,PANEL_EDGE);round(g,x,y,300,h,0xff14161d);
        round(g,x,y,300,25,TITLE_BOT);
        g.fill(x,y+24,x+300,y+25,ACCENT);
        g.item(new ItemStack(editing?Items.WRITABLE_BOOK:preset?Items.ENCHANTED_BOOK:Items.LECTERN),x+9,y+4);
        label(g,editing?(index<goals.size()?"Edit target":"New target"):preset?"Trade presets":"TradingBot",31,8,TEXT_ON);
        if(!editing){list(g);if(preset)super.extractRenderState(g,mx,my,delta);return;}
        button(g,208,4,22,"<",false);button(g,234,4,22,">",false);button(g,268,4,22,"X",false);
        round(g,x+10,y+24,280,18,0xff262a35);
        for(int i=0;i<4 && page*4+i<results.size();i++){
            Choice c=results.get(page*4+i);
            int b=y+45+18*i;
            round(g,x+10,b,280,17,c.equals(target)?BIND_ACTIVE:hover(10,b-y,280,17)?0xff303441:0xff20222b);
            g.item(new ItemStack(c.icon),x+12,b);
            g.text(font,ui(font.plainSubstrByWidth(c.name,190)),x+33,b+4,TEXT_ON,false);
            g.text(font,ui(c.max>0?"Book":"Item"),x+250,b+4,TEXT_LABEL,false);
        }
        if(results.isEmpty())g.text(font,ui("No results"),x+14,y+50,TEXT_LABEL,false);
        g.text(font,ui(target==null?"Pick a result":font.plainSubstrByWidth("Target  /  "+target.name,270)),x+10,y+123,TEXT_ON,false);
        button(g,10,140,21,"-",false);button(g,34,140,58,target!=null && target.max>0?"Lvl "+level:"Item",false);
        button(g,95,140,21,"+",false);button(g,123,140,102,exact?"Exact price":"Max price",true);
        g.item(new ItemStack(Items.EMERALD),x+232,y+140);round(g,x+253,y+140,37,17,0xff262a35);
        g.text(font,ui(error.isEmpty()?"Price in emeralds, 1-64":error),x+10,y+169,TEXT_LABEL,false);
        button(g,10,192,100,"Back",false);
        button(g,140,192,150,"Done",true);
        super.extractRenderState(g,mx,my,delta);
    }
    private void done(){
        int cost=price.getValue().matches("[0-9]{1,2}")?Integer.parseInt(price.getValue()):0;
        if(target==null || cost<1 || cost>64){error="Select a trade and enter 1-64 emeralds";return;}
        var goal=new TradeGoal(target.id,level,cost,exact);
        for(int i=0;i<goals.size();i++)if(i!=index && goals.get(i).id().equals(goal.id()) && goals.get(i).level()==level){
            error="Already listed. Edit that row.";return;
        }
        if(index==goals.size())goals.add(goal);else goals.set(index,goal);
        editing=false;fields();save();
    }
    private boolean save(){
        if(goals.isEmpty() && Modules.VILLAGER.enabled)Mirage.toggle(Modules.VILLAGER);
        tradeGoals=List.copyOf(goals);tradeAuto=auto;tradeNoFocus=noFocus;tradeAutoDelete=autoDelete;
        String warning=com.corne.mirage.MirageConfig.save();
        if(warning!=null)error="Could not save settings";
        return warning==null;
    }
    private void start(){
        if(save() && pendingTrades())launch(minecraft);
    }
    static boolean working(){
        return tradeAuto?VillagerCycle.running():Modules.VILLAGER.enabled;
    }
    static void quick(net.minecraft.client.Minecraft mc,Screen parent){
        if(working()){
            if(!VillagerCycle.cancel())Mirage.toggle(Modules.VILLAGER);
        }else if(!pendingTrades())mc.gui.setScreen(new VillageScreen(parent));
        else launch(mc);
    }
    private static void launch(net.minecraft.client.Minecraft minecraft){
        if(!Modules.VILLAGER.enabled)Mirage.toggle(Modules.VILLAGER);
        VillagerCycle.reset();
        // Set the run first so closing the picker cannot briefly capture the cursor.
        if(tradeAuto && Mirage.active(Modules.VILLAGER))VillagerCycle.start(minecraft);
        minecraft.gui.setScreen(null);
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        int a=(int)e.x()-x,b=(int)e.y()-y;
        if(e.button()!=InputConstants.MOUSE_BUTTON_LEFT || a<10 || a>=290)return super.mouseClicked(e,twice);
        error="";
        if(!editing){
            if(b>=4 && b<21 && a>=268)onClose();
            else if(preset){
                if(!libraryClick(a,b))return super.mouseClicked(e,twice);
            }else if(goals.isEmpty()){
                if(b>=49 && b<83)edit(0);
                else if(b>=87 && b<121)browse(selectedPreset);
            }else if(b>=28 && b<45 && a>=90 && a<148)browse(selectedPreset);
            else if(b>=45 && b<45+20*goals.size()){
                int i=(b-45)/20,offset=(b-45)%20;
                if(a>=268 && offset>=1 && offset<18){goals.remove(i);save();}
                else if(a<264 && offset<19){
                    if(goals.get(i).completed()){
                        markTrade(goals.get(i),false);
                        goals.set(i,goals.get(i).checked(false));save();
                    }else edit(i);
                }
            }else{
                int dy=b-(panelHeight()-70);
                if(dy>=0 && dy<17){
                    if(a<94 && goals.size()<5)edit(goals.size());
                    else if(a>=98 && a<188){autoDelete=!autoDelete;save();}
                    else if(auto && a>=192){noFocus=!noFocus;save();}
                }else if(dy>=42 && dy<63 && a>=128)start();
                else if(dy>=44 && dy<61 && a<117){auto=a>=71;save();}
            }
            center();
            return true;
        }
        if(b>=4 && b<21 && a>=268)onClose();
        else if(b>=4 && b<21 && a>=208 && a<256)page=Math.clamp(page+(a<232?-1:1),0,Math.max(0,(results.size()-1)/4));
        else if(b>=45 && b<117){
            int index=page*4+(b-45)/18;
            if(index<results.size()){target=results.get(index);level=Math.max(1,target.max);}
        }else if(b>=140 && b<157 && a<116 && target!=null && target.max>0)
            level=Math.clamp(level+(a<31?-1:a>=95?1:0),1,target.max);
        else if(b>=140 && b<157 && a>=123 && a<225)exact=!exact;
        else if(b>=192 && b<209){if(a<110)onClose();else if(a>=140)done();}
        else return super.mouseClicked(e,twice);
        return true;
    }
    @Override public void onClose(){if(preset){preset=false;confirm="";error="";fields();return;}if(editing){editing=false;error="";fields();return;}minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
