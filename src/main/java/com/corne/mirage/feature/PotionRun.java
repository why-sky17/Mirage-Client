package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.feature.PotPlan.Effect;
import com.corne.mirage.mixin.InventoryScreenAccess;
import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import java.util.Arrays;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A single inventory transaction. Only undo swaps that still belong to this run. */
public final class PotionRun {
    private static PotionRun current;
    private record Turn(LocalPlayer owner,long start,long duration,float dy,float dx){
        CameraPose sample(long now){
            return CameraPose.easeOffset(owner.getYRot(),owner.getXRot(),dy,dx,now-start,duration);
        }
    }
    private static volatile Turn turn;
    private void face(float y,float x,long duration){
        long now=System.nanoTime();
        var prior=turn;
        var start=prior!=null && prior.owner==player?prior.sample(now):new CameraPose(player.getYRot(),player.getXRot());
        player.setYRot(y);player.setXRot(x);
        turn=new Turn(player,now,duration,start.yaw()-y,start.pitch()-x);
    }
    public static void camera(Minecraft mc,java.util.function.BiConsumer<Float,Float> rotate){
        var t=turn;
        if(t==null)return;
        long now=System.nanoTime();
        var p=mc.player;
        if(p!=t.owner || mc.getCameraEntity()!=p || mc.gui.screen()!=null || !mc.isWindowActive()
                || mc.options.getCameraType()!=net.minecraft.client.CameraType.FIRST_PERSON
                || p.isSleeping() || p.isPassenger() || Freecam.active() || now-t.start>=t.duration){
            if(turn==t)turn=null;
            return;
        }
        var shown=t.sample(now);
        rotate.accept(shown.yaw(),shown.pitch());
    }
    private enum Phase { LOAD, READY, MANUAL, THROW, SETTLE, RESTORE }
    private final LocalPlayer player;
    private final Module action;
    private final int original,interval,swapTicks;
    private final boolean manual,above;
    private final int[] from;
    private final ItemStack[] previous=new ItemStack[9], pot=new ItemStack[9];
    private final boolean[] borrowed=new boolean[9];
    private Phase phase=Phase.LOAD;
    private InventoryScreen screen;
    private int index,next,last=-1,deadline;
    private float oldPitch,oldYaw,pitch,yaw;
    private boolean aimed,skipped;
    private String missing="";

    private PotionRun(LocalPlayer p,Module m,int[] sources){
        player=p;action=m;from=sources;
        original=p.getInventory().getSelectedSlot();
        manual=m==Modules.HP_POT && !MirageConfig.pots.auto;
        above=m==Modules.BUFF_POT && MirageConfig.pots.above;
        interval=m==Modules.HP_POT?MirageConfig.pots.hpInterval:MirageConfig.pots.interval;
        swapTicks=PotPlan.swapTicks(interval);
        for(int i=0;i<9;i++)if(from[i]>=0){
            previous[i]=item(i).copy();
            pot[i]=item(from[i]).copy();
        }
    }

    private ItemStack item(int slot){return player.getInventory().getItem(slot);}
    private static String potionId(ItemStack stack){
        if(!stack.is(Items.SPLASH_POTION))return "";
        var contents=stack.get(DataComponents.POTION_CONTENTS);
        if(contents==null || contents.potion().isEmpty())return "";
        String id=contents.potion().get().getRegisteredName();
        if(!id.startsWith("minecraft:"))return "";
        return id.substring(10);
    }
    private static Effect effect(ItemStack stack){
        return switch(potionId(stack).replaceFirst("^(strong_|long_)","")){
            case "healing" -> Effect.HEAL;
            case "swiftness" -> Effect.SPEED;
            case "strength" -> Effect.STRENGTH;
            case "fire_resistance" -> Effect.FIRE_RESISTANCE;
            case "regeneration" -> Effect.REGENERATION;
            case "leaping" -> Effect.LEAPING;
            case "water_breathing" -> Effect.WATER_BREATHING;
            case "night_vision" -> Effect.NIGHT_VISION;
            case "invisibility" -> Effect.INVISIBILITY;
            case "slow_falling" -> Effect.SLOW_FALLING;
            case "turtle_master" -> Effect.TURTLE_MASTER;
            default -> Effect.NONE;
        };
    }
    private static boolean active(LocalPlayer p,Effect effect){
        return switch(effect){
            case SPEED -> p.hasEffect(MobEffects.SPEED);
            case STRENGTH -> p.hasEffect(MobEffects.STRENGTH);
            case FIRE_RESISTANCE -> p.hasEffect(MobEffects.FIRE_RESISTANCE);
            case REGENERATION -> p.hasEffect(MobEffects.REGENERATION);
            case LEAPING -> p.hasEffect(MobEffects.JUMP_BOOST);
            case WATER_BREATHING -> p.hasEffect(MobEffects.WATER_BREATHING);
            case NIGHT_VISION -> p.hasEffect(MobEffects.NIGHT_VISION);
            case INVISIBILITY -> p.hasEffect(MobEffects.INVISIBILITY);
            case SLOW_FALLING -> p.hasEffect(MobEffects.SLOW_FALLING);
            case TURTLE_MASTER -> p.hasEffect(MobEffects.RESISTANCE) && p.hasEffect(MobEffects.SLOWNESS);
            case NONE,HEAL -> false;
        };
    }
    private static void message(Minecraft mc,String text){mc.gui.hud.setOverlayMessage(Component.literal(text),false);}
    public static boolean running(Module m){return current!=null && current.action==m;}
    public static boolean busy(){return current!=null && current.phase!=Phase.MANUAL;}
    public static void play(Module m){
        var mc=Minecraft.getInstance();
        var p=mc.player;
        if(p==null || mc.gameMode==null || !Mirage.cheatsActive() || Modules.locked(m))return;
        if(current!=null){
            if(running(m))current.restore();
            else message(mc,"Finish "+current.action.name+" first");
            return;
        }
        if(p.containerMenu!=p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty() || p.isUsingItem()
                || AutoCombat.occupied(p) || Freecam.active() || p.isSpectator()){
            message(mc,"Finish your current action first");return;
        }
        var wanted=m==Modules.HP_POT?MirageConfig.pots.hp:MirageConfig.pots.buffs;
        if(Arrays.stream(wanted).allMatch(e->e==Effect.NONE)){message(mc,"Right-click "+m.name+" to choose slots");return;}
        if(m==Modules.HP_POT && !MirageConfig.pots.allowsHeal(p.getHealth())){
            message(mc,"HPPot only runs below "+MirageConfig.pots.hpBelow+" HP");return;
        }
        if(m==Modules.BUFF_POT){
            wanted=MirageConfig.pots.neededBuffs(e->active(p,e));
            if(Arrays.stream(wanted).allMatch(e->e==Effect.NONE)){
                message(mc,"BuffPot: All selected effects are active");return;
            }
        }
        var types=m==Modules.HP_POT?MirageConfig.pots.hpType:MirageConfig.pots.buffType;
        var sources=PotPlan.sources(wanted,types,i->effect(p.getInventory().getItem(i)),
                i->PotPlan.Variant.type(potionId(p.getInventory().getItem(i))),m==Modules.BUFF_POT);
        if(sources==null){message(mc,m.name+" needs more matching splash potions in your inventory");return;}
        var missing=new java.util.StringJoiner(", ");
        for(int i=0;i<9;i++)if(wanted[i]!=Effect.NONE && sources[i]<0)
            missing.add(wanted[i].name().toLowerCase(java.util.Locale.ROOT).replace('_',' ')+" "+types[i].label);
        if(Arrays.stream(sources).noneMatch(i->i>=0)){message(mc,"Missing splash potions: "+missing);return;}
        current=new PotionRun(p,m,sources);
        current.missing=missing.toString();
    }
    public static void cancel(){
        if(current==null)return;
        current.release();
        current.close();
        current=null;
    }
    // Keep inventory work separate from use input. A scheduled throw can only
    // run in the input pass, after checking that the player still owns the slot.
    public static void input(Minecraft mc){advance(mc,true);}
    public static void tick(Minecraft mc){advance(mc,false);}
    private static void advance(Minecraft mc,boolean input){
        var run=current;
        if(run==null || input!=(run.phase==Phase.THROW))return;
        var p=mc.player;
        if(p!=run.player || p.level()!=mc.level || !p.isAlive() || p.isSpectator() || mc.gameMode==null
                || !Mirage.cheatsActive() || Modules.locked(run.action) || Freecam.active()){cancel();return;}
        if(run.screen!=null && mc.gui.screen()!=run.screen){
            run.screen=null;
            if(run.phase==Phase.RESTORE){message(mc,"Potion restore interrupted. Check your inventory.");cancel();return;}
            run.restore();
        }
        if(!mc.isWindowActive() || p.containerMenu!=p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || mc.gui.screen()!=run.screen || p.isUsingItem()){
            if(run.phase!=Phase.MANUAL && run.phase!=Phase.RESTORE)run.restore();
            return;
        }
        if(p.tickCount>=run.next)run.step(mc);
    }
    private int settle(){return 1+AutoPlan.latencyTicks(AutoPlan.ping(player));}
    private void close(){
        if(screen!=null && Minecraft.getInstance().gui.screen()==screen && player.inventoryMenu.getCarried().isEmpty())screen.onClose();
        screen=null;
    }
    private void release(){
        if(last>=0 && player.getInventory().getSelectedSlot()==last)player.getInventory().setSelectedSlot(original);
        last=-1;
        if(aimed && player.getXRot()==pitch && player.getYRot()==yaw){
            face(oldYaw,oldPitch,130_000_000L);
        }
        aimed=false;
    }
    private void restore(){
        release();
        phase=Phase.RESTORE;index=0;next=player.tickCount+settle();
    }
    private void swap(Minecraft mc){
        boolean back=phase==Phase.RESTORE;
        while(index<9 && (back?!borrowed[index]:(from[index]<0 || from[index]==index)))index++;
        if(index==9){
            close();
            if(back){
                if(skipped)message(mc,"Changed slots left untouched. Check your inventory.");
                else if(!missing.isEmpty())message(mc,"Skipped missing buffs: "+missing);
                current=null;
            }else{
                phase=Phase.READY;index=0;next=player.tickCount+settle();
            }
            return;
        }
        if(screen==null){
            screen=new InventoryScreen(player);
            mc.gui.setScreen(screen);
            next=player.tickCount+swapTicks;
            return;
        }
        int i=index++,src=from[i];
        if(back){
            if(!ItemStack.matches(item(src),previous[i]) || !(item(i).isEmpty() || ItemStack.matches(item(i),pot[i]))){
                skipped=true;return;
            }
        }else if(!ItemStack.matches(item(src),pot[i]) || !ItemStack.matches(item(i),previous[i])){
            skipped=true;restore();return;
        }
        var slot=player.inventoryMenu.getSlot(src<9?36+src:src);
        ((InventoryScreenAccess)screen).mirage$clickSlot(slot,slot.index,i,ContainerInput.SWAP);
        borrowed[i]=!back;
        next=player.tickCount+swapTicks;
    }
    private void aim(){
        oldPitch=player.getXRot();oldYaw=player.getYRot();
        yaw=oldYaw;pitch=above?-90:90;
        if(action==Modules.HP_POT){
            double closest=16;
            for(var other:player.level().players()){
                if(other==player || !other.isAlive() || other.isSpectator() || player.isAlliedTo(other))continue;
                double d=player.distanceToSqr(other);
                if(d>=closest || d<.001)continue;
                closest=d;
                yaw=CameraPose.awayYaw(oldYaw,other.getX()-player.getX(),other.getZ()-player.getZ());
                pitch=76;
            }
        }
        face(yaw,pitch,145_000_000L);aimed=true;
    }
    private void step(Minecraft mc){
        int now=player.tickCount;
        switch(phase){
            case LOAD,RESTORE -> swap(mc);
            case READY -> {
                for(int i=0;i<9;i++)if(from[i]>=0 && !ItemStack.matches(item(i),pot[i])){
                    message(mc,"Potion load changed. Stopping.");restore();return;
                }
                if(manual){phase=Phase.MANUAL;message(mc,"HPPot ready. Throw your potions or press again to return them.");}
                else {aim();phase=Phase.THROW;next=now+swapTicks;}
            }
            case MANUAL -> {
                for(int i=0;i<9;i++)if(from[i]>=0 && ItemStack.matches(item(i),pot[i]))return;
                restore();
            }
            case THROW -> {
                var t=turn;
                if(last<0 && t!=null && t.owner==player && System.nanoTime()-t.start<t.duration)return;
                while(index<9 && (from[index]<0 || action==Modules.BUFF_POT && MirageConfig.pots.skipActive
                        && active(player,effect(pot[index]))))index++;
                if(index==9){release();phase=Phase.SETTLE;deadline=now+settle()+8;return;}
                if(player.getInventory().getSelectedSlot()!=(last<0?original:last) || mc.options.keyUse.isDown()
                        || !ItemStack.matches(item(index),pot[index]) || Math.abs(player.getXRot()-pitch)>4
                        || Math.abs(player.getYRot()-yaw)>8){restore();return;}
                player.getInventory().setSelectedSlot(index);
                last=index++;
                var result=mc.gameMode.useItem(player,InteractionHand.MAIN_HAND);
                if(!result.consumesAction()){message(mc,"Potion use blocked");restore();return;}
                var p=player;
                var animation = p.getMainHandItem().getAttackAnimation();
                p.swing(InteractionHand.MAIN_HAND, animation, false);
                next=now+(index<9 && Arrays.stream(from,index,9).anyMatch(i->i>=0)?interval:1);
            }
            case SETTLE -> {
                var t=turn;
                if(t!=null && t.owner==player && System.nanoTime()-t.start<t.duration)return;
                for(int i=0;i<9;i++)if(from[i]>=0 && ItemStack.matches(item(i),pot[i]) && now<deadline)return;
                restore();
            }
        }
    }
}
