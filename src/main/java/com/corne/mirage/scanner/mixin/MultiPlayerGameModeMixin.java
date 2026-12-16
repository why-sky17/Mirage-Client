package com.corne.mirage.scanner.mixin;

import com.corne.mirage.scanner.SkybaseClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Notices when <em>you</em> break a block, which is the one thing NEVER TRUST is allowed to
 * react to.
 *
 * <p>{@code destroyBlock} is the right hook because it is the client's own account of the
 * player's action: it fires for an instant creative break and for the final tick of a survival
 * one, and it does not fire for anybody else's mining, for a cave, or for a block the server
 * merely stopped sending. That distinction is the whole feature - see {@code MinedByMe}.
 *
 * Capture the old state before removal, then require a successful client break. The
 * server can still reject the prediction later.
 */
@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeMixin {
	@org.spongepowered.asm.mixin.Unique
	private net.minecraft.world.level.block.state.BlockState skybase$before;

	@Inject(method = "destroyBlock", at = @At("HEAD"))
	private void skybase$beforeBreak(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		var level = Minecraft.getInstance().level;
		skybase$before = level == null ? null : level.getBlockState(pos);
	}

	@Inject(method = "destroyBlock", at = @At("RETURN"))
	private void skybase$afterBreak(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() && skybase$before != null) {
			SkybaseClient.onPlayerBrokeBlock(pos, skybase$before);
		}
		skybase$before = null;
	}
}
