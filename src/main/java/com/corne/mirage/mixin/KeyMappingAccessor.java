package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;

/**
 * Exposes {@code KeyMapping.key} (the currently bound key, not the default) so the move-in-menu mixin can poll it
 * directly through GLFW while a screen is open — when {@code isDown()} is forced false.
 */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {

	@Accessor("key")
	InputConstants.Key mirage$key();
}
