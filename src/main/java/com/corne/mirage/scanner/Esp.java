package com.corne.mirage.scanner;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Through-wall coloured markers — the one piece of tech every detector here needs.
 *
 * <h2>26.2 rewrote this, and made it shorter</h2>
 *
 * <p>The 1.21.11 version next door builds the six faces of every box by hand, vertex by
 * vertex, into a {@code MultiBufferSource} from a {@link net.fabricmc} world-render event,
 * and gets its see-through behaviour by borrowing {@code RenderTypes.textBackgroundSeeThrough()}
 * — vanilla's nameplate background, picked because it already has {@code NO_DEPTH_TEST} and
 * needs no access widener. Roughly a hundred lines of quads and winding.
 *
 * <p>None of that exists here, in both directions:
 *
 * <ul>
 *   <li><b>The hook is gone.</b> Fabric API 0.157.0 for 26.2 has no {@code WorldRenderEvents}
 *       and no {@code MultiBufferSource}; world drawing goes through a submit graph now.</li>
 *   <li><b>The job has a vanilla answer.</b> 26.2 ships <b>gizmos</b> — debug-draw primitives
 *       with exactly the two shapes this file ever wanted. {@code GizmoStyle.fill} is the solid
 *       block, {@code GizmoStyle.stroke} is the twelve edges, and
 *       {@code GizmoProperties.setAlwaysOnTop()} is the see-through pass, as a first-class
 *       option rather than a render type borrowed from name tags.</li>
 * </ul>
 *
 * <p>So the manual geometry is gone. What is left is the shape of the data, unchanged, because
 * the callers have not changed.
 *
 * <h2>Where this must be called from</h2>
 *
 * <p><b>The client tick, inside {@link Minecraft#collectPerTickGizmos()}.</b>
 * {@code Gizmos.addGizmo} writes to a {@code ThreadLocal} collector; with nothing bound, every
 * call is silently a no-op and nothing draws. That is the whole failure mode of this file in
 * 26.2 and it looks exactly like a detector that found nothing, so {@link #submit} opens the
 * collection itself rather than trusting the caller to be inside one.
 *
 * <p>Gizmos added in a tick are drained and drawn for that tick, so this is re-submitted every
 * tick rather than kept. {@code persistForMillis} exists, but a marker that outlives the scan
 * that produced it is a marker standing where a chest used to be.
 */
public final class Esp {

	/** One marked block: where it is and what colour to draw it. */
	public record Box(BlockPos pos, int argb) {
	}

	/**
	 * The edges of a volume, in absolute world coordinates. {@code max} is exclusive, so a
	 * structure bounding box must pass {@code maxX + 1} and so on to enclose its last block.
	 */
	public record Outline(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int argb) {
	}

	/** How far a box is inset from the block's faces, to avoid z-fighting with terrain. */
	private static final double INSET = 0.002;

	/** Edge thickness for an outline. Thin enough to see past, thick enough to read far off. */
	private static final float EDGE = 2.0F;

	/**
	 * Half-size of a dot marker. A dot is a small cube centred in the block rather than a filled
	 * block face, for things that are a <em>point</em> and not a volume: a footstep, a lone chest.
	 * A full-block fill for each of those reads as "the whole block is on fire", and a screenful of
	 * them is the mess the base finder used to draw.
	 */
	private static final double DOT_HALF = 0.17;

	private Esp() {
	}

	/** Fill alpha for a tinted volume — faint, so a base reads as a wash of colour, not a wall. */
	private static final int FILL_ALPHA = 0x2E;

	public static void submit(List<Box> boxes) {
		submit(boxes, List.of());
	}

	/**
	 * Tinted volumes: each outline is drawn as a faint translucent fill <em>and</em> a solid edge.
	 * The base finder uses this so a base reads as a whole coloured box rather than a wire frame —
	 * "make it a whole tint, and not just an outline". The outline's argb is the edge colour; the
	 * fill is the same hue at low alpha.
	 */
	public static void submitVolumes(List<Outline> volumes) {
		if (volumes.isEmpty()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		try (var collecting = mc.collectPerTickGizmos()) {
			for (Outline o : volumes) {
				AABB box = new AABB(o.minX(), o.minY(), o.minZ(), o.maxX(), o.maxY(), o.maxZ());
				int edge = o.argb() | 0xFF000000;
				int fill = (o.argb() & 0xFFFFFF) | (FILL_ALPHA << 24);
				Gizmos.cuboid(box, GizmoStyle.fill(fill)).setAlwaysOnTop();
				Gizmos.cuboid(box, GizmoStyle.stroke(edge, EDGE)).setAlwaysOnTop();
			}
		}
	}

	/** Player and camera can be far apart in third person or freecam. */
	public static void submitStructures(List<Outline> volumes) {
		if (volumes.isEmpty()) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		try (var collecting = mc.collectPerTickGizmos()) {
			collectStructures(volumes, mc.player.position(), mc.gameRenderer.mainCamera().position());
		}
	}

	public static void collectStructures(List<Outline> volumes, Vec3 player, Vec3 eye) {
		for (Outline o : volumes) {
			AABB box = new AABB(o.minX(), o.minY(), o.minZ(), o.maxX(), o.maxY(), o.maxZ());
			if (box.contains(player) || box.contains(eye)) continue;
			// Only draw the front surfaces so the far wall never doubles the tint.
			OreTint faces = new OreTint(o.minX(), o.minY(), o.minZ(), o.maxX(), o.maxY(), o.maxZ(),
					o.argb(), eye, FILL_ALPHA, 0);
			Gizmos.addGizmo(faces).setAlwaysOnTop();
			Gizmos.cuboid(box, GizmoStyle.stroke(o.argb(), EDGE)).setAlwaysOnTop();
		}
	}

	/** One entity's bounding box and the colour to draw it — a double-precision volume. */
	public record AabbVolume(AABB box, int argb) {
	}

	/**
	 * Tinted boxes around arbitrary {@link AABB}s — for entities (item frames, armour stands, dropped
	 * items), whose bounds are doubles and move, unlike the integer block {@link Outline}. Same look
	 * as {@link #submitVolumes}: a faint fill plus a solid edge, through walls.
	 */
	public static void submitAabbVolumes(List<AabbVolume> vols) {
		if (vols.isEmpty()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		try (var collecting = mc.collectPerTickGizmos()) {
			for (AabbVolume v : vols) {
				int edge = v.argb() | 0xFF000000;
				int fill = (v.argb() & 0xFFFFFF) | (FILL_ALPHA << 24);
				Gizmos.cuboid(v.box(), GizmoStyle.fill(fill)).setAlwaysOnTop();
				Gizmos.cuboid(v.box(), GizmoStyle.stroke(edge, EDGE)).setAlwaysOnTop();
			}
		}
	}

	/**
	 * Small centred markers, one per block. Used where the thing is a point rather than a
	 * volume — a heard footstep, a stray container — so a cluster of them stays legible instead
	 * of blending into one wall of translucent colour.
	 */
	public static void submitDots(List<Box> dots) {
		if (dots.isEmpty()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		try (var collecting = mc.collectPerTickGizmos()) {
			for (Box d : dots) {
				BlockPos p = d.pos();
				double cx = p.getX() + 0.5;
				double cy = p.getY() + 0.5;
				double cz = p.getZ() + 0.5;
				Gizmos.cuboid(new AABB(cx - DOT_HALF, cy - DOT_HALF, cz - DOT_HALF,
								cx + DOT_HALF, cy + DOT_HALF, cz + DOT_HALF),
						GizmoStyle.fill(d.argb()))
						.setAlwaysOnTop();
			}
		}
	}

	public static void submit(List<Box> boxes, List<Outline> outlines) {
		if (boxes.isEmpty() && outlines.isEmpty()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		// Binds the thread-local collector. Without it Gizmos.addGizmo does nothing at all,
		// quietly - see the class note.
		try (var collecting = mc.collectPerTickGizmos()) {
			for (Box box : boxes) {
				BlockPos p = box.pos();
				Gizmos.cuboid(new AABB(
								p.getX() + INSET, p.getY() + INSET, p.getZ() + INSET,
								p.getX() + 1 - INSET, p.getY() + 1 - INSET, p.getZ() + 1 - INSET),
						GizmoStyle.fill(box.argb()))
						.setAlwaysOnTop();
			}
			for (Outline o : outlines) {
				// Stroke, not fill: a 60x40x60 ancient city drawn as solid translucent faces
				// is a wall of colour you cannot see past. Only its edges are drawn - the same
				// decision the 1.21.11 version makes with twelve thin cuboids, except that
				// here one call says it.
				Gizmos.cuboid(new AABB(o.minX(), o.minY(), o.minZ(), o.maxX(), o.maxY(), o.maxZ()),
								GizmoStyle.stroke(o.argb(), EDGE))
						.setAlwaysOnTop();
			}
		}
	}
}
