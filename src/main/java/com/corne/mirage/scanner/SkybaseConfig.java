package com.corne.mirage.scanner;

import com.corne.mirage.scanner.seed.OreKeys;
import java.io.IOException;
import java.io.Writer;
import java.util.*;

/** Only the settings used by the shared engines. Mirage owns persistence and the module switches. */
public final class SkybaseConfig extends Palette {
	public static final List<String> TYPES = List.of("village", "mineshaft", "stronghold", "fortress",
			"bastion", "monument", "mansion", "outpost", "ancient_city", "trial_chamber", "desert_pyramid", "shipwreck");
	public Long worldSeed;
	public int radius, fade, search;
	public boolean lava;
	private final Set<String> selected = new HashSet<>();

	public SkybaseConfig() { load(new Properties()); }
	public static Long parseSeed(String input) {
		String text = input.trim();
		if (text.isEmpty()) return null;
		try { return Long.valueOf(text); }
		catch (NumberFormatException e) { return (long) text.hashCode(); }
	}
	public boolean hasSeed() { return worldSeed != null; }
	public long seed() { return worldSeed; }
	public boolean seedRayNeverTrust() { return true; }
	public boolean seedRayVeinMode() { return true; }
	public int seedRayRadiusChunks() { return radius; }
	public int structureRadiusChunks() { return search; }
	public int oreFadeRange() { return fade; }
	public boolean lavaWarning() { return lava; }
	public boolean oreOn(String key) { return selected.contains(key); }
	public boolean structureOn(String key) { return selected.contains(key); }
	public int oreColorArgb(String key) { return OreKeys.colour(key) | 0xFF000000; }
	public int oreColorRevision() { return 0; }
	public int structureColorArgb(String key) { return STRUCTURE_COLORS.getOrDefault(key, 0xFFFFFFFF); }

	public void toggle(String key) {
		if (!selected.remove(key)) selected.add(key);
	}

	private static int number(Properties p, String key, int fallback, int min, int max) {
		try { return Math.clamp(Integer.parseInt(p.getProperty(key)), min, max); }
		catch (NumberFormatException e) { return fallback; }
	}

	public void load(Properties p) {
		try { worldSeed = Long.valueOf(p.getProperty("worldSeed", "").trim()); }
		catch (NumberFormatException e) { worldSeed = null; }
		radius = number(p, "seedRadius", 4, 1, 12);
		search = number(p, "structureRadius", 12, 4, 32);
		fade = number(p, "oreFade", 48, 0, 192);
		if (fade > 0) fade = Math.max(16, fade);
		lava = Boolean.parseBoolean(p.getProperty("lavaWarning", "true"));
		selected.clear();
		for (String key : ORES) {
			boolean on = key.endsWith("diamond") || key.endsWith("emerald") || key.equals("ancient_debris");
			if (Boolean.parseBoolean(p.getProperty("ore." + key, Boolean.toString(on)))) selected.add(key);
		}
		for (String key : TYPES)
			if (Boolean.parseBoolean(p.getProperty("structure." + key, "true"))) selected.add(key);
	}

	public void write(Writer out) throws IOException {
		if (hasSeed()) out.write("worldSeed=" + seed() + "\n");
		out.write("seedRadius=" + radius + "\noreFade=" + fade + "\nlavaWarning=" + lava
				+ "\nstructureRadius=" + search + "\n");
		for (String key : ORES) out.write("ore." + key + "=" + oreOn(key) + "\n");
		for (String key : TYPES) out.write("structure." + key + "=" + structureOn(key) + "\n");
	}
}
