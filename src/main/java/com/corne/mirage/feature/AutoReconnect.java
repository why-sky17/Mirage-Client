package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Arm only for a server-issued disconnect in an established play session. */
public final class AutoReconnect {
	private AutoReconnect() {}
	private static volatile ClientPacketListener playing, kicked;
	private static ServerData server;
	private static DisconnectedScreen screen;
	private static long deadline, stableSince;
	private static boolean retrying;
	private static boolean paused;

	// Drop both an armed session and any pending retry. Only a fresh join can re-arm it.
	public static void pauseForAutoLog() {
		cancel();
		paused = true;
	}

	public static boolean awaitingRetry() {
		return !paused && (screen != null || (playing != null && playing == kicked));
	}

	// May run on the network thread. Never read world or GUI state here.
	public static void kicked(Object listener) {
		var current = playing;
		if (current != null && listener == current) kicked = current;
	}

	public static void cancel() {
		playing = kicked = null;
		server = null;
		screen = null;
		retrying = false;
	}

	private static boolean canRetry(Object session, Object kick, boolean known, boolean alreadyTried) {
		return session != null && session == kick && known && !alreadyTried;
	}

	public static boolean probe() {
		Object session = new Object();
		return canRetry(session, session, true, false) && !canRetry(session, null, true, false)
				&& !canRetry(session, session, true, true) && !canRetry(session, session, false, false);
	}

	public static void tick(Minecraft mc) {
		if (paused) {
			var connection = mc.getConnection();
			if (mc.level == null || mc.player == null || connection == null || !connection.getConnection().isConnected()) return;
			paused = false;
		}
		if (!Modules.AUTO_RECONNECT.enabled) {
			cancel();
			return;
		}
		long now = System.nanoTime();
		var current = mc.getConnection();
		if (mc.level != null && mc.player != null && current != null && current.getConnection().isConnected()) {
			if (current != playing) {
				var data = mc.getCurrentServer();
				if (data == null || data.isLan() || data.isRealm() || mc.hasSingleplayerServer() || !Mirage.cheatsActive()) {
					cancel();
					return;
				}
				server = data;
				screen = null;
				kicked = null;
				stableSince = now;
				playing = current;
			}
			if (now - stableSince >= 30_000_000_000L) retrying = false;
			return;
		}
		if (mc.level != null) return;
		if (!(mc.gui.screen() instanceof DisconnectedScreen disconnected)) {
			if (playing != null || screen != null) cancel();
			return;
		}
		if (screen == null) {
			if (!canRetry(playing, kicked, server != null, retrying)) {
				cancel();
				return;
			}
			playing = kicked = null;
			screen = disconnected;
			deadline = now + MirageConfig.reconnectSeconds * 1_000_000_000L;
		}
		if (screen != disconnected) { cancel(); return; }
		if (now - deadline < 0) return;
		var target = server;
		cancel();
		retrying = true;
		com.corne.mirage.Practice.disconnectedBy("autoreconnect");
		ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(target.ip), target, false, null);
	}
}
