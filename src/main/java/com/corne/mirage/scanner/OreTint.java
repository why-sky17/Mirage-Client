package com.corne.mirage.scanner;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/** Translucent SeedRay volumes. Face lighting is fixed in world space, even underground. */
public record OreTint(int x0, int y0, int z0, int x1, int y1, int z1, int color, Vec3 eye, int alpha, int hiddenFaces)
		implements Gizmo {

	public static void submit(List<Esp.Box> blocks, List<OreScan.Vein> veins) {
		if (blocks.isEmpty() && veins.isEmpty()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		try (var collecting = mc.collectPerTickGizmos()) {
			collect(blocks, veins, mc.gameRenderer.mainCamera().position(), SkybaseClient.config().oreFadeRange());
		}
	}

	private static final int UP = 1, DOWN = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32;

	private static final int NEAR_ALPHA = 172;
	private static final int FAR_ALPHA = 56;

	/** The fade distance marks minimum brightness, never a hard visibility cutoff. */
	public static int opacity(double distance, int range) {
		if (range == 0) {
			return NEAR_ALPHA;
		}
		double near = Math.min(12, range / 3.0);
		double t = Math.clamp((distance - near) / (range - near), 0.0, 1.0);
		return NEAR_ALPHA - (int) Math.round((NEAR_ALPHA - FAR_ALPHA) * t * t * (3 - 2 * t));
	}

	/** Use the actual camera, including freecam and third person. */
	public static void collect(List<Esp.Box> blocks, List<OreScan.Vein> veins, Vec3 eye, int range) {
		List<OreTint> markers = new ArrayList<>(blocks.size() + veins.size());
		// Adjacent cubes used to blend through one another at shared faces. Only
		// suppress faces between visible neighbours of the same colour, across chunks too.
		Long2IntOpenHashMap visible = new Long2IntOpenHashMap(blocks.size());
		for (Esp.Box b : blocks) {
			visible.put(b.pos().asLong(), b.argb());
		}
		for (Esp.Box b : blocks) {
			BlockPos p = b.pos();
			int alpha = opacity(eye.distanceTo(Vec3.atCenterOf(p)), range);
			markers.add(cell(p, b.argb(), eye, alpha, visible));
		}
		markers.sort(Comparator.comparingDouble(OreTint::distanceSquared).reversed());
		for (OreTint marker : markers) {
			Gizmos.addGizmo(marker).setAlwaysOnTop();
		}
		if (!veins.isEmpty()) VeinMesh.collect(veins, eye, range);
	}

	static OreTint cell(BlockPos p, int color, Vec3 eye, int alpha, Long2IntOpenHashMap visible) {
		int x = p.getX(), y = p.getY(), z = p.getZ();
		int hidden = 0;
		if (visible.get(BlockPos.asLong(x, y + 1, z)) == color) hidden |= UP;
		if (visible.get(BlockPos.asLong(x, y - 1, z)) == color) hidden |= DOWN;
		if (visible.get(BlockPos.asLong(x, y, z - 1)) == color) hidden |= NORTH;
		if (visible.get(BlockPos.asLong(x, y, z + 1)) == color) hidden |= SOUTH;
		if (visible.get(BlockPos.asLong(x - 1, y, z)) == color) hidden |= WEST;
		if (visible.get(BlockPos.asLong(x + 1, y, z)) == color) hidden |= EAST;
		return new OreTint(x, y, z, x + 1, y + 1, z + 1, color, eye, alpha, hidden);
	}

	double distanceSquared() {
		return eye.distanceToSqr((x0 + x1) * 0.5, (y0 + y1) * 0.5, (z0 + z1) * 0.5);
	}

	@FunctionalInterface
	interface FaceSink {
		void addQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color);
	}

	@Override
	public void emit(GizmoPrimitives out, float fade) {
		faces(out::addQuad, fade);
	}

	void faces(FaceSink out, float fade) {
		faces(out, fade, hiddenFaces);
	}

	void faces(FaceSink out, float fade, int hiddenFaces) {
		// Do our own face selection. With depth disabled, drawing the far faces as well
		// doubles the opacity and blends the underside into the highlight.
		int tint = ARGB.color(Math.round(alpha * fade), color);
		Vec3 a = new Vec3(x0, y0, z0);
		Vec3 b = new Vec3(x1, y0, z0);
		Vec3 c = new Vec3(x1, y0, z1);
		Vec3 d = new Vec3(x0, y0, z1);
		Vec3 e = new Vec3(x0, y1, z0);
		Vec3 f = new Vec3(x1, y1, z0);
		Vec3 g = new Vec3(x1, y1, z1);
		Vec3 h = new Vec3(x0, y1, z1);

		if (eye.y > y1 && (hiddenFaces & UP) == 0) {
			out.addQuad(e, h, g, f, ARGB.srgbLerp(0.13F, tint, tint | 0xFFFFFF));
		} else if (eye.y < y0 && (hiddenFaces & DOWN) == 0) {
			out.addQuad(a, b, c, d, ARGB.scaleRGB(tint, 0.50F));
		}
		if (eye.z > z1 && (hiddenFaces & SOUTH) == 0) {
			out.addQuad(d, c, g, h, ARGB.scaleRGB(tint, 0.88F));
		} else if (eye.z < z0 && (hiddenFaces & NORTH) == 0) {
			out.addQuad(a, e, f, b, ARGB.scaleRGB(tint, 0.88F));
		}
		if (eye.x > x1 && (hiddenFaces & EAST) == 0) {
			out.addQuad(b, f, g, c, ARGB.scaleRGB(tint, 0.68F));
		} else if (eye.x < x0 && (hiddenFaces & WEST) == 0) {
			out.addQuad(a, d, h, e, ARGB.scaleRGB(tint, 0.68F));
		}
	}
}
