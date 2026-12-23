package com.corne.mirage.render;

import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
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
		List<MovingBlockRenderState> mirage$blocks();
		List<BlockEntityRenderState> mirage$special();
	}

	private TextureTarget depth;
	private static <T extends net.minecraft.world.level.block.entity.BlockEntity> BlockEntityRenderState
			extractSpecial(Minecraft mc,T be,float partial,net.minecraft.world.phys.Vec3 eye){
		if(be.isRemoved() || !be.hasLevel() || !be.getType().isValid(be.getBlockState()))return null;
		// The ESP scanner already enforced range and loaded chunks. Vanilla's dispatcher
		// also checks the renderer's shorter shouldRender distance before extraction.
		var renderer=mc.getBlockEntityRenderDispatcher().getRenderer(be);
		if(renderer==null)return null;
		var extra=renderer.createRenderState();
		renderer.extractRenderState(be,extra,partial,eye,null);
		return extra;
	}
	private static final java.util.Map<LivingEntity,PlayerMotion> motion=new java.util.WeakHashMap<>();
	public static boolean selected(net.minecraft.world.entity.Entity e){
		return com.corne.mirage.Practice.entities().contains(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
	}


	public static void extract(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState level) {
		var models = ((Frame) level).mirage$models();
		models.clear();
		var blocks=((Frame)level).mirage$blocks();
		blocks.clear();
		var special=((Frame)level).mirage$special();
		special.clear();
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) return;
		if(Mirage.active(Modules.BLOCK_ESP)){
			for(var pos:WorldHighlights.visibleBlocks()){
				if(!frustum.isVisible(new net.minecraft.world.phys.AABB(pos)) || !mc.level.hasChunkAt(pos))continue;
				var state=mc.level.getBlockState(pos);
				String id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                if(!com.corne.mirage.Practice.blocks().contains(id) || MirageConfig.blockEsp.outlined(MirageConfig.blockEsp.get(id)))continue;
				if(state.hasBlockEntity()){
					var be=mc.level.getBlockEntity(pos);
					if(be!=null){
						var extra=extractSpecial(mc,be,delta.getGameTimeDeltaPartialTick(true),camera.position());
						if(extra!=null){extra.lightCoords=0xF000F0;special.add(extra);}
					}
				}
				if(state.getRenderShape()!=net.minecraft.world.level.block.RenderShape.MODEL)continue;
				var block=new MovingBlockRenderState();
				block.blockPos=block.randomSeedPos=pos;
				block.blockState=state;
				block.biome=mc.level.getBiome(pos);
				block.cardinalLighting=mc.level.cardinalLighting();
				block.lightEngine=mc.level.getLightEngine();
				blocks.add(block);
			}
		}
		boolean chams = Mirage.active(Modules.CHAMS);
		boolean trial = Mirage.active(Modules.TRIAL) && MirageConfig.trialMobs;
		boolean custom=Mirage.active(Modules.ENTITY_ESP);
		if (!chams && !trial && !custom) { motion.clear(); return; }
		var dispatcher = mc.getEntityRenderDispatcher();
		var ticks = mc.level.tickRateManager();
		// Traverse loaded entities independently of vanilla's wall occlusion and EntityCulling.
		for (var e : mc.level.entitiesForRendering()) {
			if (e == mc.player || e == camera.entity() || !e.isAlive() || e.isSpectator()
					|| e.distanceToSqr(mc.player) > 128 * 128
					|| !frustum.isVisible(e.getBoundingBox().inflate(2))) continue;
			boolean textured = chams && TrialTargets.matches(MirageConfig.chamsTargets, e);
			boolean red=trial && TrialTracker.isTrialMob(e);
			boolean model=custom && selected(e) && !MirageConfig.entityEsp.outlined(MirageConfig.entityEsp.get(
                    net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString()));
			if (!textured && !red && !model) continue;
			// EntityCulling can otherwise run basicTick, leaving last-visible pose samples in place.
			if(e instanceof LivingEntity)AnimationTicks.keepLive(e);
			float pt = delta.getGameTimeDeltaPartialTick(!ticks.isEntityFrozen(e));
			var state = dispatcher.extractEntity(e, pt);
			prepare(state, red);
			if (e instanceof LivingEntity actor && state instanceof net.minecraft.client.renderer.entity.state.HumanoidRenderState living
					&& !actor.isPassenger() && !actor.isSwimming() && !actor.isFallFlying() && !actor.isSleeping()
					&& !living.isUpsideDown) {
				motion.computeIfAbsent(actor,k->new PlayerMotion()).apply(living,mc.level.getGameTime(),pt,
						actor.getX(),actor.getZ(),actor.getYHeadRot(),actor.yBodyRot,
						actor.walkAnimation.position(),actor.walkAnimation.speed());
			}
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
		var blocks=((Frame)level).mirage$blocks();
		var special=((Frame)level).mirage$special();
		if (models.isEmpty() && blocks.isEmpty() && special.isEmpty()) {
			close();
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
			for(var block:blocks){
				var pos=block.blockPos;
				pose.pushPose();
				pose.translate(pos.getX()-eye.x,pos.getY()-eye.y,pos.getZ()-eye.z);
				nodes.submitMovingBlock(pose,block,EntityRenderState.NO_OUTLINE);
				pose.popPose();
			}
			for(var extra:special){
				var pos=extra.blockPos;
				pose.pushPose();
				pose.translate(pos.getX()-eye.x,pos.getY()-eye.y,pos.getZ()-eye.z);
				Minecraft.getInstance().getBlockEntityRenderDispatcher().submit(extra,pose,nodes,camera);
				pose.popPose();
			}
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
