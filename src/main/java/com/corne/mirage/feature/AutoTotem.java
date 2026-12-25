package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.module.Modules;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.MirageConfig.TotemMode;
import com.corne.mirage.mixin.InventoryScreenAccess;
import java.lang.ref.WeakReference;
import java.util.function.IntToDoubleFunction;
import java.util.function.IntPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Items;
import org.lwjgl.sdl.SDLMouse;

public final class AutoTotem {
	private static WeakReference<InventoryScreen> lastScreen = new WeakReference<>(null);
	private static boolean waitForIdle;
	private static int pending = -1, swapTick;
	private AutoTotem() {}

	public static void cancel() {
		pending = -1;
		lastScreen.clear();
		waitForIdle = false;
	}

	// React after vanilla applies the empty slot and state ID. The tick remains a fallback.
	public static void offhandCleared() {
		if (MirageConfig.totemMode != TotemMode.INSTANT || !Mirage.active(Modules.AUTO_TOTEM)) return;
		var mc = Minecraft.getInstance();
		var p = mc.player;
		if (p != null && mc.gameMode != null && mc.level != null && !p.isSpectator()
				&& p.getOffhandItem().isEmpty()) tick(mc, p);
	}

	static void tick(Minecraft mc, LocalPlayer player) {
		var menu = player.inventoryMenu;
		var mode = MirageConfig.totemMode;
		var screen = mc.gui.screen();
		if (!mc.isWindowActive() || player.containerMenu != menu || !menu.getCarried().isEmpty()
				|| !player.isAlive() || player.isUsingItem() || Freecam.active()) {
			pending = -1;
			return;
		}
		var keys = player.input.keyPresses;
		boolean moving = keys.forward() || keys.backward() || keys.left() || keys.right() || keys.jump();
		if (!moving || mode != TotemMode.FAST) waitForIdle = false;
		var offhand = player.getOffhandItem();
		boolean equipped = offhand.is(Items.TOTEM_OF_UNDYING);
		boolean shouldSwap = shouldSwap(player.getHealth(), MirageConfig.totemHearts, offhand.isEmpty(), equipped);
		if (screen instanceof InventoryScreen inventory) {
			if (mode == TotemMode.MANUAL && !equipped && lastScreen.get() != inventory) {
				lastScreen = new WeakReference<>(inventory);
				aim(mc, inventory);
			} else if (mode == TotemMode.FAST && pending >= 0 && lastScreen.get() == inventory) {
				if (player.tickCount < swapTick) return;
				// Inventory movement mods can keep controls active even with a screen open.
				if (moving && shouldSwap) {
					if (player.tickCount - swapTick < 4) return;
					pending = -1;
					waitForIdle = true;
					inventory.onClose();
					mc.gui.hud.setOverlayMessage(net.minecraft.network.chat.Component.literal("Fast AutoTotem paused ? Release movement to equip"), false);
					return;
				}
				var slot = menu.getSlot(pending);
				pending = -1;
				if (shouldSwap && slot.getItem().is(Items.TOTEM_OF_UNDYING)) {
					// The same screen action used by the bound swap-hands key.
					((InventoryScreenAccess) inventory).mirage$clickSlot(slot, slot.index, Inventory.SLOT_OFFHAND, ContainerInput.SWAP);
				}
				if (mc.gui.screen() == inventory && menu.getCarried().isEmpty()) inventory.onClose();
			}
			return;
		}
		pending = -1;
		if (waitForIdle || screen != null || !shouldSwap || mode == TotemMode.MANUAL) return;
		int source = nearest(i -> menu.getSlot(i).getItem().is(Items.TOTEM_OF_UNDYING), i -> i);
		if (source < 0) return;
		if (mode == TotemMode.INSTANT) {
			mc.gameMode.handleContainerInput(menu.containerId, source, Inventory.SLOT_OFFHAND, ContainerInput.SWAP, player);
		} else {
			var inventory = new InventoryScreen(player);
			mc.gui.setScreen(inventory);
			if (mc.gui.screen() != inventory) return;
			lastScreen = new WeakReference<>(inventory);
			pending = aim(mc, inventory);
			swapTick = player.tickCount + MirageConfig.AutoSpeed.TOTEM.duration(1);
			if (pending < 0) inventory.onClose();
		}
	}

	public static boolean shouldSwap(float health, int hearts, boolean empty, boolean equipped) {
		return health > 0 && !equipped && (empty || health <= hearts * 2);
	}

	private static int aim(Minecraft mc, InventoryScreen screen) {
		return aim(mc,screen,i -> screen.getMenu().getSlot(i).getItem().is(Items.TOTEM_OF_UNDYING));
    }

    static int aim(Minecraft mc, InventoryScreen screen, IntPredicate matches) {
        var window = mc.getWindow();
		var menu = screen.getMenu();
		var bounds = (InventoryScreenAccess) screen;
		double x = mc.mouseHandler.getScaledXPos(window) - bounds.mirage$left() - 8;
		double y = mc.mouseHandler.getScaledYPos(window) - bounds.mirage$top() - 8;
		int index = nearest(matches, i -> {
			var slot = menu.getSlot(i);
			return (slot.x-x)*(slot.x-x) + (slot.y-y)*(slot.y-y);
		});
		if (index < 0) return -1;
		var slot = menu.getSlot(index);
		float wx = (bounds.mirage$left() + slot.x + 8f) * window.getScreenWidth() / window.getGuiScaledWidth();
		float wy = (bounds.mirage$top() + slot.y + 8f) * window.getScreenHeight() / window.getGuiScaledHeight();
		SDLMouse.SDL_WarpMouseInWindow(window.handle(), wx, wy);
		mc.mouseHandler.resyncMousePosition();
		return index;
	}

	public static int nearest(IntPredicate totem, IntToDoubleFunction distance) {
		double best = Double.POSITIVE_INFINITY;
		int result = -1;
		for (int i = InventoryMenu.INV_SLOT_START; i < InventoryMenu.USE_ROW_SLOT_END; i++) {
			if (!totem.test(i)) continue;
			double d = distance.applyAsDouble(i);
			if (d < best) {
				best = d;
				result = i;
			}
		}
		return result;
	}
}
