package com.corne.mirage.scanner.mixin;

import com.corne.mirage.scanner.TrialTracker;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class TrialEventsMixin {
	@Inject(method = "handleLevelEvent", at = @At("TAIL"))
	private void skybase$trialEvent(ClientboundLevelEventPacket packet, CallbackInfo ci) {
		TrialTracker.event(packet.getType(), packet.getPos());
	}

	@Inject(method = "handleAddEntity", at = @At("TAIL"))
	private void skybase$trialMob(ClientboundAddEntityPacket packet, CallbackInfo ci) {
		TrialTracker.arrival(packet.getId(), BlockPos.containing(packet.getX(), packet.getY(), packet.getZ()));
	}
}
