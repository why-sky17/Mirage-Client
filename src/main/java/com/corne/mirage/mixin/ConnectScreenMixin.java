package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.corne.mirage.Gate;
import com.corne.mirage.Mirage;
import com.corne.mirage.gui.BlockedScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/**
 * The hard connection block the user asked for: "if i use it on combat, make it not even join at all, like
 * donutsmp.net ... hardcode it, so you know i have no way around."
 *
 * <p>{@code ConnectScreen.startConnecting} is the single chokepoint every join goes through — the server list,
 * direct connect, transfers. At its HEAD, if the destination host is on the hardcoded {@link Gate#BLACKLIST},
 * the connection is cancelled before a socket is ever opened and a {@link BlockedScreen} is shown instead. This
 * is not gated on any toggle and cannot be switched off in the GUI: while this client is installed, you simply
 * cannot join a listed PvP/anarchy hub. That is the whole point — the cheat client can never be carried onto a
 * real competitive server.
 */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {

	@Inject(method = "startConnecting", at = @At("HEAD"), cancellable = true)
	private static void mirage$blockBlacklisted(Screen parent, Minecraft mc, ServerAddress address,
			ServerData data, boolean quickPlay, TransferState transfer, CallbackInfo ci) {
		String host = address != null ? address.getHost() : (data != null ? data.ip : null);
		if (Gate.isBlacklisted(host)) {
			Mirage.LOG.warn("Blocked connection to blacklisted host '{}' — Mirage is installed.", host);
			mc.gui.setScreen(new BlockedScreen(parent, Gate.normalize(host)));
			ci.cancel();
		}
	}
}
