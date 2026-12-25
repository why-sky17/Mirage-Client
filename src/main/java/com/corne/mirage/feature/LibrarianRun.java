package com.corne.mirage.feature;

import com.corne.mirage.mixin.VillageUseAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;
import net.minecraft.world.InteractionHand;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.phys.*;
import java.util.Comparator;

/** One explicit run, one fixed pair. All uses require a real crosshair hit. */
final class LibrarianRun {
    private enum Step { LOOK, OFFERS, BREAK, PICKUP, PLACE, CONFIRM, JOB }
    private final Minecraft mc;
    private final LocalPlayer player;
    private final Villager villager;
    private final BlockPos desk;
    private final int original;
    private Step step=Step.LOOK;
    private int age,selected,storage=-1;
    private static final int OFFHAND=45;
    private InteractionHand placementHand=InteractionHand.MAIN_HAND;
    private boolean lostJob,settled,rerolling;
    private long turnStart;
    private float fromYaw,fromPitch,deltaYaw,deltaPitch;
    private int duration;

    private LibrarianRun(Minecraft game,Villager v,BlockPos pos){
        mc=game;player=game.player;villager=v;desk=pos;
        var inventory=player.getInventory();
        original=selected=toolSlot(inventory.getSelectedSlot(),i->inventory.getItem(i).is(h->h.is(ItemTags.AXES)));
        inventory.setSelectedSlot(selected);
    }
    private static boolean librarian(Villager v){
        var data=v.getVillagerData();
        return data.level()==1 && data.profession().is(VillagerProfession.LIBRARIAN);
    }
    static LibrarianRun nearest(Minecraft mc){
        var p=mc.player;
        if(p==null || mc.level==null || !p.isLocalPlayer() || p.isCreative() || p.isSpectator())return null;
        var v=mc.level.getEntitiesOfClass(Villager.class,p.getBoundingBox().inflate(p.entityInteractionRange()),
            it->it.isAlive() && !it.isBaby() && librarian(it) && p.hasLineOfSight(it)
                && it.getBoundingBox().distanceToSqr(p.getEyePosition())<=Math.pow(p.entityInteractionRange(),2))
            .stream().min(Comparator.comparingDouble(it->p.distanceToSqr(it))).orElse(null);
        if(v==null)return null;
        BlockPos best=null;
        double distance=Double.MAX_VALUE;
        for(var pos:BlockPos.betweenClosed(v.blockPosition().offset(-2,-1,-2),v.blockPosition().offset(2,1,2))){
            double d=Vec3.atCenterOf(pos).distanceToSqr(v.position());
            if(d>=distance || Vec3.atCenterOf(pos).distanceTo(p.getEyePosition())>p.blockInteractionRange())continue;
            var state=mc.level.getBlockState(pos);
            if(!state.is(Blocks.LECTERN) || state.getValue(LecternBlock.HAS_BOOK))continue;
            if(!mc.level.getBlockState(pos.below()).isFaceSturdy(mc.level,pos.below(),Direction.UP))continue;
            best=pos.immutable();distance=d;
        }
        return best==null?null:new LibrarianRun(mc,v,best);
    }
    private boolean emptyDesk(){
        var s=player.level().getBlockState(desk);
        return s.is(Blocks.LECTERN) && !s.getValue(LecternBlock.HAS_BOOK);
    }
    static boolean lowDurability(net.minecraft.world.item.ItemStack tool){
        if(!tool.isDamageableItem())return false;
        int max=tool.getMaxDamage();
        // Round up so even short-lived tools keep at least one use.
        return max-tool.getDamageValue()<=(max+99L)/100;
    }
    boolean protectTool(){
        return mc.player==player && player.getInventory().getSelectedSlot()==selected
                && lowDurability(player.getMainHandItem());
    }
    boolean mining(){
        return step==Step.BREAK && settled && mc.player==player && mc.gui.screen()==null
                && !protectTool() && !player.isShiftKeyDown() && emptyDesk() && librarian(villager)
                && mc.hitResult instanceof BlockHitResult b && b.getType()==HitResult.Type.BLOCK && b.getBlockPos().equals(desk);
    }
    // Advance actual player look angles on frames and ticks. Wait for a fresh pick
    // after the turn instead of manufacturing an interaction at a hidden coordinate.
    void frame(){
        if(turnStart==0 || mc.player!=player || mc.gui.screen()!=null
                || player.isShiftKeyDown() || Freecam.active())return;
        float t=AutoPlan.travel((System.nanoTime()-turnStart)/1_000_000L,duration);
        player.setYRot(fromYaw+deltaYaw*t);
        player.setXRot(fromPitch+deltaPitch*t);
        if(t==1)turnStart=0;
    }
    private boolean look(Vec3 target){
        frame();
        if(turnStart!=0)return false;
        var d=target.subtract(player.getEyePosition());
        fromYaw=player.getYRot();fromPitch=player.getXRot();
        deltaYaw=net.minecraft.util.Mth.wrapDegrees((float)Math.toDegrees(Math.atan2(-d.x,d.z))-fromYaw);
        deltaPitch=(float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z)))-fromPitch;
        double angle=Math.hypot(deltaYaw,deltaPitch);
        if(angle>1.5){
            duration=(int)Math.min(540,110+3*angle);
            turnStart=System.nanoTime();
            settled=false;
            return false;
        }
        boolean ready=settled;
        settled=true;
        return ready;
    }
    private void next(Step value){step=value;age=0;turnStart=0;settled=false;}
    static int toolSlot(int selected,java.util.function.IntPredicate axe){
        if(axe.test(selected))return selected;
        for(int i=0;i<9;i++)if(axe.test(i))return i;
        return selected;
    }
    // Slot 45 is only a placement source. Never pass it to an inventory swap.
    static int lecternSlot(int selected,java.util.function.IntFunction<net.minecraft.world.item.ItemStack> stack){
        if(stack.apply(OFFHAND).is(Items.LECTERN))return OFFHAND;
        if(stack.apply(selected).is(Items.LECTERN))return selected;
        for(int i=0;i<36;i++)if(stack.apply(i).is(Items.LECTERN))return i;
        return -1;
    }
    private int lecternSlot(){
        var inv=player.getInventory();
        return lecternSlot(selected,i->i==OFFHAND?player.getOffhandItem():inv.getItem(i));
    }
    private boolean selectDesk(int slot){
        placementHand=slot==OFFHAND?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND;
        if(placementHand==InteractionHand.OFF_HAND)return player.getOffhandItem().is(Items.LECTERN);
        if(slot<0 || slot>=36)return false;
        if(slot<9)player.getInventory().setSelectedSlot(selected=slot);
        else{
            storage=slot;
            mc.gameMode.handleContainerInput(player.inventoryMenu.containerId,slot,selected,ContainerInput.SWAP,player);
        }
        return player.getMainHandItem().is(Items.LECTERN);
    }
    void restore(){
        if(mc.player!=player || mc.gameMode==null || player.containerMenu!=player.inventoryMenu)return;
        var inv=player.getInventory();
        if(storage>=9 && storage<36 && (inv.getItem(selected).isEmpty() || inv.getItem(selected).is(Items.LECTERN)))
            mc.gameMode.handleContainerInput(player.inventoryMenu.containerId,storage,selected,ContainerInput.SWAP,player);
        storage=-1;
        if(inv.getSelectedSlot()==selected)inv.setSelectedSlot(original);
        selected=original;
    }
    private boolean stop(String reason){
        restore();
        VillagerCycle.report(mc,reason);
        return false;
    }
    boolean advance(){
        if(mc.player!=player || mc.level!=villager.level() || mc.gameMode==null)return false;
        if(!player.isAlive() || player.isShiftKeyDown() || player.isCreative() || player.isSpectator()
                || Freecam.active() || player.getInventory().getSelectedSlot()!=selected
                || !villager.isAlive() || player.distanceToSqr(villager)>25
                || mc.gui.screen()!=null && !(step==Step.OFFERS && mc.gui.screen() instanceof MerchantScreen))
            return stop("Stopped");
        if(++age>switch(step){case JOB,PICKUP->400;case BREAK->180;default->80;})
            return stop(switch(step){
                case JOB->"No new job. Check work hours and lectern access";
                case PICKUP->lecternSlot()<0?"Pick up the lectern and restart":"Job unchanged. Check the lectern";
                case PLACE->"Cannot aim at the top of the block below the lectern";
                case CONFIRM->"Placement failed. Check the lectern space";
                default->"Timed out. Check reach and line of sight";
            });
        if(step!=Step.OFFERS && (player.containerMenu!=player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()))
            return stop("Inventory busy");
        switch(step){
            case LOOK->{
                if(!librarian(villager) || !emptyDesk())return stop("Target changed");
                if(!look(villager.getBoundingBox().getCenter()))break;
                if(age>=3 && mc.hitResult instanceof EntityHitResult hit && hit.getEntity()==villager){
                    next(Step.OFFERS);
                    ((VillageUseAccess)mc).mirage$useTarget();
                }
            }
            case OFFERS->{
                if(!(mc.gui.screen() instanceof MerchantScreen screen))break;
                var menu=screen.getMenu();
                if(menu.getOffers().isEmpty())break;
                // The matcher runs before advance. A match never reaches this branch.
                if(menu.getTraderLevel()!=1 || menu.getTraderXp()!=0 || menu.getOffers().stream().anyMatch(o->o.getUses()>0))
                    return stop("Trades locked. Choose an untraded librarian");
                if(!menu.getCarried().isEmpty() || !menu.getSlot(0).getItem().isEmpty() || !menu.getSlot(1).getItem().isEmpty())
                    return stop("Trade in progress");
                if(player.getInventory().getFreeSlot()<0 && lecternSlot()<0)return stop("Free a slot for the lectern");
                rerolling=true;
                screen.onClose();
                lostJob=false;
                next(Step.BREAK);
            }
            case BREAK->{
                if(player.level().getBlockState(desk).isAir()){
                    lostJob=villager.getVillagerData().profession().is(VillagerProfession.NONE);
                    next(Step.PICKUP);break;
                }
                if(!emptyDesk() || !librarian(villager))return stop("Lectern or librarian changed");
                look(Vec3.atCenterOf(desk));
            }
            case PICKUP->{
                if(!player.level().getBlockState(desk).isAir())return stop("Lectern space occupied");
                lostJob|=villager.getVillagerData().profession().is(VillagerProfession.NONE);
                // A merged stack, offhand pickup or spare is usable even without a count delta.
                int slot=lecternSlot();
                if(slot>=0 && (lostJob || age>=60)){
                    if(!selectDesk(slot))return stop("No lectern in inventory");
                    next(Step.PLACE);
                }
            }
            case PLACE->{
                if(!player.level().getBlockState(desk).isAir() || !player.getItemInHand(placementHand).is(Items.LECTERN))
                    return stop("Cannot replace lectern");
                if(!look(Vec3.atBottomCenterOf(desk).add(0,-.01,0)))break;
                if(age>=2 && mc.hitResult instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK
                        && hit.getBlockPos().equals(desk.below()) && hit.getDirection()==Direction.UP){
                    if(placementHand==InteractionHand.OFF_HAND){
                        // Vanilla tries the axe first, which can strip the support before placing.
                        var animation = player.getOffhandItem().getAttackAnimation();
                        if(!mc.gameMode.useItemOn(player,InteractionHand.OFF_HAND,hit).consumesAction())
                            return stop("Offhand placement failed");
                        player.swing(InteractionHand.OFF_HAND, animation, false);
                    }else ((VillageUseAccess)mc).mirage$useTarget();
                    next(Step.CONFIRM);
                }
            }
            case CONFIRM->{
                if(age>=3 && emptyDesk()){
                    restore();
                    if(!lostJob)return stop("Job unchanged. Check the lectern");
                    next(Step.JOB);
                }
            }
            case JOB->{
                if(!emptyDesk())return stop("Lectern changed");
                if(librarian(villager))next(Step.LOOK);
            }
        }
        return true;
    }
    int phase(){
        return switch(step){
            case BREAK->1;
            case PICKUP->2;
            case PLACE,CONFIRM->3;
            case JOB->4;
            case LOOK,OFFERS->rerolling?5:0;
        };
    }
    String status(){
        return switch(step){
            case PICKUP->lecternSlot()<0?"Waiting for pickup":"Waiting for job reset";
            case PLACE->"Aiming at lectern base";
            case CONFIRM->"Waiting for placement";
            case BREAK->"Breaking lectern";
            case JOB->"Waiting for librarian";
            case LOOK->"Facing librarian";
            case OFFERS->"Checking offers";
        };
    }
}
