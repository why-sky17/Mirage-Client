package com.corne.mirage.render;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.feature.LogoutSpots;
import com.corne.mirage.feature.TrialTargets;
import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Per-frame outlines, tracers and logout markers.
 * Textured Chams has its own entity pass and never draws a bounding box.
 */
public final class RenderCheats {

	/** How far out we bother drawing — well past normal combat range, under render distance. */
	private static final double RANGE = 128.0;
	/** Tracers fan out from this far in front of the eye (at the crosshair), never from the eye itself. */
	private static final double TRACER_ORIGIN_AHEAD = 0.5;
	/** Tracer line thickness — deliberately chunky; a thin line was easy to lose against the world. */
	private static final float TRACER_EDGE = 3.5F;
	private RenderCheats() {
	}

	/** Called once per frame from {@code LevelRendererMixin} (render thread, just before gizmos are finalized). */
	public static void submitPerFrame(Minecraft mc) {
		if (mc.level == null || mc.player == null) {
			return;
		}
		// The whole render layer only draws where the gate allows it (everywhere except the hardcoded blacklist).
		if (!Mirage.cheatsActive()) {
			return;
		}

		boolean esp = Mirage.active(Modules.ESP) && mc.debugEntries.isCurrentlyEnabled(
				net.minecraft.client.gui.components.debug.DebugScreenEntries.ENTITY_HITBOXES);
		boolean tracers = Modules.TRACERS.enabled;
		boolean selections = Mirage.active(Modules.ENTITY_ESP);
		float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		// Tracers start at the crosshair, not the eye. A gizmo line from the exact camera origin sits on the near
		// plane and renders as nothing — which is why tracers looked completely dead — so nudge the origin forward
		// along the view vector. The line then visibly fans from the crosshair out to each selected target.
		org.joml.Vector3fc fwd = mc.gameRenderer.mainCamera().forwardVector();
		Vec3 tracerOrigin = cam.add(fwd.x() * TRACER_ORIGIN_AHEAD, fwd.y() * TRACER_ORIGIN_AHEAD, fwd.z() * TRACER_ORIGIN_AHEAD);
		double r2 = RANGE * RANGE;

		try (var collecting = mc.levelRenderer.collectPerFrameRenderThreadGizmos()) {
			WorldHighlights.collect(cam);
			if (esp || selections || tracers) for (Entity e : mc.level.entitiesForRendering()) {
				if (e == mc.player || e == mc.getCameraEntity() || !e.isAlive()) {
					continue;
				}
				if (e.distanceToSqr(mc.player) > r2) {
					continue;
				}
				boolean wEsp = esp && e instanceof net.minecraft.world.entity.player.Player && !e.isSpectator();
				boolean selected = selections && Chams.selected(e);
				boolean marker = selected && (MirageConfig.entityStyle==MirageConfig.Highlight.TINT
						|| MirageConfig.entityStyle==MirageConfig.Highlight.BOTH && !(e instanceof net.minecraft.world.entity.LivingEntity));
				boolean wTracer = selected && MirageConfig.entityLines || tracers && TrialTargets.matches(MirageConfig.tracerTargets, e);
				if (!wEsp && !marker && !wTracer) continue;
				// Shift the tick-position box to the frame's interpolated position — this is what makes it smooth.
				Vec3 shift = e.getPosition(pt).subtract(e.position());
				AABB box = e.getBoundingBox().move(shift);

				if (wEsp) {
					var bounds = e.getBoundingBox();
					if (!MirageConfig.hbInvisible) bounds = com.corne.mirage.feature.Combat.pickBox(e,bounds);
					Gizmos.cuboid(bounds.move(shift),GizmoStyle.stroke(MirageConfig.espColor,1.0F)).setAlwaysOnTop();
				}
				if (marker) {
					Gizmos.cuboid(box,GizmoStyle.fill(0x55000000 | (MirageConfig.espColor&0xffffff))).setAlwaysOnTop();
				}
				if (wTracer) {
					// Aim at the target's mid-height (eye-ish), not the box centre, so the line reads as a lock-on.
					Vec3 aim = new Vec3(box.getCenter().x, box.minY + (box.maxY - box.minY) * 0.85, box.getCenter().z);
					Gizmos.line(tracerOrigin, aim, MirageConfig.tracerColor, TRACER_EDGE).setAlwaysOnTop();
				}
			}

			if (Modules.LOGOUT.enabled) {
				long now = System.nanoTime();
				for (LogoutSpots.Spot spot : LogoutSpots.spots()) drawSpot(spot, cam, now);
			}
		}
	}

	private static void drawSpot(LogoutSpots.Spot spot, Vec3 camera, long now) {
		Vec3 p = spot.pos();
		double distance = camera.distanceTo(p);
		if (distance > RANGE) return;
		// Match a standing player's nametag. Keep the two lines readable as one unit.
		float scale = (float) Math.max(.24, distance * .039);
		Vec3 label = p.add(0, 1.98, 0);
		Gizmos.billboardText(spot.name(), label,
				TextGizmo.Style.whiteAndCentered().withScale(scale)).setAlwaysOnTop();
		Gizmos.billboardText("Offline " + spot.age(now) + "  ?  " + Math.round(distance) + "m",
				label.add(0, -scale * 1.14, 0),
				TextGizmo.Style.forColorAndCentered(0xffcdc3da).withScale(scale * .80F)).setAlwaysOnTop();
	}
}
