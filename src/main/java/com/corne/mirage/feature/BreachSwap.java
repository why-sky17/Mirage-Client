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

/** Borrow a Breach mace for one vanilla attack, keeping the selected hotbar index intact. */
public record BreachSwap(LocalPlayer owner, int source, int selected, ItemStack sword, int start) {
	private static BreachSwap pending;

	public static BreachSwap begin(Player attacker, Entity target) {
		if (pending != null || !Mirage.active(Modules.BREACH_SWAP) || !(attacker instanceof LocalPlayer p)
				|| !(target instanceof LivingEntity) || target == p || !target.isAlive()
				|| !p.isAlive() || p.isSpectator() || p.isUsingItem() || !Combat.isSword(p.getMainHandItem())) return null;
		var mc = Minecraft.getInstance();
		if (mc.player != p || mc.gameMode == null || mc.gui.screen() != null
				|| p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return null;

		int source = find(p.inventoryMenu, InventoryMenu.USE_ROW_SLOT_START, InventoryMenu.USE_ROW_SLOT_END);
		if (source < 0) source = find(p.inventoryMenu, InventoryMenu.INV_SLOT_START, InventoryMenu.INV_SLOT_END);
		if (source < 0 && breach(p.getOffhandItem())) source = InventoryMenu.SHIELD_SLOT;
		if (source < 0) return null;
		var swap = new BreachSwap(p, source, p.getInventory().getSelectedSlot(), p.getMainHandItem().copy(), p.tickCount);
		swap.exchange(mc);
		return swap;
	}

	private static int find(InventoryMenu menu, int start, int end) {
		for (int i = start; i < end; i++) if (breach(menu.getSlot(i).getItem())) return i;
		return -1;
	}

	static boolean breach(ItemStack stack) {
		return stack.is(Items.MACE) && stack.getEnchantments().keySet().stream().anyMatch(e -> e.is(Enchantments.BREACH));
	}

	private void exchange(Minecraft mc) {
		mc.gameMode.handleContainerInput(owner.inventoryMenu.containerId, source, selected, ContainerInput.SWAP, owner);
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
		if (Mirage.active(Modules.BREACH_SWAP)
				&& p.tickCount - swap.start < MirageConfig.maceHoldMs / MirageConfig.SWAP_TICK_MS) return;
		// Defer while another container owns the slots or the cursor is carrying an item.
		if (mc.gameMode == null || p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return;
		pending = null;
		swap.restore(mc);
	}

	private void restore(Minecraft mc) {
		if (!ItemStack.matches(sword, owner.inventoryMenu.getSlot(source).getItem())) return;
		// If the mace broke, swap the sword back into the now-empty slot.
		var held = owner.getInventory().getItem(selected);
		if (held.isEmpty() || breach(held)) exchange(mc);
	}
}
