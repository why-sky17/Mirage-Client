package com.corne.mirage.mixin;

import com.corne.mirage.feature.TrialLoot;
import com.corne.mirage.scanner.TrialTracker;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TrialTracker.CooldownFocus.class)
public abstract class TrialFocusMixin {
	@Inject(method = "consider", at = @At("HEAD"), cancellable = true)
	private void mirage$hidePending(TrialTracker.History history, BlockPos pos, long now, CallbackInfo ci) {
		if (TrialLoot.LIVE.pending(pos)) ci.cancel();
	}
}
