package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.mixin.InventoryScreenAccess;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Items;

/** A single refill belongs to the exact hotbar slot used by a successful cart placement. */
public final class CartRestock {
    private static CartRestock pending;
    private final LocalPlayer owner;
    private final int hotbar,expires;
    private final boolean xbow;
    private InventoryScreen screen;
    private int source,swapTick;

    private CartRestock(LocalPlayer player,int slot,boolean crossbow){
        owner=player;
        hotbar=slot;
        xbow=crossbow;
        expires=player.tickCount+(xbow?MirageConfig.AutoSpeed.XBOW.timeout(100):0)+30;
    }

    private static boolean enabled(boolean xbow){
        return xbow ? MirageConfig.xbowRestock && Mirage.active(Modules.AUTO_XBOW)
                    : MirageConfig.cartRestock && Mirage.active(Modules.AUTO_CART);
    }

    static void used(LocalPlayer player,int slot,boolean crossbow){
        if(enabled(crossbow) && !player.getAbilities().instabuild && slot>=0 && slot<9)
            pending=new CartRestock(player,slot,crossbow);
    }

    public static void cancel(){
        var task=pending;
        pending=null;
        if(task==null || task.screen==null)return;
        var mc=Minecraft.getInstance();
        if(mc.player==task.owner && mc.gui.screen()==task.screen && task.owner.containerMenu==task.owner.inventoryMenu
                && task.owner.inventoryMenu.getCarried().isEmpty())task.screen.onClose();
    }

    // Runs after AutoTotem so a missing offhand gets priority.
    public static void tick(Minecraft mc){
        var task=pending;
        if(task!=null && !task.advance(mc))cancel();
    }

    private boolean spare(int index){
        return index>=InventoryMenu.INV_SLOT_START && index<InventoryMenu.INV_SLOT_END
                && owner.inventoryMenu.getSlot(index).getItem().is(Items.TNT_MINECART);
    }

    private boolean advance(Minecraft mc){
        var menu=owner.inventoryMenu;
        if(mc.player!=owner || mc.level!=owner.level() || mc.gameMode==null || !owner.isAlive()
                || owner.isSpectator() || !enabled(xbow) || owner.tickCount>expires || Freecam.active()
                || owner.containerMenu!=menu || !menu.getCarried().isEmpty() || !mc.isWindowActive())return false;
        var target=owner.getInventory().getItem(hotbar);
        if(screen!=null){
            if(mc.gui.screen()!=screen || !target.isEmpty() || !spare(source) || owner.isUsingItem())return false;
            if(owner.tickCount<swapTick)return true;
            var slot=menu.getSlot(source);
            ((InventoryScreenAccess)screen).mirage$clickSlot(slot,slot.index,hotbar,ContainerInput.SWAP);
            return false;
        }
        // Wait for consumption and let AutoXbow finish lighting and firing first.
        if(!target.isEmpty())return target.is(Items.TNT_MINECART);
        if(owner.isUsingItem() || AutoCombat.occupied(owner) || mc.gui.screen()!=null)return true;
        if(AutoTotem.nearest(this::spare,i->i)<0)return false;
        screen=new InventoryScreen(owner);
        mc.gui.setScreen(screen);
        if(mc.gui.screen()!=screen)return false;
        source=AutoTotem.aim(mc,screen,this::spare);
        swapTick=owner.tickCount+MirageConfig.AutoSpeed.TOTEM.duration(1);
        return source>=0;
    }
}
