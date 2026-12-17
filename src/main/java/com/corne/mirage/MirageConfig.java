package com.corne.mirage;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import com.corne.mirage.scanner.SkybaseClient;

/**
 * {@code config/mirage.properties}: the allowlist (the user's own SMP addresses), which modules are enabled,
 * and the handful of tunables for the detectable combat modules. The blacklist is NOT here — it is a hardcoded
 * constant in {@link Gate} and cannot be edited.
 *
 * <p>Defaults are deliberately conservative, so that a careless first use of a combat module does not light up
 * a basic anticheat: a small reach bump, only a partial knockback reduction, jitter on, a tiny hitbox inflation.
 */
public final class MirageConfig {

	// --- Reach: extra blocks added to the ~3.0 vanilla entity reach. 0.5 => ~3.5, which most basic ACs allow.
	// Capped at +1.0 so total reach never exceeds 4.0 blocks (past ~4 the server rejects hits and flags).
	public static final double DEFAULT_REACH_EXTRA = 0.5, MIN_REACH_EXTRA = 0.0, MAX_REACH_EXTRA = 1.0;
	public static volatile double reachExtra = DEFAULT_REACH_EXTRA;

	// --- Velocity: percent of incoming knockback KEPT. 100 = normal, 0 = fully cancelled.
	// Defaults keep most of it (a small reduction) because taking no knockback is the obvious tell.
	public static final int DEFAULT_VEL_H = 80, DEFAULT_VEL_V = 90, MIN_VEL = 0, MAX_VEL = 100;
	public static volatile int velHorizontal = DEFAULT_VEL_H;
	public static volatile int velVertical = DEFAULT_VEL_V;
	/** Randomize the kept fraction by a few percent per hit, so it is never a flat constant ratio. */
	public static volatile boolean velJitter = true;

	// --- Hitboxes: blocks of inflation added to an entity's pick radius. Tiny by default.
	public static final double DEFAULT_HITBOX = 0.10, MIN_HITBOX = 0.0, MAX_HITBOX = 0.6;
	public static volatile double hitboxExtra = DEFAULT_HITBOX;

	// --- AimAssist: a soft pull toward a recently engaged target inside the FOV cone.
	// strength = fraction of the remaining angle closed per tick (low = gentle, never a lock).
	public static final double DEFAULT_AIM_STRENGTH = 0.25, MIN_AIM_STRENGTH = 0.05, MAX_AIM_STRENGTH = 0.9;
	public static volatile double aimStrength = DEFAULT_AIM_STRENGTH;
	// fov = how many degrees off-centre a target may be and still be assisted (tight = reads as hand-aim).
	public static final double DEFAULT_AIM_FOV = 30.0, MIN_AIM_FOV = 5.0, MAX_AIM_FOV = 90.0;
	public static volatile double aimFov = DEFAULT_AIM_FOV;
	// range = how far out (blocks) a target is still assisted.
	public static final double DEFAULT_AIM_RANGE = 4.5, MIN_AIM_RANGE = 3.0, MAX_AIM_RANGE = 6.0;
	public static volatile double aimRange = DEFAULT_AIM_RANGE;
	public static final int SWAP_TICK_MS = 50, DEFAULT_HOLD_MS = 100, MAX_HOLD_MS = 500;
	public static int axeHoldMs = DEFAULT_HOLD_MS, maceHoldMs = DEFAULT_HOLD_MS;

	public static int holdMs(double millis) {
		return (int) Math.round(clampD(millis, 0, MAX_HOLD_MS) / SWAP_TICK_MS) * SWAP_TICK_MS;
	}

	public static final int DEFAULT_PING_MS = 150, MIN_PING_MS = 1, MAX_PING_MS = 1000;
	public static volatile int pingDelayMs = DEFAULT_PING_MS;
	public static final int DEFAULT_TOTEM_HEARTS = 5;
	public static final int DEFAULT_EAT_AT = 14, DEFAULT_RECONNECT_SECONDS = 5;
	public static int eatAt = DEFAULT_EAT_AT, reconnectSeconds = DEFAULT_RECONNECT_SECONDS;
	public static final int DEFAULT_LOG_HP = 6;
	public static int logHp = DEFAULT_LOG_HP;
	public static boolean logLastTotem = true;
	public static volatile int totemHearts = DEFAULT_TOTEM_HEARTS;
	public enum TotemMode {
		INSTANT("Instant"), FAST("Fast"), MANUAL("Manual");
		public final String label;
		TotemMode(String label) { this.label = label; }
		public TotemMode next() { return values()[(ordinal() + 1) % values().length]; }
	}
	public static volatile TotemMode totemMode = TotemMode.INSTANT;

	// --- Theme colour (24-bit RGB). ONE hex drives every themed colour: the render colours below and the GUI
	// accents (gui.ClickGuiScreen). Editable in-game (MISC → Theme) or here. Default: Mirage purple.
	public static final int DEFAULT_THEME = 0xB46BFF;
	public static volatile int themeColor = DEFAULT_THEME;

	// --- Render colours (ARGB), DERIVED from themeColor by applyTheme(): Hitbox ESP strokes a
	// box, tracers draw a line. Don't set these directly — set themeColor and call applyTheme().
	public static volatile int espColor = 0xFF000000 | DEFAULT_THEME;
	public static volatile int tracerColor = 0xFF000000 | DEFAULT_THEME;

	/** Recompute every derived render colour from {@link #themeColor}. Call after changing themeColor. */
	public static void applyTheme() {
		int rgb = themeColor & 0xFFFFFF;
		espColor = 0xFF000000 | rgb;   // solid box / hitbox
		tracerColor = 0xFF000000 | rgb; // solid line
	}

	public static volatile boolean trialSpawners = true, trialMobs = true, trialAlerts = true;
	public static volatile boolean trialNormalVaults = true, trialOminousVaults = true;

	/** Each module has an independent selection. Defaults to players only. */
	public static final class TargetMask {
		public volatile boolean players, mobs, other, trial;

		/** A tagged trial spawn never falls through to the ordinary mobs switch. */
		public boolean includesMob(boolean trialSpawn) {
			return trialSpawn ? trial : mobs;
		}

		public boolean needsTrialTracking() {
			// Ordinary mobs alone must still exclude tracked trial spawns.
			return mobs || trial;
		}

		TargetMask(boolean players, boolean mobs, boolean other) {
			this.players = players;
			this.mobs = mobs;
			this.other = other;
		}
	}

	public static final TargetMask chamsTargets = new TargetMask(true, false, false);
	public static final TargetMask espTargets = new TargetMask(true, false, false);
	public static final TargetMask tracerTargets = new TargetMask(true, false, false);
	public static final TargetMask aimTargets = new TargetMask(true, false, false);
	public static final TargetMask hitboxTargets = new TargetMask(true, false, false);

	/** The target mask for a module, or null if it has none. */
	public static TargetMask targetsFor(Module m) {
		if (m == Modules.AIMASSIST) return aimTargets;
		if (m == Modules.CHAMS) {
			return chamsTargets;
		}
		if (m == Modules.ESP) {
			return espTargets;
		}
		if (m == Modules.TRACERS) {
			return tracerTargets;
		}
		if (m == Modules.HITBOX) {
			return hitboxTargets;
		}
		return null;
	}

	private static Path file;

	public static void reset() {
		SkybaseClient.config().load(new Properties());
		reachExtra = DEFAULT_REACH_EXTRA;
		velHorizontal = DEFAULT_VEL_H;
		velVertical = DEFAULT_VEL_V;
		velJitter = true;
		hitboxExtra = DEFAULT_HITBOX;
		aimStrength = DEFAULT_AIM_STRENGTH;
		aimFov = DEFAULT_AIM_FOV;
		aimRange = DEFAULT_AIM_RANGE;
		axeHoldMs = maceHoldMs = DEFAULT_HOLD_MS;
		pingDelayMs = DEFAULT_PING_MS;
		eatAt = DEFAULT_EAT_AT;
		reconnectSeconds = DEFAULT_RECONNECT_SECONDS;
		logHp = DEFAULT_LOG_HP;
		logLastTotem = true;
		totemHearts = DEFAULT_TOTEM_HEARTS;
		totemMode = TotemMode.INSTANT;
		themeColor = DEFAULT_THEME;
		applyTheme();
		trialSpawners = trialMobs = trialNormalVaults = trialOminousVaults = trialAlerts = true;
		for (TargetMask t : new TargetMask[] { chamsTargets, espTargets, tracerTargets, aimTargets, hitboxTargets }) {
			t.trial = false;
			t.players = true;
			t.mobs = false;
			t.other = false;
		}
		for (Module m : Modules.ALL) {
			// watermark + arraylist start on; every actual cheat starts off
			m.enabled = m == Modules.WATERMARK || m == Modules.ARRAYLIST;
			m.key = -1;
		}
	}

	/** Returns a warning to log, or null. */
	public static String load(Path path) {
		file = path;
		reset();
		if (!Files.exists(path)) {
			return null;
		}
		Properties p = new Properties();
		try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			p.load(r);
		} catch (IOException e) {
			return "Could not read " + path + ": " + e;
		}
		SkybaseClient.config().load(p);
		Set<String> on = new LinkedHashSet<>();
		for (String id : p.getProperty("enabled", "").split(",")) {
			on.add(id.trim().toLowerCase(Locale.ROOT));
		}
		for (Module m : Modules.ALL) {
			String v = p.getProperty("module." + m.id);
			m.enabled = v != null ? Boolean.parseBoolean(v.trim()) : on.contains(m.id);
			m.key = intt(p, "key." + m.id, -1);
		}
		Modules.enforceSafe();
		reachExtra = clampD(dbl(p, "reachExtra", DEFAULT_REACH_EXTRA), MIN_REACH_EXTRA, MAX_REACH_EXTRA);
		velHorizontal = clampI(intt(p, "velHorizontal", DEFAULT_VEL_H), MIN_VEL, MAX_VEL);
		velVertical = clampI(intt(p, "velVertical", DEFAULT_VEL_V), MIN_VEL, MAX_VEL);
		velJitter = bool(p, "velJitter", true);
		hitboxExtra = clampD(dbl(p, "hitboxExtra", DEFAULT_HITBOX), MIN_HITBOX, MAX_HITBOX);
		aimStrength = clampD(dbl(p, "aimStrength", DEFAULT_AIM_STRENGTH), MIN_AIM_STRENGTH, MAX_AIM_STRENGTH);
		aimFov = clampD(dbl(p, "aimFov", DEFAULT_AIM_FOV), MIN_AIM_FOV, MAX_AIM_FOV);
		aimRange = clampD(dbl(p, "aimRange", DEFAULT_AIM_RANGE), MIN_AIM_RANGE, MAX_AIM_RANGE);
		axeHoldMs = holdMs(intt(p, "axeHoldMs", DEFAULT_HOLD_MS));
		maceHoldMs = holdMs(intt(p, "maceHoldMs", DEFAULT_HOLD_MS));
		pingDelayMs = clampI(intt(p, "pingDelayMs", DEFAULT_PING_MS), MIN_PING_MS, MAX_PING_MS);
		eatAt = clampI(intt(p, "eatAt", DEFAULT_EAT_AT), 1, 19);
		reconnectSeconds = clampI(intt(p, "reconnectSeconds", DEFAULT_RECONNECT_SECONDS), 1, 60);
		logHp = clampI(intt(p, "logHp", DEFAULT_LOG_HP), 0, 20);
		logLastTotem = bool(p, "logLastTotem", true);
		totemHearts = clampI(intt(p, "totemHearts", DEFAULT_TOTEM_HEARTS), 1, 10);
		for (var mode : TotemMode.values())
			if (mode.label.equalsIgnoreCase(p.getProperty("totemMode", "").trim())) totemMode = mode;
		themeColor = parseHex(p.getProperty("themeColor"), DEFAULT_THEME);
		applyTheme();
		loadMask(p, "chams", chamsTargets);
		loadMask(p, "esp", espTargets);
		loadMask(p, "tracers", tracerTargets);
		loadMask(p, "aimassist", aimTargets);
		trialSpawners = bool(p, "trial.spawners", true);
		trialMobs = bool(p, "trial.mobs", true);
		// Before the split, trial.vaults controlled both types. Keep that choice on upgrade.
		trialNormalVaults = bool(p, "trial.vaults", true);
		trialOminousVaults = bool(p, "trial.ominousVaults", trialNormalVaults);
		trialAlerts = bool(p, "trial.alerts", true);
		loadMask(p, "hitbox", hitboxTargets);
		return null;
	}

	/** A target mask is stored as a comma list of the enabled categories, e.g. {@code target.chams=players,mobs}. */
	private static void loadMask(Properties p, String id, TargetMask mask) {
		String v = p.getProperty("target." + id);
		if (v == null) {
			return; // keep reset default (players only)
		}
		mask.players = mask.mobs = mask.trial = mask.other = false;
		for (String part : v.split(",")) {
			switch (part.trim().toLowerCase(Locale.ROOT)) {
				case "players" -> mask.players = true;
				case "mobs" -> mask.mobs = true;
				case "trial" -> mask.trial = true;
				case "other", "entities" -> mask.other = true;
				default -> { }
			}
		}
	}

	private static String maskString(TargetMask mask) {
		StringBuilder sb = new StringBuilder();
		if (mask.players) {
			sb.append("players");
		}
		if (mask.mobs) {
			sb.append(sb.length() > 0 ? "," : "").append("mobs");
		}
		if (mask.trial) {
			sb.append(sb.length() > 0 ? "," : "").append("trial");
		}
		if (mask.other) {
			sb.append(sb.length() > 0 ? "," : "").append("other");
		}
		return sb.toString();
	}

	/** Returns a warning to log, or null. */
	public static String save() {
		if (file == null) {
			return null;
		}
		try {
			Files.createDirectories(file.getParent());
			try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				w.write("# Mirage (scripted-video client). Gated modules run everywhere except the hardcoded PvP\n");
				w.write("# BLACKLIST (compiled into the mod, not here); blacklisted servers refuse to connect.\n\n");
				w.write("# enabled modules (and optional quick-toggle keybind: key.<id>=<GLFW code>, -1 = none)\n");
				for (Module m : Modules.ALL) {
					w.write("module." + m.id + "=" + Practice.saved(m) + "\n");
					if (m.key >= 0) {
						w.write("key." + m.id + "=" + m.key + "\n");
					}
				}
				SkybaseClient.config().write(w);
				w.write("\n# combat tunables (conservative by default to stay under a basic anticheat)\n");
				w.write("reachExtra=" + reachExtra + "   # extra blocks of reach; ~3.0 + this\n");
				w.write("velHorizontal=" + velHorizontal + "   # %% of horizontal knockback kept (100 = normal)\n");
				w.write("velVertical=" + velVertical + "   # %% of vertical knockback kept\n");
				w.write("velJitter=" + velJitter + "\n");
				w.write("eatAt=" + eatAt + "\nreconnectSeconds=" + reconnectSeconds + "\n");
				w.write("logHp=" + logHp + "\nlogLastTotem=" + logLastTotem + "\n");
				w.write("totemHearts=" + totemHearts + "\n");
				w.write("totemMode=" + totemMode.label + "\n");
				w.write("hitboxExtra=" + hitboxExtra + "   # blocks added to entity pick radius\n");
				w.write("aimStrength=" + aimStrength + "   # fraction of the angle to a target closed per tick (soft)\n");
				w.write("aimFov=" + aimFov + "   # max degrees off-centre a target may be and still be assisted\n");
				w.write("aimRange=" + aimRange + "   # blocks of assist range\n");
				w.write("\naxeHoldMs=" + axeHoldMs + "\nmaceHoldMs=" + maceHoldMs + "\n");
				w.write("\n# added keep-alive and transaction delay in milliseconds\npingDelayMs=" + pingDelayMs + "\n");
				w.write("# Theme hex (RRGGBB) for tracer/esp and GUI accents\n");
				w.write("themeColor=" + String.format("%06X", themeColor & 0xFFFFFF) + "\n");
				w.write("\n# trial chamber markers and alerts\n");
				w.write("trial.spawners=" + trialSpawners + "\n");
				w.write("trial.mobs=" + trialMobs + "\n");
				w.write("trial.vaults=" + trialNormalVaults + "\n");
				w.write("trial.ominousVaults=" + trialOminousVaults + "\n");
				w.write("trial.alerts=" + trialAlerts + "\n");
				w.write("\n# target categories (comma list: players,mobs,trial,other)\n");
				w.write("target.aimassist=" + maskString(aimTargets) + "\n");
				w.write("target.chams=" + maskString(chamsTargets) + "\n");
				w.write("target.esp=" + maskString(espTargets) + "\n");
				w.write("target.tracers=" + maskString(tracerTargets) + "\n");
				w.write("target.hitbox=" + maskString(hitboxTargets) + "\n");
			}
		} catch (IOException e) {
			return "Could not write " + file + ": " + e;
		}
		return null;
	}

	private static boolean bool(Properties p, String k, boolean def) {
		String v = p.getProperty(k);
		return v == null ? def : Boolean.parseBoolean(v.trim());
	}

	private static double dbl(Properties p, String k, double def) {
		try {
			return Double.parseDouble(p.getProperty(k, "" + def).trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}

	/** Parse an "RRGGBB" (or "#RRGGBB") hex string to a 24-bit RGB int, or {@code def} on anything invalid. */
	public static int parseHex(String v, int def) {
		if (v == null) {
			return def;
		}
		try {
			// Older Mirage files appended a comment to the value. Preserve a leading #.
			String rgb = v.trim().split("\\s+#", 2)[0];
			if (rgb.startsWith("#")) rgb = rgb.substring(1);
			return rgb.length() == 6 ? Integer.parseUnsignedInt(rgb, 16) : def;
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static int intt(Properties p, String k, int def) {
		try {
			return Integer.parseInt(p.getProperty(k, "" + def).trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}

	public static double clampD(double v, double lo, double hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	public static int clampI(int v, int lo, int hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	private MirageConfig() {
	}
}
