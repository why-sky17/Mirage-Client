package com.corne.mirage.feature;

import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * The harmless, ungated QoL features that run on any server (they obey no gate because there is nothing to
 * gate — they send no extra packets and give no combat advantage):
 * <ul>
 *   <li><b>Sprint</b> (auto-sprint): while you press forward and are able to sprint, the client keeps you
 *       sprinting — exactly the sprint state every player already sends, so a basic anticheat has no reason to care.</li>
 * </ul>
 * FullBright is a mixin on the lightmap update and Crosshair is drawn in the HUD, so neither is here.
 */
public final class Cosmetics {

	private Cosmetics() {
	}

	public static void tick(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null) {
			return;
		}
		if (BreachSwap.fallingStrike(mc,p)) {
			if (p.isSprinting()) p.setSprinting(false);
			return;
		}
		if (com.corne.mirage.Mirage.active(Modules.SPRINT) && p.input.hasForwardImpulse() && !p.isSprinting() && !p.isUsingItem()
				&& !p.isShiftKeyDown()
				&& (p.getFoodData().getFoodLevel() > 6 || p.getAbilities().mayfly)) {
			p.setSprinting(true);
		}
	}
}
