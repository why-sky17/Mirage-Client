package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/** Select a Breach mace before vanilla synchronizes the attack. Never move the sword. */
public record BreachSwap(LocalPlayer owner, int source, int selected, int mace, ItemStack sword, ItemStack borrowed, long start) {
	private static BreachSwap pending;

	public static BreachSwap begin(Player attacker, Entity target) {
		if (pending != null || !Mirage.active(Modules.BREACH_SWAP) || !(attacker instanceof LocalPlayer p)
				|| !(target instanceof LivingEntity) || target == p || !target.isAlive()
				|| !p.isAlive() || p.isSpectator() || p.isUsingItem() || !Combat.isSword(p.getMainHandItem())) return null;
		var mc = Minecraft.getInstance();
		if (mc.player != p || mc.gameMode == null || mc.gui.screen() != null
				|| p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return null;

		var inv = p.getInventory();
		int selected = inv.getSelectedSlot();
		int mace = -1, source = -1;
		for (int i=0; i<9; i++) {
			if (breach(inv.getItem(i))) { mace = i; break; }
		}
		if (mace < 0) {
			source = find(p.inventoryMenu, InventoryMenu.INV_SLOT_START, InventoryMenu.INV_SLOT_END);
			if (source < 0 && breach(p.getOffhandItem())) source = InventoryMenu.SHIELD_SLOT;
			if (source < 0) return null;
			// Only borrow an empty slot. Never displace another hotbar item.
			for (int i=0; i<9; i++) if (inv.getItem(i).isEmpty()) { mace = i; break; }
			if (mace < 0) return null;
		}
		var borrowed = source < 0 ? inv.getItem(mace) : p.inventoryMenu.getSlot(source).getItem();
		var swap = new BreachSwap(p, source, selected, mace, p.getMainHandItem().copy(), borrowed.copy(), System.nanoTime());
		if (source >= 0) swap.exchange(mc);
		if (!breach(inv.getItem(mace))) return null;
		inv.setSelectedSlot(mace);
		return swap;
	}

	// Vanilla rejects sprinting criticals. Leave ordinary movement alone outside a charged descent.
	static boolean fallingStrike(Minecraft mc, LocalPlayer p) {
		if (!Mirage.active(Modules.BREACH_SWAP) || mc.gui.screen()!=null || p.isUsingItem()
				|| p.onGround() || p.getDeltaMovement().y>=0 || p.isPassenger() || p.isInWater()
				|| p.onClimbable() || p.getAbilities().flying || p.isFallFlying() || p.isSpectator()
				|| p.getAttackStrengthScale(.5f)<=.9f || !Combat.isSword(p.getMainHandItem())
				|| !(mc.crosshairPickEntity instanceof LivingEntity target) || !target.isAlive()
				|| p.containerMenu!=p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return false;
		boolean free=false;
		for(int i=0;i<9;i++){
			var stack=p.getInventory().getItem(i);
			if(breach(stack))return true;
			free |= stack.isEmpty();
		}
		return free && (breach(p.getOffhandItem()) ||
			find(p.inventoryMenu, InventoryMenu.INV_SLOT_START, InventoryMenu.INV_SLOT_END)>=0);
	}

	private static int find(InventoryMenu menu, int start, int end) {
		for (int i = start; i < end; i++) if (breach(menu.getSlot(i).getItem())) return i;
		return -1;
	}

	static boolean breach(ItemStack stack) {
		return stack.is(Items.MACE) && stack.getEnchantments().keySet().stream().anyMatch(e -> e.is(Enchantments.BREACH));
	}

	private void exchange(Minecraft mc) {
		mc.gameMode.handleContainerInput(owner.inventoryMenu.containerId, source, mace, ContainerInput.SWAP, owner);
	}

	public void scheduleReturn() {
		pending = this;
		if (MirageConfig.maceHoldMs == 0) tick(Minecraft.getInstance());
	}

	public static void tick(Minecraft mc) {
		var swap = pending;
		if (swap == null) return;
		var p = mc.player;
		if (p != swap.owner || mc.level != p.level() || !p.isAlive() || p.isSpectator()) {
			pending = null;
			return;
		}
		var inv = p.getInventory();
		if (inv.getSelectedSlot() == swap.mace && ItemStack.matches(swap.sword, inv.getItem(swap.selected))) {
			if (Mirage.active(Modules.BREACH_SWAP)
					&& System.nanoTime() - swap.start < MirageConfig.maceHoldMs * 1_000_000L) return;
			inv.setSelectedSlot(swap.selected);
		}
		if (swap.source >= 0) {
			if (mc.gameMode == null || p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return;
			var held = inv.getItem(swap.mace);
			if (breach(held) && p.inventoryMenu.getSlot(swap.source).getItem().isEmpty()) {
				var expected = swap.borrowed.copy();
				expected.setDamageValue(held.getDamageValue());
				if (ItemStack.matches(expected, held)) swap.exchange(mc);
			}
		}
		pending = null;
	}
}
