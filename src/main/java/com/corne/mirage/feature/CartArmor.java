package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.mixin.CarriedItemAccess;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

/** Temporary hotbar swaps for cart combos. The server explosion ends the equipment window. */
public final class CartArmor {
    private CartArmor(){}
    private static LocalPlayer owner;
    private static int restoreAt;
    private static boolean enabled(boolean crossbow){
        return crossbow ? MirageConfig.xbowBlastProt && Mirage.active(Modules.AUTO_XBOW)
                        : MirageConfig.cartBlastProt && Mirage.active(Modules.AUTO_CART);
    }
    private static final List<Swap> worn=new ArrayList<>(2);
    private static final List<Impact> waiting=new ArrayList<>();
    private record Impact(Vec3 center,int expires,boolean crossbow){}
    record Swap(EquipmentSlot slot,int index,int hotbar,ItemStack original,ItemStack spare){}

    private static int blastLevel(ItemStack stack){
        var ench=stack.getEnchantments();
        int level=0;
        for(var key:ench.keySet()){
            if(key.is(Enchantments.BINDING_CURSE))return -1;
            if(key.is(Enchantments.BLAST_PROTECTION))level=ench.getLevel(key);
        }
        return level;
    }

    static List<Swap> plan(LocalPlayer p,boolean crossbow){
        if(!(crossbow?MirageConfig.xbowBlastProt:MirageConfig.cartBlastProt)
                || p.containerMenu!=p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || !worn.isEmpty())return List.of();
        var result=new ArrayList<Swap>(2);
        // InventoryMenu's four armor slots are head, chest, legs and feet.
        consider(p,EquipmentSlot.LEGS,InventoryMenu.ARMOR_SLOT_START+2,result);
        consider(p,EquipmentSlot.FEET,InventoryMenu.ARMOR_SLOT_START+3,result);
        return result;
    }

    static boolean canUpgrade(int equipped,int candidate){
        return equipped>=0 && equipped<4 && candidate>equipped;
    }

    private static void consider(LocalPlayer p,EquipmentSlot slot,int index,List<Swap> result){
        var armor=p.inventoryMenu.getSlot(index);
        var original=armor.getItem();
        int best=blastLevel(original),chosen=-1;
        if(best<0 || !armor.mayPickup(p))return;
        for(int i=0;i<9;i++){
            var stack=p.getInventory().getItem(i);
            if(stack.isEmpty() || stack.getCount()!=1 || !armor.mayPlace(stack))continue;
            int level=blastLevel(stack);
            if(canUpgrade(best,level)){best=level;chosen=i;}
        }
        if(chosen>=0)result.add(new Swap(slot,index,chosen,original.copy(),p.getInventory().getItem(chosen).copy()));
    }

    // Compute the projected attributes on a copy. A lower-tier spare can lose armor or toughness.
    static double attribute(net.minecraft.world.entity.player.Player p,Holder<Attribute> key,List<Swap> plan){
        if(plan.isEmpty())return p.getAttributeValue(key);
        var copy=new AttributeInstance(key,ignored->{});
        copy.replaceFrom(p.getAttribute(key));
        for(var swap:plan){
            swap.original.forEachModifier(swap.slot,(attribute,modifier)->{
                if(key.equals(attribute))copy.removeModifier(modifier.id());
            });
            swap.spare.forEachModifier(swap.slot,(attribute,modifier)->{
                if(key.equals(attribute))copy.addOrUpdateTransientModifier(modifier);
            });
        }
        return copy.getValue();
    }

    static void equip(Minecraft mc,Vec3 center,boolean crossbow,java.util.function.IntConsumer select){
        var p=mc.player;
        if(!(crossbow?MirageConfig.xbowBlastProt:MirageConfig.cartBlastProt))return;
        for(var swap:plan(p,crossbow)){
            select.accept(swap.hotbar);
            // Container SWAP alone never tells the server which item is held.
            ((CarriedItemAccess)mc.gameMode).mirage$syncCarriedItem();
            mc.gameMode.handleContainerInput(p.inventoryMenu.containerId,swap.index,swap.hotbar,ContainerInput.SWAP,p);
            if(matches(p,swap))worn.add(swap);
        }
        if(!worn.isEmpty()){
            owner=p;
            restoreAt=p.tickCount+4;
            // AutoCart can still have up to 20 flight ticks left. Allow for a late packet or a missed arrow.
            waiting.add(new Impact(center,p.tickCount+(crossbow?20:MirageConfig.cartLead+20),crossbow));
        }
    }

    public static void explosion(Vec3 center){
        if(waiting.removeIf(impact->impact.center.distanceToSqr(center)<=1))
            restoreAt=Math.max(restoreAt,owner.tickCount+3);
    }

    static boolean sameArmor(ItemStack current,ItemStack spare){
        if(!ItemStack.isSameItem(current,spare))return false;
        var normalized=current.copy();
        normalized.setDamageValue(spare.getDamageValue());
        return ItemStack.isSameItemSameComponents(normalized,spare);
    }

    private static boolean matches(LocalPlayer p,Swap swap){
        var current=p.inventoryMenu.getSlot(swap.index).getItem();
        var saved=p.getInventory().getItem(swap.hotbar);
        return stillOurs(swap,current,saved);
    }

    static boolean stillOurs(Swap swap,ItemStack current,ItemStack saved){
        return ItemStack.isSameItemSameComponents(saved,swap.original) && sameArmor(current,swap.spare);
    }

    public static void tick(Minecraft mc){
        if(owner==null)return;
        var p=mc.player;
        if(owner!=p || mc.level!=p.level() || !p.isAlive()){
            owner=null;worn.clear();waiting.clear();return;
        }
        // Relinquish this piece permanently on a manual change, even if it is put back later.
        worn.removeIf(swap->!matches(p,swap));
        if(worn.isEmpty()){owner=null;waiting.clear();return;}
        waiting.removeIf(i->p.tickCount>=i.expires || !enabled(i.crossbow));
        boolean hold=p.tickCount<restoreAt && (enabled(true) || enabled(false));
        if(hold || !waiting.isEmpty() || mc.gameMode==null || p.isSpectator()
                || p.containerMenu!=p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty())return;
        for(var swap:worn){
            if(matches(p,swap) && p.inventoryMenu.getSlot(swap.index).mayPickup(p))
                mc.gameMode.handleContainerInput(p.inventoryMenu.containerId,swap.index,swap.hotbar,ContainerInput.SWAP,p);
        }
        worn.clear();owner=null;
    }
}
