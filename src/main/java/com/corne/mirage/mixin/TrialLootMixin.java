package com.corne.mirage.mixin;

import com.corne.mirage.feature.TrialLoot;
import com.corne.mirage.scanner.Esp;
import com.corne.mirage.scanner.TrialTracker;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LevelEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adapt the scanner's packet callbacks and final marker list without forking shared sources. */
@Mixin(TrialTracker.class)
public abstract class TrialLootMixin {
	@Inject(method = "event", at = @At("HEAD"))
	private static void mirage$eject(int id, BlockPos pos, CallbackInfo ci) {
		if (id == LevelEvent.ANIMATION_TRIAL_SPAWNER_EJECT_ITEM) TrialLoot.LIVE.ejected(pos);
	}

	@Inject(method = "arrival", at = @At("HEAD"))
	private static void mirage$arrival(int id, BlockPos pos, CallbackInfo ci) {
		TrialLoot.LIVE.arrived(id, pos);
	}

	@ModifyArg(method = "tick", at = @At(value = "INVOKE",
			target = "Lcom/corne/mirage/scanner/Esp;submitAabbVolumes(Ljava/util/List;)V"), index = 0)
	private static List<Esp.AabbVolume> mirage$lootMarkers(List<Esp.AabbVolume> marks) {
		TrialLoot.LIVE.colour(marks);
		com.corne.mirage.render.WorldHighlights.trial(marks);
		return List.of();
	}
}
