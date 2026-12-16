package com.corne.mirage;

import java.util.List;
import java.util.Locale;

/**
 * The safety gate — the whole reason this client can be built responsibly, so it is the core of the
 * mod and not a flag bolted on the side. Every cheat module runs its activation through here.
 *
 * <p>This class is <b>pure</b>: no Minecraft classes, no I/O, no mod state. That is deliberate — the
 * headless {@code GateCheck} loads it directly and asserts the whole decision table, including subdomain
 * matching. The live wrapper that reads the current server lives in {@link Mirage#cheatDecision()}; it is
 * the only caller that touches the game.
 *
 * <h2>Two outcomes (allow-everywhere, block the hubs)</h2>
 * The client is allowed by default — the user runs it on their own servers and in singleplayer and does not
 * want to maintain an allowlist. The only hard stop is the hardcoded PvP/anarchy blacklist, which the user
 * asked to be impossible to work around.
 * <ul>
 *   <li>{@link Decision#ACTIVE} — singleplayer and <b>every</b> server that is not on the blacklist. Gated
 *       cheat modules function.</li>
 *   <li>{@link Decision#BLOCKED} — a hardcoded PvP/anarchy hub. The cheat layer is forced off AND the client
 *       refuses to even connect (see {@code ConnectScreenMixin}). This cannot be turned off from the GUI.</li>
 * </ul>
 *
 * <h2>Why the blacklist is hardcoded</h2>
 * The user asked for this explicitly: "if i use it on combat, make it not even join at all, like
 * donutsmp.net ... hardcode it, so you know i have no way around." So the blacklist is a compiled constant
 * and there is no runtime list that can add to or remove from it. The connection block means the cheat
 * client can never be carried onto a real competitive server by accident.
 */
public final class Gate {

	public enum Decision { ACTIVE, BLOCKED }

	/**
	 * Well-known PvP / anarchy / competitive hubs. Matched against the connected server host, including
	 * subdomains (see {@link #hostMatches}). Not editable at runtime. Kept to genuinely famous hubs so it can
	 * never accidentally swallow the user's own private SMP — everything not on this list is allowed.
	 */
	public static final List<String> BLACKLIST = List.of(
			"donutsmp.net",
			"mcpvp.com",
			"mcpvp.club",
			"minemen.club",
			"pvphq.com",
			"hypixel.net",
			"cubecraft.net",
			"pika-network.net",
			"mccentral.org",
			"loyisa.cn",
			"anarchy.gg");

	private Gate() {
	}

	/**
	 * The one decision. A blacklisted host is {@link Decision#BLOCKED}; everything else — singleplayer and every
	 * other server — is {@link Decision#ACTIVE}. The {@code singleplayer} flag is accepted for symmetry with the
	 * live caller but only matters in that singleplayer carries no host, so it can never be blacklisted.
	 *
	 * @param host         the real connected server host, or null/blank in singleplayer or when unknown
	 * @param singleplayer true for an integrated (singleplayer) server
	 */
	public static Decision decide(String host, boolean singleplayer) {
		String h = normalize(host);
		if (!h.isEmpty() && isBlacklisted(h)) {
			return Decision.BLOCKED;
		}
		// Allowed by default: singleplayer, an unknown/blank host, and every server not on the blacklist.
		return Decision.ACTIVE;
	}

	/** True if the host is on the hardcoded blacklist (host itself or a subdomain of a listed hub). */
	public static boolean isBlacklisted(String host) {
		String h = normalize(host);
		if (h.isEmpty()) {
			return false;
		}
		for (String b : BLACKLIST) {
			if (hostMatches(h, b)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * A host matches a base address if it is the base exactly, or any subdomain of it. So {@code donutsmp.net}
	 * and {@code play.donutsmp.net} both match {@code donutsmp.net}, but {@code notdonutsmp.net} and
	 * {@code donutsmp.net.evil.com} do not. Both arguments must already be normalized, except that this method
	 * normalizes defensively so it is safe to call on raw input.
	 */
	public static boolean hostMatches(String host, String base) {
		String h = normalize(host);
		String b = normalize(base);
		if (h.isEmpty() || b.isEmpty()) {
			return false;
		}
		return h.equals(b) || h.endsWith("." + b);
	}

	/** Lowercase, trim, drop a {@code :port} suffix and any surrounding/trailing dot. Null becomes "". */
	public static String normalize(String s) {
		if (s == null) {
			return "";
		}
		String h = s.trim().toLowerCase(Locale.ROOT);
		// strip a port if present (IPv6 in brackets is not a server-list format we expect; plain host[:port] is)
		int colon = h.indexOf(':');
		if (colon >= 0) {
			h = h.substring(0, colon);
		}
		// a fully-qualified name may arrive with a trailing dot; both ends trimmed of stray dots
		while (h.startsWith(".")) {
			h = h.substring(1);
		}
		while (h.endsWith(".")) {
			h = h.substring(0, h.length() - 1);
		}
		return h.trim();
	}
}
