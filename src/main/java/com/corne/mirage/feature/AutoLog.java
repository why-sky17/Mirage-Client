package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;

/** One-shot disconnect. Empty inventory alone is never evidence of a pop. */
public final class AutoLog {
	private AutoLog() {}
	private static LocalPlayer poppedBy;
	private static int popTick;

	private static boolean eligible(Minecraft mc) {
		var p = mc.player;
		return Modules.AUTO_LOG.enabled && p != null && mc.level != null && !mc.hasSingleplayerServer()
				&& !p.isSpectator() && !p.getAbilities().instabuild && Mirage.active(Modules.AUTO_LOG);
	}

	public static void popped(Minecraft mc) {
		if (!MirageConfig.logLastTotem || !eligible(mc)) return;
		poppedBy = mc.player;
		popTick = poppedBy.tickCount;
	}

	private static boolean hasTotem(LocalPlayer p) {
		var inventory = p.getInventory();
		if (p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
				|| p.containerMenu.getCarried().is(Items.TOTEM_OF_UNDYING)) return true;
		for (int i = 0; i < inventory.getContainerSize(); i++)
			if (inventory.getItem(i).is(Items.TOTEM_OF_UNDYING)) return true;
		return false;
	}

	public static boolean probe() {
		return reason(3, 4, false, false) != null && reason(20, 4, true, false) != null
				&& reason(20, 4, true, true) == null && reason(20, 4, false, false) == null;
	}

	static String reason(float hp, int threshold, boolean recentPop, boolean remaining) {
		if (hp <= 0) return null;
		if (recentPop && !remaining) return "Last totem used";
		if (threshold > 0 && hp <= threshold) return "Low health";
		return null;
	}

	public static boolean tick(Minecraft mc) {
		var p = mc.player;
		var listener = mc.getConnection();
		if (!eligible(mc) || listener == null || !p.isAlive()) {
			poppedBy = null;
			return false;
		}
		// The death-protection event can arrive before the consumed stack disappears.
		if (poppedBy != p || !MirageConfig.logLastTotem || p.tickCount - popTick > 10) poppedBy = null;
		boolean pop = poppedBy != null;
		String reason = reason(p.getHealth(), com.corne.mirage.Practice.lowHealthTest() ? 6 : MirageConfig.logHp, pop, pop && hasTotem(p));
		if (reason == null) return false;
		poppedBy = null;
		// A kick can arrive in the same tick as the health update. Health wins.
		AutoReconnect.pauseForAutoLog();
		Modules.AUTO_LOG.enabled = false;
		if (listener.getConnection().isConnected()) {
			com.corne.mirage.Practice.disconnectedBy("autolog");
			listener.getConnection().disconnect(Component.literal("Mirage AutoLog - " + reason + ". Rejoin manually to resume AutoReconnect."));
		}
		String error = MirageConfig.save();
		if (error != null) Mirage.LOG.warn(error);
		return true;
	}
}
