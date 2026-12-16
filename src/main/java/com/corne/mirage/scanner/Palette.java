package com.corne.mirage.scanner;
import java.util.Map;
class Palette {
	public static final String[] ORES = {
		"coal", "deepslate_coal",
		"copper", "deepslate_copper",
		"iron", "deepslate_iron",
		"gold", "deepslate_gold",
		"redstone", "deepslate_redstone",
		"lapis", "deepslate_lapis",
		"diamond", "deepslate_diamond",
		"emerald", "deepslate_emerald",
		"ancient_debris", "nether_quartz", "nether_gold"
	};
	static final Map<String, Integer> STRUCTURE_COLORS = Map.ofEntries(
			Map.entry("village", 0xFF4CD964),
			Map.entry("mineshaft", 0xFF8A8A8E),
			Map.entry("stronghold", 0xFFBF5AF2),
			Map.entry("fortress", 0xFFFF3B30),
			Map.entry("bastion", 0xFF8E2A1F),
			Map.entry("monument", 0xFF00C8FF),
			Map.entry("mansion", 0xFFFF9500),
			Map.entry("outpost", 0xFFFFCC00),
			Map.entry("ancient_city", 0xFF30D5C8),
			Map.entry("trial_chamber", 0xFFFF8533),
			Map.entry("desert_pyramid", 0xFFE8D48A),
			Map.entry("shipwreck", 0xFF5AC8FA),
			Map.entry("spawner_dungeon", 0xFFFF3B30));
	}
