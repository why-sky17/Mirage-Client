package com.corne.mirage.scanner;

import java.util.ArrayList;
import java.util.List;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;

import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/**
 * Through-wall gizmos have no depth buffer. Subtract the silhouettes of nearer veins
 * before submitting the translucent fills. All clipping is in world space, using the
 * planes through the eye and the outline edges, independent of FOV or screen size.
 */
final class VeinMesh implements Gizmo {
	record Piece(List<Vec3> points, int color, boolean line) {}
	private record Edge(Vec3 a, Vec3 b) {}
	record Shadow(Vec3 direction, double radius, List<Vec3> planes) {
		boolean overlaps(Shadow other, Vec3 center, Vec3 half) {
			double sum = radius + other.radius;
			if (direction.distanceToSqr(other.direction) > sum * sum) return false;
			// Reject the whole box if even its nearest corner is outside one plane.
			// This also avoids splitting faces along imaginary extensions of distant edges.
			for (Vec3 n : planes) {
				double extent = Math.abs(n.x) * half.x + Math.abs(n.y) * half.y + Math.abs(n.z) * half.z;
				if (center.dot(n) + extent < -1e-8) return false;
			}
			return true;
		}
	}

	private final List<Piece> pieces;

	private VeinMesh(List<Piece> pieces) {
		this.pieces = pieces;
	}

	private record Cell(OreTint box, Set<Edge> boundary) {}

	static void collect(List<OreScan.Vein> veins, Vec3 eye, int range) {
		collect(veins, eye, range, false, null, 0);
	}

	static void collect(List<OreScan.Vein> veins, Vec3 eye, int range, boolean pockets, LavaTexture lava, int tick) {
		List<Cell> cells = new ArrayList<>();
        boolean compact = !pockets && SkybaseClient.config().lowQuality;
		for (var vein : veins) {
			var v = vein.bounds();
			double distance = Math.sqrt(eye.distanceToSqr((v.minX() + v.maxX()) * 0.5,
					(v.minY() + v.maxY()) * 0.5, (v.minZ() + v.maxZ()) * 0.5));
			int alpha = pockets ? LavaWarning.opacity(distance) : SeedFade.alpha(distance, range);
            if (alpha == 0) continue;
			long volume = (long) (v.maxX() - v.minX()) * (v.maxY() - v.minY()) * (v.maxZ() - v.minZ());
			if (compact || volume == vein.blocks().size() && (!pockets || volume == 1)) {
				cells.add(new Cell(new OreTint(v.minX(), v.minY(), v.minZ(),
						v.maxX(), v.maxY(), v.maxZ(), v.argb(), eye, alpha, 0), null));
				continue;
			}
			// A concave outline cannot act as one convex clipping cone. Keep the
			// occupied cells and cancel seams across their exposed, front-facing faces.
			Set<Edge> boundary = new HashSet<>();
			var occupied = new Long2IntOpenHashMap(vein.blocks().size());
			for (BlockPos p : vein.blocks()) occupied.put(p.asLong(), v.argb());
			for (BlockPos p : vein.blocks()) {
				int cellAlpha = pockets ? LavaWarning.opacity(eye.distanceTo(Vec3.atCenterOf(p))) : alpha;
				var box = OreTint.cell(p, v.argb(), eye, cellAlpha, occupied);
				box.faces((a, b, c, d, color) -> edges(boundary, a, b, c, d), 1);
				cells.add(new Cell(box, boundary));
			}
		}
		cells.sort(Comparator.comparingDouble(c -> c.box.distanceSquared()));
		List<Shadow> nearer = new ArrayList<>();
        List<Piece> batch = new ArrayList<>();
		for (Cell cell : cells) {
			OreTint box = cell.box;
			boolean animated = lava != null && box.distanceSquared() < 100;
			List<Piece> faces = new ArrayList<>(animated ? 256 : 3);
			List<Edge> rim = new ArrayList<>(6);
			box.faces((a, b, c, d, color) -> {
				if (animated) {
					lava.face(a, b, c, d, tick, box.alpha(), (p, q, r, s, rgb) ->
							faces.add(new Piece(List.of(p, q, r, s), rgb, false)));
				} else {
					faces.add(new Piece(List.of(a, b, c, d), color, false));
				}
				if (box.hiddenFaces() == 0) edges(rim, a, b, c, d);
			}, 1);
			if (faces.isEmpty()) continue;
			// The occluder is a closed cube even when some faces are internal.
			if (box.hiddenFaces() != 0) box.faces((a, b, c, d, color) -> edges(rim, a, b, c, d), 1, 0);
			Vec3 half = new Vec3(box.x1() - box.x0(), box.y1() - box.y0(), box.z1() - box.z0()).scale(0.5);
			Vec3 center = half.add(box.x0(), box.y0(), box.z0()).subtract(eye);
			List<Vec3> planes = new ArrayList<>(rim.size());
			int stroke = ARGB.color(pockets ? box.alpha() : Math.min(255, Math.min(box.alpha() * 2, box.alpha() + 72)), box.color());
			for (Edge edge : rim) {
				Vec3 normal = edge.a.subtract(eye).cross(edge.b.subtract(eye)).normalize();
				planes.add(normal.dot(center) < 0 ? normal.scale(-1) : normal);
				if (!animated && (cell.boundary == null || cell.boundary.contains(edge))) {
					faces.add(new Piece(List.of(edge.a, edge.b), stroke, true));
				}
			}
			// Conservative unit-sphere bound keeps disjoint boxes out of polygon clipping.
			Shadow current = new Shadow(center.normalize(), 2 * half.length() / center.length(), planes);
			List<Piece> visible = faces;
			for (Shadow shadow : nearer) {
				if (!shadow.overlaps(current, center, half)) continue;
				List<Piece> next = new ArrayList<>();
				for (Piece piece : visible) subtract(piece, shadow, eye, next);
				visible = next;
				if (visible.isEmpty()) break;
			}
			if (!visible.isEmpty()) {
				batch.addAll(visible);
				nearer.add(current);
            }
        }
        if (!batch.isEmpty()) Gizmos.addGizmo(new VeinMesh(batch)).setAlwaysOnTop();
	}

	/** Adjacent front faces share a reversed edge. Cancel it to outline the silhouette once. */
	private static void edges(Collection<Edge> rim, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
		edge(rim, a, b);
		edge(rim, b, c);
		edge(rim, c, d);
		edge(rim, d, a);
	}

	private static void edge(Collection<Edge> rim, Vec3 a, Vec3 b) {
		if (!rim.remove(new Edge(b, a))) rim.add(new Edge(a, b));
	}

	private static double distance(Vec3 p, Vec3 eye, Vec3 n) {
		return (p.x - eye.x) * n.x + (p.y - eye.y) * n.y + (p.z - eye.z) * n.z;
	}

	/** Each split emits the outside fragment once. Only the inside can still be covered. */
	static void subtract(Piece piece, Shadow shadow, Vec3 eye, List<Piece> output) {
		List<Vec3> points = piece.points;
		// Adjacent faces often touch a shadow without entering it. Splitting at
		// that contact produces zero-length lines and zero-area polygons.
		for (Vec3 n : shadow.planes) {
			double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
			for (Vec3 p : points) {
				double d = distance(p, eye, n);
				min = Math.min(min, d);
				max = Math.max(max, d);
			}
			if (min < -1e-8 && max <= 1e-8) {
				output.add(piece);
				return;
			}
		}
		for (Vec3 n : shadow.planes) {
			int outside = 0;
			for (Vec3 p : points) if (distance(p, eye, n) < -1e-8) outside++;
			if (outside == 0) continue;
			if (outside == points.size()) {
				output.add(new Piece(points, piece.color, piece.line));
				return;
			}
			List<Vec3> keep = new ArrayList<>(), rest = new ArrayList<>();
			Vec3 prev = points.getLast();
			for (int i = 0; i < points.size(); i++) {
				Vec3 p = points.get(i);
				double a = distance(prev, eye, n), b = distance(p, eye, n);
				if ((!piece.line || i > 0) && (a < -1e-8) != (b < -1e-8)) {
					Vec3 hit = prev.lerp(p, Math.clamp(a / (a - b), 0.0, 1.0));
					keep.add(hit);
					rest.add(hit);
				}
				(b < -1e-8 ? keep : rest).add(p);
				prev = p;
			}
			output.add(new Piece(keep, piece.color, piece.line));
			points = rest;
		}
	}

	@Override
	public void emit(GizmoPrimitives out, float fade) {
		for (Piece piece : pieces) {
			List<Vec3> p = piece.points;
			int color = ARGB.multiplyAlpha(piece.color, fade);
			if (piece.line) {
				out.addLine(p.get(0), p.get(1), color, 1.5F);
			} else if (p.size() == 4) {
				out.addQuad(p.get(0), p.get(1), p.get(2), p.get(3), color);
			} else {
				out.addTriangleFan(p.toArray(Vec3[]::new), color);
			}
		}
	}
}
