package com.corne.mirage.gui;

import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;

public final class ScannerIcons {
	public static Item iconItem(String key) {
		return switch (key) {
			case "village" -> Items.BELL;
			case "mineshaft" -> Items.RAIL;
			case "stronghold" -> Items.ENDER_EYE;
			case "fortress" -> Items.NETHER_BRICKS;
			case "bastion" -> Items.GILDED_BLACKSTONE;
			case "monument" -> Items.PRISMARINE;
			case "mansion" -> Items.DARK_OAK_PLANKS;
			case "outpost" -> Items.CROSSBOW;
			case "ancient_city" -> Items.SCULK;
			case "trial_chamber" -> Items.COPPER_BLOCK.weathering().unaffected();
			case "desert_pyramid" -> Items.CHISELED_SANDSTONE;
			case "shipwreck" -> Items.OAK_BOAT;
			default -> throw new IllegalArgumentException(key);
		};
	}
}
