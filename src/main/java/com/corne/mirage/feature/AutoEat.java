package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Start normal item use and keep it active only while this meal is in progress. */
public final class AutoEat {
	private AutoEat() {}
	private record Meal(LocalPlayer owner, int selected, int source, ItemStack previous, ItemStack food, int start) {}
	private static Meal meal;
	private static int cooldown;

	static boolean hungry(int hunger, int threshold) {
		return hunger < 20 && hunger <= threshold;
	}

	private static boolean suitable(ItemStack stack) {
		var food = stack.get(DataComponents.FOOD);
		var use = stack.get(DataComponents.CONSUMABLE);
		return food != null && food.nutrition() > 0 && use != null && use.onConsumeEffects().isEmpty()
				&& !stack.is(Items.GOLDEN_APPLE) && !stack.is(Items.ENCHANTED_GOLDEN_APPLE)
				&& !stack.is(Items.CHORUS_FRUIT) && !stack.is(Items.SUSPICIOUS_STEW)
				&& !stack.has(DataComponents.USE_REMAINDER);
	}

	private static void swap(Minecraft mc, Meal m) {
		mc.gameMode.handleContainerInput(m.owner.inventoryMenu.containerId, m.source, m.selected, ContainerInput.SWAP, m.owner);
	}

	public static boolean eating(LocalPlayer p) {
		var m = meal;
		return m != null && m.owner == p && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND
				&& p.getInventory().getSelectedSlot() == (m.source < 9 ? m.source : m.selected)
				&& ItemStack.isSameItemSameComponents(p.getUseItem(), m.food)
                && ItemStack.isSameItemSameComponents(p.getMainHandItem(), m.food);
	}

	public static void tick(Minecraft mc) {
		var p = mc.player;
		if (p == null || mc.level == null || mc.gameMode == null || !p.isAlive() || p.isSpectator()
				|| (meal != null && meal.owner != p)) {
			meal = null;
			cooldown = 0;
			return;
		}
		var inv = p.getInventory();
		boolean available = p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty();
		boolean active = Mirage.active(Modules.AUTO_EAT) && !p.getAbilities().instabuild && mc.gui.screen() == null
				&& mc.isWindowActive() && !mc.options.keyAttack.isDown() && !Freecam.active();
		if (meal != null) {
			var m = meal;
			if (eating(p)) {
				if (active && available && p.tickCount - m.start < 80) return;
				meal = null;
				mc.gameMode.releaseUsingItem(p);
			}
			if (!available) { meal = m; return; }
			meal = null;
			if (m.source < 9) {
				if (inv.getSelectedSlot() == m.source) inv.setSelectedSlot(m.selected);
			} else if (ItemStack.matches(inv.getItem(m.source), m.previous)
					&& (inv.getItem(m.selected).isEmpty() || ItemStack.isSameItemSameComponents(inv.getItem(m.selected), m.food))) {
				swap(mc, m);
			}
			cooldown = 5;
			return;
		}
		if (cooldown > 0) { cooldown--; return; }
		if (!active || !available || VillagerCycle.running() || AutoCombat.occupied(p) || p.isUsingItem() || mc.options.keyUse.isDown()
				|| !hungry(p.getFoodData().getFoodLevel(), MirageConfig.eatAt)) return;
		int selected = inv.getSelectedSlot();
		int source = suitable(inv.getItem(selected)) ? selected : -1;
		for (int i = 0; source < 0 && i < 36; i++) if (suitable(inv.getItem(i))) source = i;
		if (source < 0) { cooldown = 10; return; }
		meal = new Meal(p, selected, source, inv.getItem(selected).copy(), inv.getItem(source).copy(), p.tickCount);
		if (source < 9) inv.setSelectedSlot(source);
		else swap(mc, meal);
		if (ItemStack.isSameItemSameComponents(p.getMainHandItem(), meal.food))
			mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
	}
}
