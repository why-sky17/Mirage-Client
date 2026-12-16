package com.corne.mirage.module;

/**
 * One toggle in the client. State is just an {@code enabled} flag the GUI flips and the config persists;
 * whether a module actually <em>does</em> anything also depends on the safety gate (see {@code gated}).
 *
 * <p>A module is never its own authority on whether it may run. Gated modules ask
 * {@link com.corne.mirage.Mirage#cheatsActive()} every time, so an enabled gated module on a
 * blacklisted server is inert (and unreachable) — exactly the point of the gate.
 */
public final class Module {

	/** Stable key used in the config file and for lookups. Never shown to the user. */
	public final String id;

	/** The name drawn in the GUI and the arraylist. */
	public final String name;

	public final Category category;

	/**
	 * True if this module obeys the safety gate (cheats: combat + through-wall render). False for the
	 * harmless cosmetic/QoL modules, which may run on any server.
	 */
	public final boolean gated;

	/**
	 * A one-line note, shown in the GUI, warning that this module is <em>server-side detectable</em> and how
	 * to keep it under a basic anticheat. Null for the client-only modules (render, cosmetics) that no
	 * anticheat can ever see because they send no packets.
	 */
	public final String acRisk;

	/** Flipped by the GUI, read everywhere, persisted by the config. */
	public volatile boolean enabled;

	/** Optional quick-toggle keybind: a GLFW key code, or -1 for none. Set in the module's settings box. */
	public volatile int key = -1;

	/** Edge-detection state for the quick-toggle key (was it held last poll). Not persisted. */
	public transient boolean keyWasDown = false;

	public Module(String id, String name, Category category, boolean gated, String acRisk, boolean defaultOn) {
		this.id = id;
		this.name = name;
		this.category = category;
		this.gated = gated;
		this.acRisk = acRisk;
		this.enabled = defaultOn;
	}

	/** Detectable by a server-side anticheat (the combat modules). Render and cosmetics are not. */
	public boolean detectable() {
		return acRisk != null;
	}
}
