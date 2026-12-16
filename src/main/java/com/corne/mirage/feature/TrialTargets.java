package com.corne.mirage.feature;

import com.corne.mirage.MirageConfig.TargetMask;
import com.corne.mirage.scanner.TrialTracker;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;

/** Keep trial spawns out of ordinary mobs for every target filter. */
public final class TrialTargets {
	private TrialTargets() {}

	public static boolean matches(TargetMask mask, Entity entity) {
		if (entity instanceof Player) return mask.players;
		if (entity instanceof Mob) {
			return mask.needsTrialTracking() && mask.includesMob(TrialTracker.isTrialMob(entity));
		}
		return mask.other;
	}
}
