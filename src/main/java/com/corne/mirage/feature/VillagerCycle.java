package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.module.Modules;
import static com.corne.mirage.MirageConfig.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.item.trading.MerchantOffer;

/** Read the displayed, discounted cost from the server's merchant menu. Never buy. */
public final class VillagerCycle {
    private VillagerCycle(){}
    private static MerchantScreen seen;
    private static long unlock;
    private static String found;
    private static LibrarianRun run;

    private static final java.util.Map<TradeGoal,Integer> best=new java.util.HashMap<>();
    private static int rolls;
    private static long started,finished;
    private static Object lastOffers;
    private static boolean counted;
    public static void reset(){
        best.clear();rows.clear();rolls=0;started=System.nanoTime();finished=0;lastOffers=null;
    }
    public static String best(TradeGoal goal){
        return best.containsKey(goal)?best.get(goal).toString():"-";
    }
    public static String stats(){
        long seconds=started==0?0:((finished==0?System.nanoTime():finished)-started)/1_000_000_000L;
        return rolls+" roll"+(rolls==1?"":"s")+"  /  "+seconds/60+":"+(seconds%60<10?"0":"")+seconds%60;
    }
    static void count(java.util.List<MerchantOffer> offers,boolean rerolled){
        var signature=offers.stream().map(o->java.util.List.of(o.getResult().getItem(),
            o.getResult().getComponents(),o.getResult().getCount(),o.getCostA().getItem(),
            o.getCostA().getCount(),o.getCostB().getItem(),o.getCostB().getCount())).toList();
        if(rerolled || !signature.equals(lastOffers))rolls++;
        lastOffers=signature;
    }
    private static TradeGoal matched;
    private static boolean accepts(String id,int level,int cost){
        if(cost<=0)return false;
        for(var goal:tradeGoals)if(!goal.completed() && id.equals(goal.id()) && (level==0 || goal.level()==level)){
            best.merge(goal,cost,Math::min);
            if(goal.accepts(cost)){matched=goal;return true;}
        }
        return false;
    }
    private static int emeralds(ItemStack stack){
        return stack.is(Items.EMERALD)?stack.getCount():0;
    }
    static String match(MerchantOffer offer){
        matched=null;
        if(offer.isOutOfStock())return null;
        int cost=emeralds(offer.getCostA())+emeralds(offer.getCostB());
        var result=offer.getResult();
        String suffix=" / "+cost+" emerald"+(cost==1?"":"s");
        if(accepts("item:"+BuiltInRegistries.ITEM.getKey(result.getItem()),0,cost))
            return result.getHoverName().getString()+suffix;
        var stored=result.get(DataComponents.STORED_ENCHANTMENTS);
        if(stored!=null)for(var key:stored.keySet()){
            int level=stored.getLevel(key);
            if(accepts("enchant:"+key.getRegisteredName(),level,cost))
                return key.value().description().getString()+" "+level+suffix;
        }
        return null;
    }
    static void report(Minecraft mc,String msg){
        if(mc.player!=null)mc.gui.hud.setOverlayMessage(Component.literal("TradingBot  /  "+msg),false);
    }
    public static void start(Minecraft mc){
        if(!pendingTrades()){report(mc,"No pending targets");return;}
        run=LibrarianRun.nearest(mc);
        if(freeCursor() && mc.mouseHandler.isMouseGrabbed())mc.mouseHandler.releaseMouse();
        if(run==null){
            finished=System.nanoTime();
            if(Modules.VILLAGER.enabled)Mirage.toggle(Modules.VILLAGER);
            report(mc,"Stand near a novice librarian and its empty lectern");
        }
    }
    private static void inspect(MerchantScreen screen){
        if(screen!=seen){seen=screen;counted=false;found=null;unlock=0;}
        if(found!=null || screen.getMenu().getOffers().isEmpty())return;
        if(!counted){
            if(started==0 || finished!=0)reset();
            count(screen.getMenu().getOffers(),run!=null);
            counted=true;
        }
        for(var offer:screen.getMenu().getOffers()){
            String hit=match(offer);
            if(found==null)found=hit;
            if(hit!=null && tradeAutoDelete)markTrade(matched,true);
        }
        if(found!=null){
            finished=System.nanoTime();
            if(run!=null){
                run=null;
                unlock=0;
                if(Modules.VILLAGER.enabled)Mirage.toggle(Modules.VILLAGER);
            }else{
                unlock=finished+5_000_000_000L;
                if(tradeAutoDelete)com.corne.mirage.MirageConfig.save();
            }

        }
    }
    public static boolean matchedScreen(Object screen){return screen==seen && found!=null;}
    public static String banner(Object screen){
        if(!(screen instanceof MerchantScreen merchant))return null;
        if(!Mirage.active(Modules.VILLAGER) && !(screen==seen && found!=null && unlock==0))return null;
        inspect(merchant);
        if(found==null)return stats();
        long left=unlock-System.nanoTime();
        return "Found "+found+(left>0?"  /  Hold "+((left+999_999_999L)/1_000_000_000L)+"s":"  /  Trade to lock");
    }
    public static boolean locked(Object screen){
        return banner(screen)!=null && System.nanoTime()<unlock;
    }
    private record Row(ItemStack icon,String name){}
    private static final java.util.Map<TradeGoal,Row> rows=new java.util.HashMap<>();
    private static Row makeRow(TradeGoal goal){
        String id=goal.id().substring(goal.id().indexOf(':')+1);
        if(goal.id().startsWith("item:")){
            var stack=new ItemStack(BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id)));
            return new Row(stack,stack.getHoverName().getString());
        }
        String name=Component.translatable("enchantment."+id.replace(':','.')).getString();
        return new Row(new ItemStack(Items.ENCHANTED_BOOK),name);
    }
    public static void hud(net.minecraft.client.gui.GuiGraphicsExtractor g,Minecraft mc){
        if(tradeGoals.isEmpty() || started==0 || !Mirage.active(Modules.VILLAGER) || mc.gui.screen()!=null
                || (finished!=0 && System.nanoTime()-finished>5_000_000_000L))return;
        var font=mc.font;
        int accent=0xff000000|themeColor;
        int h=74+18*tradeGoals.size(),x=7,y=(g.guiHeight()-h)/2;
        int end=x+200;
        g.fill(x+1,y+2,end+1,y+h+2,0x60000000);
        g.fill(x,y,end,y+h,0xe912141d);
        g.fill(x,y,end,y+21,0xf4212430);
        g.fill(x,y,x+2,y+21,accent);
        g.item(new ItemStack(Items.LECTERN),x+5,y+2);
        g.text(font,run==null?"Trades":"Auto",x+25,y+6,0xffffffff,false);
        String time=stats();
        g.text(font,time,end-7-font.width(time),y+6,0xffd5d6e4,false);
        String status=run!=null?run.status():finished!=0?"Session ended":"Watching trades";
        g.text(font,status,x+7,y+26,0xfff1f2fa,false);
        if(run!=null){
            int phase=run.phase();
            g.text(font,phase==0?"Start":phase+" / 5",end-36,y+26,0xffc7c9d8,false);
            for(int i=0;i<5;i++){
                int left=x+7+i*38;
                g.fill(left,y+39,left+34,y+42,i<phase?accent:0xff414451);
            }
        }else g.fill(x+7,y+39,end-7,y+40,0xff414451);
        g.text(font,"Target",x+7,y+47,0xffb5b8ca,false);
        g.text(font,"Price",x+119,y+47,0xffb5b8ca,false);
        g.text(font,"Best",x+166,y+47,0xffb5b8ca,false);
        int line=y+58;
        for(var goal:tradeGoals){
            var row=rows.computeIfAbsent(goal,VillagerCycle::makeRow);
            String level=goal.id().startsWith("enchant:")?" "+goal.level():"";
            String name=font.plainSubstrByWidth(row.name(),90-font.width(level))+level;
            int cost=best.getOrDefault(goal.checked(false),0);
            g.fill(x+4,line,end-4,line+17,goal.accepts(cost)?0x66327357:0x12ffffff);
            if(goal.completed())com.corne.mirage.gui.TradeIcons.check(g,x+8,line+2);
            else g.item(row.icon(),x+6,line);
            g.text(font,name,x+24,line+4,0xfff0f1f8,false);
            g.text(font,(goal.exact()?"= ":"Max ")+goal.price(),x+119,line+4,0xffd5d6e4,false);
            g.text(font,goal.completed()?"Done":best(goal),x+170,line+4,goal.completed()?0xff88ffbb:cost==0?0xff9095a8:goal.accepts(cost)?0xff88ffbb:0xffffcf86,false);
            line+=18;
        }
        String hint=run==null?"Prices in emeralds":freeCursor()?"Cursor free  /  Esc to stop":"Esc to stop";
        g.text(font,hint,x+7,line+3,0xffc1c5d5,false);
    }
    public static boolean running(){
        return run!=null && tradeAuto && Mirage.active(Modules.VILLAGER);
    }
    public static boolean freeCursor(){
        return tradeNoFocus && running();
    }
    public static boolean cancel(){return cancel("Stopped");}
    private static boolean cancel(String reason){
        if(run==null)return false;
        var mc=Minecraft.getInstance();
        boolean released=freeCursor();
        var stopped=run;
        run=null;
        finished=System.nanoTime();
        stopped.restore();
        if(Modules.VILLAGER.enabled)Mirage.toggle(Modules.VILLAGER);
        if(released && mc.isWindowActive() && mc.gui.screen()==null && mc.player!=null)
            mc.mouseHandler.grabMouse();
        report(mc,reason);
        return true;
    }
    public static void frame(){
        if(run!=null && tradeAuto && Mirage.active(Modules.VILLAGER))run.frame();
    }
    public static boolean mining(){
        return run!=null && Mirage.active(Modules.VILLAGER) && tradeAuto && run.mining();
    }
    public static void tick(Minecraft mc){
        boolean active=mc.player!=null && mc.level!=null && Mirage.active(Modules.VILLAGER);
        if(active && mc.gui.screen() instanceof MerchantScreen screen)inspect(screen);
        else if(seen==null || seen!=mc.gui.screen() || unlock!=0){seen=null;found=null;unlock=0;}
        if(!active && started!=0 && finished==0)finished=System.nanoTime();
        if(run==null)return;
        if(!active || !tradeAuto || !pendingTrades()){run.restore();run=null;}
        else if(run.protectTool())cancel("Stopped at 1% durability. Repair or replace your tool.");
        else if(!run.advance()){finished=System.nanoTime();run=null;}
    }
}
