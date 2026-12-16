package com.corne.mirage.mixin;

import com.corne.mirage.feature.AutoTotem;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class TotemMixin {
	@Inject(method = "handleContainerSetSlot", at = @At("TAIL"))
	private void mirage$offhandSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
		// The player menu puts the offhand immediately after the hotbar.
		if (packet.getContainerId() == InventoryMenu.CONTAINER_ID && packet.getSlot() == InventoryMenu.USE_ROW_SLOT_END
				&& packet.getItem().isEmpty()) AutoTotem.offhandCleared();
	}

	@Inject(method = "handleSetPlayerInventory", at = @At("TAIL"))
	private void mirage$offhandInventory(ClientboundSetPlayerInventoryPacket packet, CallbackInfo ci) {
		if (packet.slot() == Inventory.SLOT_OFFHAND && packet.contents().isEmpty()) AutoTotem.offhandCleared();
	}
}
