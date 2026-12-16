package com.corne.mirage.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractContainerScreen.class)
public interface InventoryScreenAccess {
	@Accessor("leftPos") int mirage$left();
	@Accessor("topPos") int mirage$top();
	@Invoker("slotClicked") void mirage$clickSlot(Slot slot, int index, int button, ContainerInput action);
}
