package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.module.Modules;

import net.minecraft.client.CameraType;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Camera-only freecam: the rendering camera detaches and flies on WASD + jump/sneak, while the player entity
 * stays frozen where it stood. Ported from Skybase's freecam (same author), which is the reference for the
 * whole design; the notes there explain every choice. This is the Mirage cut: driven by the {@link Modules#FREECAM}
 * module (so the gate governs it like any other), third-person body view by default so the avatar is visible in
 * shot, and speeds hardcoded rather than sliders.
 *
 * <p><b>Camera-only on purpose.</b> The player does not move and keeps sending the same packets it always did —
 * this is the same class of change as pressing F5, invisible to the server. Moving the player client-side would
 * desync and rubber-band. Rotation is left to vanilla: the camera position is replaced at the TAIL of
 * {@code Camera.update}, after the player's yaw/pitch are applied, so mouse-look still drives the view.
 *
 * <p>The player is frozen by {@code KeyboardInputMixin}, which blanks the movement input while this is active;
 * the WASD keys themselves still read normally, which is how {@link #frame} flies the camera from the same keys.
 */
public final class Freecam {

	/** Blocks per tick at a walk, and while sprinting. */
	private static final double SPEED = 0.6;
	private static final double SPEED_FAST = 1.8;
	/** Longest frame gap still counted as movement (s) — without it a stall integrates into one huge teleport. */
	private static final double MAX_FRAME = 0.1;

	private static boolean active;
	private static Vec3 pos = Vec3.ZERO;
	private static CameraType previousView = CameraType.FIRST_PERSON;
	private static CloudStatus previousClouds = CloudStatus.FANCY;
	private static long lastFrameNanos;

	private Freecam() {
	}

	public static boolean active() {
		return active;
	}

	public static Vec3 position() {
		return pos;
	}

	/** Called every tick from {@link Mirage}: enter/leave freecam to match the module + gate state. */
	public static void sync(Minecraft mc) {
		boolean want = Mirage.active(Modules.FREECAM) && mc.player != null && mc.level != null;
		if (want == active) {
			return;
		}
		if (want) {
			enter(mc);
		} else {
			exit(mc);
		}
	}

	/** Vanilla third-person sits the camera this far behind the eye; we match it so entering never clips the body. */
	private static final double THIRD_PERSON_BACK_DIST = 4.0;

	private static void enter(Minecraft mc) {
		active = true;
		// Start the camera BEHIND the avatar, not on the eye. Sitting it exactly on the eye puts it inside your own
		// head in third person, so vanilla renders the inside of your face for a frame before you fly out — the
		// "coord glitch" flash the recording shows. Offsetting back along the view keeps the body in shot and the
		// camera outside it, which is where vanilla third-person already is, so enabling freecam is seamless.
		Vec3 eye = mc.player.getEyePosition(1.0f);
		pos = eye.subtract(mc.player.getViewVector(1.0f).scale(THIRD_PERSON_BACK_DIST));
		lastFrameNanos = 0L;
		previousView = mc.options.getCameraType();
		// Third person renders the avatar where it stood (the "still show my character"); flip to first person
		// for a clean through-the-eyes fly. Body is the default — it is the better reveal shot.
		mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
		// Fancy clouds are 3D boxes at y192; flying the camera up fills the view with white sheets. Off while flying.
		previousClouds = mc.options.cloudStatus().get();
		mc.options.cloudStatus().set(CloudStatus.OFF);
	}

	private static void exit(Minecraft mc) {
		active = false;
		if (mc.options != null) {
			mc.options.setCameraType(previousView);
			mc.options.cloudStatus().set(previousClouds);
		}
	}

	/** Hard off (e.g. on disconnect): restore the view without needing the module state. */
	public static void off() {
		if (active) {
			exit(Minecraft.getInstance());
		}
	}

	/**
	 * Advance the camera, once per rendered frame (from {@code CameraMixin}). Movement is integrated against real
	 * elapsed time, not ticks, so it is smooth at any frame rate and does not step on the 20 Hz clock.
	 */
	public static void frame(Minecraft mc) {
		if (!active || mc.player == null) {
			return;
		}
		long nanos = System.nanoTime();
		double seconds = lastFrameNanos == 0L ? 0.0 : (nanos - lastFrameNanos) / 1_000_000_000.0;
		lastFrameNanos = nanos;
		if (seconds <= 0.0 || mc.gui.screen() != null) {
			// keep the clock current while a screen is open, or closing it would integrate the whole pause
			return;
		}
		seconds = Math.min(seconds, MAX_FRAME);

		// blocks per tick → per second (20 ticks), then × elapsed seconds
		double speed = (mc.options.keySprint.isDown() ? SPEED_FAST : SPEED) * 20.0 * seconds;

		double yaw = Math.toRadians(mc.player.getYRot());
		double fx = -Math.sin(yaw);
		double fz = Math.cos(yaw);
		double rx = -Math.cos(yaw);
		double rz = -Math.sin(yaw);

		double dx = 0, dy = 0, dz = 0;
		if (mc.options.keyUp.isDown()) {
			dx += fx;
			dz += fz;
		}
		if (mc.options.keyDown.isDown()) {
			dx -= fx;
			dz -= fz;
		}
		if (mc.options.keyLeft.isDown()) {
			dx -= rx;
			dz -= rz;
		}
		if (mc.options.keyRight.isDown()) {
			dx += rx;
			dz += rz;
		}
		if (mc.options.keyJump.isDown()) {
			dy += 1;
		}
		if (mc.options.keyShift.isDown()) {
			dy -= 1;
		}

		double len = Math.sqrt(dx * dx + dz * dz);
		if (len > 1.0) {
			dx /= len;
			dz /= len;
		}
		pos = pos.add(dx * speed, dy * speed, dz * speed);
	}
}
