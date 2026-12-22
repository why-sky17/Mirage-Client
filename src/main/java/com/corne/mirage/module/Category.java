package com.corne.mirage.module;

/** Panels of the click GUI, in draw order. */
public enum Category {
	COMBAT("Combat"),
	AUTO_COMBAT("AutoCombat"),
	PLAYER("Player"),
	RENDER("Render"),
	WORLD("WORLD"),
	MISC("Misc");

	public final String label;

	Category(String label) {
		this.label = label;
	}
}
