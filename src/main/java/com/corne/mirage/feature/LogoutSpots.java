package com.corne.mirage.feature;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Logout Spots — marks where <em>other</em> players disconnected. (This is the whole feature; it is NOT a
 * self-disconnect, which is what the old "Logout" action wrongly did, kicking the user who turned it on.)
 *
 * <h2>How a logout is told apart from walking away</h2>
 * Every tick we remember the position and name of every other player in render distance. When a tracked player
 * is suddenly gone from the world, there are two cases, told apart by the tab list:
 * <ul>
 *   <li><b>Still in the tab list</b> — they only walked out of render distance. No spot.</li>
 *   <li><b>Gone from the tab list too</b> — they actually left the server. Drop a spot at their last position.</li>
 * </ul>
 * A spot is removed again the moment that player is back on the server (back in the tab list), so a spot only ever
 * shows while its player is genuinely logged out. Spots only exist for players who were visible when they left —
 * a logout beyond render distance leaves no last position to mark, which is the honest limit of a client-side read.
 *
 * <h2>Threading</h2>
 * {@link #tick} runs on the client thread and keeps the working maps to itself; it publishes an immutable snapshot
 * to {@link #spots()} for the render thread to read, the same discipline Skybase's reveal set uses.
 */
public final class LogoutSpots {

	/** A marker to draw: the logged-out player's name and the position they were last seen at. */
	public record Spot(String name, Vec3 pos, long leftAt) {
        public String age(long now) {
            long seconds = Math.max(0, (now - leftAt) / 1_000_000_000L);
            if (seconds < 60) return seconds + "s";
            if (seconds < 3600) return seconds / 60 + "m";
            return seconds / 3600 + "h " + seconds / 60 % 60 + "m";
        }
	}

	// Client-thread only: last seen position/name of every visible other player.
	private static final Map<UUID, Vec3> lastPos = new HashMap<>();
	private static final Map<UUID, String> lastName = new HashMap<>();
	// Client-thread only: the live logout spots, kept until the player is back on the server.
	private static final Map<UUID, Spot> spots = new HashMap<>();

	// Published for the render thread — never mutated in place.
	private static net.minecraft.client.multiplayer.ClientLevel world;
	private static volatile List<Spot> published = List.of();

	private LogoutSpots() {
	}

	public static void tick(Minecraft mc) {
		if (mc.level != world) {
            clear();
            world = mc.level;
        }
        if (!Modules.LOGOUT.enabled || mc.level == null || mc.player == null) {
			if (!spots.isEmpty() || !lastPos.isEmpty() || !published.isEmpty()) {
				clear();
			}
			return;
		}
		ClientPacketListener conn = mc.getConnection();
		UUID self = mc.player.getUUID();

		// 1) Refresh tracking for every visible other player; seeing one clears any stale spot for them.
		Set<UUID> visible = new HashSet<>();
		for (AbstractClientPlayer p : mc.level.players()) {
			UUID id = p.getUUID();
			if (id.equals(self)) {
				continue;
			}
			visible.add(id);
			lastPos.put(id, p.position());
			lastName.put(id, p.getName().getString());
			spots.remove(id);
		}

		// 2) A tracked player now gone from view: a spot only if they also left the tab list (truly logged out).
		for (Iterator<UUID> it = lastPos.keySet().iterator(); it.hasNext();) {
			UUID id = it.next();
			if (visible.contains(id)) {
				continue;
			}
			boolean onServer = conn != null && conn.getPlayerInfo(id) != null;
			if (!onServer) {
				spots.put(id, new Spot(lastName.getOrDefault(id, "?"), lastPos.get(id), System.nanoTime()));
			}
			it.remove(); // stop tracking whether they logged out or just walked off
			lastName.remove(id);
		}

		// 3) Clear spots for anyone who has rejoined the server, even before they are visible again.
		if (conn != null) {
			spots.keySet().removeIf(id -> conn.getPlayerInfo(id) != null);
		}

		published = List.copyOf(spots.values());
	}

	/** The current logout spots, safe to read from the render thread. */
	public static List<Spot> spots() {
		return published;
	}

	public static void clear() {
		lastPos.clear();
		lastName.clear();
		spots.clear();
		published = List.of();
	}
}
