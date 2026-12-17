package com.corne.mirage.mixin;

import com.corne.mirage.feature.AutoReconnect;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class DisconnectMixin {
	@Inject(method = "handleDisconnect", at = @At("HEAD"))
	private void mirage$kicked(ClientboundDisconnectPacket packet, CallbackInfo ci) {
		AutoReconnect.kicked(this);
	}
}
