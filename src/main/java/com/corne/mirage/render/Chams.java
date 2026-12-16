package com.corne.mirage.render;

import java.util.List;
import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.feature.TrialTargets;
import com.corne.mirage.scanner.TrialTracker;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import com.corne.mirage.module.Modules;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;

/** A second vanilla entity pass. Only the depth attachment is private to Chams. */
public final class Chams {
	public interface Frame {
		List<EntityRenderState> mirage$models();
	}

	private TextureTarget depth;

	public static void extract(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState level) {
		var models = ((Frame) level).mirage$models();
		models.clear();
		boolean chams = Mirage.active(Modules.CHAMS);
		boolean trial = Mirage.active(Modules.TRIAL) && MirageConfig.trialMobs;
		if (!chams && !trial) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) return;
		var dispatcher = mc.getEntityRenderDispatcher();
		var ticks = mc.level.tickRateManager();
		// Traverse loaded entities independently of vanilla's wall occlusion and EntityCulling.
		for (var e : mc.level.entitiesForRendering()) {
			if (e == mc.player || e == camera.entity() || !e.isAlive() || e.isSpectator()
					|| e.distanceToSqr(mc.player) > 128 * 128
					|| !frustum.isVisible(e.getBoundingBox().inflate(2))) continue;
			boolean textured = chams && TrialTargets.matches(MirageConfig.chamsTargets, e);
			if (!textured && !(trial && TrialTracker.isTrialMob(e))) continue;
			float pt = delta.getGameTimeDeltaPartialTick(!ticks.isEntityFrozen(e));
			var state = dispatcher.extractEntity(e, pt);
			prepare(state, !textured);
			models.add(state);
		}
	}

	public static void prepare(EntityRenderState state, boolean trialTint) {
		// Use the base model's depth-tested overlay once, even where limbs cross.
		if (trialTint && state instanceof LivingEntityRenderState living) living.hasRedOverlay = true;
		// Leave skins, armor, held-item layers, pose, animation and equipment glint intact.
		state.nameTag = null;
		state.scoreText = null;
		state.outlineColor = EntityRenderState.NO_OUTLINE;
		state.shadowPieces.clear();
		state.leashStates = null;
		state.lightCoords = 0xF000F0;
	}

	public void draw(GameRenderer game, EntityRenderDispatcher dispatcher, LevelRenderState level) {
		var models = ((Frame) level).mirage$models();
		if (models.isEmpty()) {
			if (!Modules.CHAMS.enabled && !(Modules.TRIAL.enabled && MirageConfig.trialMobs)) close();
			return;
		}
		var camera = level.cameraRenderState;
		var target = game.mainRenderTarget();
		if (target.width <= 0 || target.height <= 0) return;
		if (depth == null) {
			depth = new TextureTarget("Mirage Chams depth", target.width, target.height, null, GpuFormat.D32_FLOAT);
		} else if (target.width != depth.width || target.height != depth.height) {
			depth.resize(target.width, target.height);
		}

		// The world frame has closed and popped its view transform. Restore that exact view
		// while preparing a fresh feature batch, with conventional transparency for this pass.
		var view = RenderSystem.getModelViewStack();
		view.pushMatrix();
		try {
			view.mul(camera.viewRotationMatrix);
			var nodes = new SubmitNodeStorage();
			nodes.setUseImprovedTransparency(false);
			var pose = new PoseStack();
			var eye = camera.pos;
			for (var state : models) {
				dispatcher.submit(state, camera, state.x - eye.x, state.y - eye.y, state.z - eye.z, pose, nodes);
			}
			try (var frame = game.featureRenderDispatcher().prepareFrame(nodes)) {
				if (frame.isEmpty()) return;
				// Vanilla 26.3 uses reversed depth. Preserve world color and clear only our depth.
				try (var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
						() -> "Mirage textured models", target.getColorTextureView(), Optional.empty(),
						depth.getDepthTextureView(), OptionalDouble.of(0))) {
					RenderSystem.bindDefaultUniforms(pass);
					FeatureRenderDispatcher.renderAllFeatures(pass, frame);
				}
			}
		} finally {
			view.popMatrix();
		}
	}

	public void close() {
		if (depth != null) depth.destroyBuffers();
		depth = null;
	}
}
