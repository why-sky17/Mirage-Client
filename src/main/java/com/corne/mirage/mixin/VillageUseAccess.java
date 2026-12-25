package com.corne.mirage.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public interface VillageUseAccess {
    @Invoker("startUseItem") void mirage$useTarget();
}
