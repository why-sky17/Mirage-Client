package com.corne.mirage.mixin;

import java.util.function.BooleanSupplier;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.feature.PingSpoof;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class PingSpoofMixin {
	@Unique
	private final PingSpoof.Replies<Packet<?>> mirage$pongs = new PingSpoof.Replies<>();

	// handlePing already runs on the client thread. Keep the original reply and its ID intact.
	@Redirect(method = "handlePing", at = @At(value = "INVOKE", target =
			"Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"))
	private void mirage$delayPong(ClientCommonPacketListenerImpl connection, Packet<?> reply) {
		if (connection instanceof ClientPacketListener listener && Mirage.delayPingReply(listener)
				&& Mirage.active(Modules.PINGSPOOF)) {
			mirage$pongs.add(reply, Util.getMillis(), MirageConfig.pingDelayMs);
			return;
		}
		mirage$pongs.drain(0, false, connection::send);
		connection.send(reply);
	}

	@Inject(method = "sendDeferredPackets", at = @At("HEAD"))
	private void mirage$flushPongs(CallbackInfo ci) {
		if ((Object) this instanceof ClientPacketListener listener) {
			mirage$pongs.drain(Util.getMillis(), Mirage.delayPingReply(listener) && Mirage.active(Modules.PINGSPOOF),
					listener::send);
		}
	}

	// Vanilla drains its deferred ArrayList on the client thread. Only move opted-in keep-alives there.
	@Inject(method = "handleKeepAlive", at = @At("HEAD"))
	private void mirage$dispatchKeepAlive(ClientboundKeepAlivePacket packet, CallbackInfo ci) {
		if ((Object) this instanceof ClientPacketListener listener && Mirage.delayPingReply(listener)) {
			PacketUtils.ensureRunningOnSameThread(packet, listener, Minecraft.getInstance().packetProcessor());
		}
	}

	@ModifyArg(method = "handleKeepAlive", at = @At(value = "INVOKE", target =
			"Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;sendWhen(Lnet/minecraft/network/protocol/Packet;Ljava/util/function/BooleanSupplier;Ljava/time/Duration;)V"), index = 1)
	private BooleanSupplier mirage$pingSpoof(BooleanSupplier ready) {
		if (!((Object) this instanceof ClientPacketListener listener) || !Mirage.delayPingReply(listener)
				|| !Minecraft.getInstance().isSameThread() || !Mirage.active(Modules.PINGSPOOF)) {
			return ready;
		}
		return PingSpoof.defer(ready, () -> Mirage.delayPingReply(listener) && Mirage.active(Modules.PINGSPOOF),
				Util::getMillis, MirageConfig.pingDelayMs);
	}
}
