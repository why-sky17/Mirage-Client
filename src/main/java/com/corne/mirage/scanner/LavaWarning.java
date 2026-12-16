package com.corne.mirage.scanner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import com.corne.mirage.scanner.seed.SeedOres;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Live and seed-predicted Nether fluids along the tunnel normal to the targeted face. */
public record LavaWarning(BlockPos target, Direction inward, BlockPos lava, int steps, boolean predicted) {
	private static final Direction[] SIDES = Direction.values();

	public static LavaWarning detect(Minecraft mc, SeedOres seed) {
		if (mc.level == null || mc.level.dimension() != Level.NETHER || mc.player == null
				|| !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
		var warning = nearest(hit.getBlockPos(), hit.getDirection().getOpposite(), seed, p -> liveFluid(mc, p));
		return warning != null && inRange(mc.gameRenderer.mainCamera().position(), warning.lava) ? warning : null;
	}

	/** Null means unavailable. EMPTY means the client knows this block is dry. */
	private static Fluid liveFluid(Minecraft mc, BlockPos p) {
		var chunk = mc.level.getChunkSource().getChunk(p.getX() >> 4, p.getZ() >> 4, false);
		return chunk == null ? null : chunk.getFluidState(p).getType();
	}

	public static LavaWarning nearest(BlockPos target, Direction inward, SeedOres seed,
			Function<BlockPos, Fluid> fluid) {
		var live = scan(target, inward, fluid);
		if (seed == null || (live != null && live.steps == 1)) return live;
		// Filter before scanning so a drained pocket cannot hide the next real hazard.
		var guess = scan(target, inward, p ->
				fluid.apply(p) == null && seed.predictsLava(p) ? Fluids.LAVA : Fluids.EMPTY);
		if (guess == null || (live != null && live.steps <= guess.steps)) return live;
		return new LavaWarning(target, inward, guess.lava, guess.steps, true);
	}

	public static void showPockets(Minecraft mc, SeedOres seed) {
		if (seed == null || mc.player == null || mc.level.dimension() != Level.NETHER) return;
		try (var collecting = mc.collectPerTickGizmos()) {
			collectPockets(seed, mc.gameRenderer.mainCamera().position(), LavaTexture.current(mc), mc.player.tickCount,
					p -> liveFluid(mc, p));
		}
	}

	private static final int RANGE = 17;

	private static boolean inRange(Vec3 eye, BlockPos pos) {
		return opacity(eye.distanceTo(Vec3.atCenterOf(pos))) > 0;
	}

	/** Fade in over the outer two blocks, then gradually brighten up to five blocks. */
	static int opacity(double distance) {
		double fraction = distance > 15 ? 0.35 * Math.max(0, RANGE - distance)
				: 1.0 - 0.03 * Math.max(0, distance - 5);
		return (int) Math.round(255 * fraction);
	}

	public static void collectPockets(SeedOres seed, Vec3 eye, LavaTexture texture, int tick,
			Function<BlockPos, Fluid> fluid) {
		BlockPos centre = BlockPos.containing(eye);
		int minX = (centre.getX() - RANGE) >> 4, maxX = (centre.getX() + RANGE) >> 4;
		int minZ = (centre.getZ() - RANGE) >> 4, maxZ = (centre.getZ() + RANGE) >> 4;
		List<BlockPos> nearby = new ArrayList<>();
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				for (BlockPos p : seed.lavaIn(x, z)) {
					if (!inRange(eye, p)) continue;
					Fluid current = fluid.apply(p);
					if (current == null || isLava(current)) nearby.add(p);
				}
			}
		}
		drawVisible(nearby, eye, texture, tick);
	}

	public static void collectBlocks(List<BlockPos> nearby, Vec3 eye, LavaTexture texture, int tick) {
		drawVisible(nearby.stream().filter(p -> inRange(eye, p)).toList(), eye, texture, tick);
	}

	private static void drawVisible(List<BlockPos> visible, Vec3 eye, LavaTexture texture, int tick) {
		if (visible.isEmpty()) return;
		List<OreScan.Vein> pockets = new ArrayList<>();
		for (var group : OreScan.cluster(visible)) pockets.add(new OreScan.Vein(group, 0xFFFF650E));
		VeinMesh.collect(pockets, eye, 0, true, texture, tick);
	}

	public static LavaWarning scan(BlockPos target, Direction inward, Function<BlockPos, Fluid> fluid) {
		BlockPos wall = target;
		for (int step = 1; step <= 4; step++) {
			BlockPos next = wall.relative(inward);
			if (isLava(fluid.apply(next))) return new LavaWarning(target, inward, next, step, false);
			for (Direction side : SIDES) {
				if (side.getAxis() == inward.getAxis()) continue;
				BlockPos neighbour = wall.relative(side);
				if (isLava(fluid.apply(neighbour))) return new LavaWarning(target, inward, neighbour, step, false);
			}
			wall = next;
		}
		return null;
	}

	private static boolean isLava(Fluid fluid) {
		return fluid == Fluids.LAVA || fluid == Fluids.FLOWING_LAVA;
	}

	public void mark() {
		int x = lava.getX(), y = lava.getY(), z = lava.getZ();
		Vec3 eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
		int alpha = opacity(eye.distanceTo(Vec3.atCenterOf(lava)));
		Esp.submit(List.of(), List.of(new Esp.Outline(x, y, z, x + 1, y + 1, z + 1,
				(alpha << 24) | (steps == 1 ? 0xFF4830 : 0xFFAC3E))));
	}

	public void render(GuiGraphicsExtractor g, Minecraft mc) {
		if (mc.level.dimension() != Level.NETHER || !(mc.hitResult instanceof BlockHitResult hit)
				|| hit.getType() != HitResult.Type.BLOCK || !target.equals(hit.getBlockPos())
				|| inward != hit.getDirection().getOpposite()) return;
		String label = (predicted ? "LAVA (seed)" : "LAVA")
				+ (steps == 1 ? "  /  This block" : "  /  " + steps + " blocks ahead");
		int width = mc.font.width(label);
		int x = (mc.getWindow().getGuiScaledWidth() - width) / 2;
		int y = mc.getWindow().getGuiScaledHeight() / 2 - 30;
		int accent = steps == 1 ? 0xFFFF6550 : 0xFFFFBE62;
		g.fill(x - 6, y - 4, x + width + 6, y + 12, 0xED1A1010);
		g.fill(x - 6, y - 4, x - 4, y + 12, accent);
		g.text(mc.font, label, x, y, accent, false);
	}
}
