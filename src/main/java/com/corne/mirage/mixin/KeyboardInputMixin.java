package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.corne.mirage.gui.ClickGuiScreen;
import com.corne.mirage.feature.WTap;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * Move while the Mirage click GUI is open. When a {@code Screen} is open vanilla stops routing key presses to the
 * {@code KeyMapping}s, so {@code KeyboardInput.tick()} sets every movement impulse to zero and the player stands
 * still. This re-reads the bound movement keys straight from GLFW (bypassing the screen gate) and rewrites the
 * input at the tail of {@code tick()}, but <b>only while the open screen is Mirage's own</b> — every other screen
 * (chat, inventory, pause) keeps vanilla behaviour.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends ClientInput {

	// keyPresses (public) and moveVector (protected) are inherited from ClientInput, which this mixin extends,
	// so they are accessed directly rather than @Shadow'd (they are not declared in KeyboardInput itself).

	@Inject(method = "tick", at = @At("TAIL"))
	private void mirage$moveInGui(CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (com.corne.mirage.Practice.walking(mc)) {
			keyPresses = new Input(true, false, false, false, false, false, com.corne.mirage.Practice.sprintKey());
			moveVector = new Vec2(0, 1);
		}
		Input tapped = WTap.input(mc, keyPresses);
		if (tapped != keyPresses) {
			keyPresses = tapped;
			if (!tapped.forward()) {
				moveVector = new Vec2(tapped.left() == tapped.right() ? 0 : tapped.left() ? 1 : -1, 0);
			}
		}
		// Freecam freezes the player: WASD flies the camera (read in Freecam#frame), not the body.
		if (com.corne.mirage.feature.Freecam.active()) {
			this.keyPresses = Input.EMPTY;
			this.moveVector = Vec2.ZERO;
			return;
		}
		if (!(mc.gui.screen() instanceof ClickGuiScreen)) {
			return;
		}
		Options o = mc.options;
		boolean f = down(o.keyUp), b = down(o.keyDown), l = down(o.keyLeft), r = down(o.keyRight);
		boolean jump = down(o.keyJump), sneak = down(o.keyShift), sprint = down(o.keySprint);

		this.keyPresses = new Input(f, b, l, r, jump, sneak, sprint);
		float fwd = (f ? 1f : 0f) - (b ? 1f : 0f);
		float left = (l ? 1f : 0f) - (r ? 1f : 0f);
		Vec2 mv = new Vec2(left, fwd);
		this.moveVector = mv.lengthSquared() > 1.0E-5F ? mv.normalized() : Vec2.ZERO;
	}

	private static boolean down(KeyMapping k) {
		InputConstants.Key key = ((KeyMappingAccessor) (Object) k).mirage$key();
		return key != null && InputConstants.isKeyDown(key.getValue());
	}
}
