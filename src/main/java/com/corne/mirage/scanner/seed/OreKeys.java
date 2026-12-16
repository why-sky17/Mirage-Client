package com.corne.mirage.scanner.seed;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * The canonical ore block &harr; config-key &harr; colour table, with no Minecraft client, no
 * {@code SkybaseClient} and no GUI behind it.
 *
 * The live scanner, menu icons, seed predictor and accuracy check use the same identities.
 *
 * <p>The colours follow the ore (redstone reads red, lapis blue, emerald green) so a cluster is
 * identifiable without a label, and each deepslate variant is a cooler, bluer cast of its stone
 * twin so a mixed view still reads at a glance. These are the same ARGB values the 26.2 module
 * used.
 */
public final class OreKeys {

	/** Config key for an ore, the colour to draw it, and the block(s) it covers. */
	private record Kind(String key, int argb, Block... blocks) {
	}

	private static final List<Kind> KINDS = List.of(
			new Kind("coal", 0xCC2B2B2B, Blocks.COAL_ORE),
			new Kind("copper", 0xCCE07B39, Blocks.COPPER_ORE),
			new Kind("iron", 0xCCD8AF93, Blocks.IRON_ORE),
			new Kind("gold", 0xCCFCEE4B, Blocks.GOLD_ORE),
			new Kind("redstone", 0xCCFF2D2D, Blocks.REDSTONE_ORE),
			new Kind("lapis", 0xCC2A5BE0, Blocks.LAPIS_ORE),
			new Kind("diamond", 0xCC4AEDD9, Blocks.DIAMOND_ORE),
			new Kind("emerald", 0xCC17DD62, Blocks.EMERALD_ORE),
			new Kind("deepslate_coal", 0xCC1A1A22, Blocks.DEEPSLATE_COAL_ORE),
			new Kind("deepslate_copper", 0xCCB06A4A, Blocks.DEEPSLATE_COPPER_ORE),
			new Kind("deepslate_iron", 0xCCB09A8C, Blocks.DEEPSLATE_IRON_ORE),
			new Kind("deepslate_gold", 0xCCD4C44A, Blocks.DEEPSLATE_GOLD_ORE),
			new Kind("deepslate_redstone", 0xCCD41F3A, Blocks.DEEPSLATE_REDSTONE_ORE),
			new Kind("deepslate_lapis", 0xCC3A6FD4, Blocks.DEEPSLATE_LAPIS_ORE),
			new Kind("deepslate_diamond", 0xCC3FC4D4, Blocks.DEEPSLATE_DIAMOND_ORE),
			new Kind("deepslate_emerald", 0xCC2FBF6A, Blocks.DEEPSLATE_EMERALD_ORE),
			new Kind("ancient_debris", 0xCC6B4A3B, Blocks.ANCIENT_DEBRIS),
			new Kind("nether_quartz", 0xCCEDE8E0, Blocks.NETHER_QUARTZ_ORE),
			new Kind("nether_gold", 0xCCFFB02E, Blocks.NETHER_GOLD_ORE));

	private static final Map<Block, Kind> BY_BLOCK = new HashMap<>();

	static {
		for (Kind k : KINDS) {
			for (Block b : k.blocks()) {
				BY_BLOCK.put(b, k);
			}
		}
	}

	private OreKeys() {
	}

	/** The config key for a block, or null if it is not an ore this mod tracks. */
	public static String keyOf(Block block) {
		Kind kind = BY_BLOCK.get(block);
		return kind == null ? null : kind.key();
	}

	/** The colour for a config key, or white if it is not one of ours. */
	public static int colour(String key) {
		for (Kind k : KINDS) {
			if (k.key().equals(key)) {
				return k.argb();
			}
		}
		return 0xCCFFFFFF;
	}

	/** A representative block for an ore key, so a menu can draw its real texture. */
	public static Block block(String key) {
		for (Kind k : KINDS) {
			if (k.key().equals(key)) {
				return k.blocks()[0];
			}
		}
		return Blocks.STONE;
	}

	/** The ore keys this mod knows, in display order. */
	public static List<String> keys() {
		List<String> out = new ArrayList<>(KINDS.size());
		for (Kind k : KINDS) {
			out.add(k.key());
		}
		return out;
	}
}
