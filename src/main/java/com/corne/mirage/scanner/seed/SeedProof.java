package com.corne.mirage.scanner.seed;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.corne.mirage.scanner.SeedWorld;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Does the seed prediction actually agree with reality? The other half of {@link SeedOres} - a
 * wrong ore prediction is invisible (a tidy box in mid-air that looks exactly like a right one),
 * so the project rule "generate, then verify by parsing back" is not optional here.
 *
 * <p>Two separate things can be wrong and need different proofs:
 * <ul>
 * <li><b>feature indexing</b> - is the right seed handed to the right ore? Proved headlessly by
 * {@link #indexingHolds}: run the same origin twice, once placing only ore features and once
 * placing everything and filtering to ore; a wrong global index or per-feature seed makes the two
 * disagree about <em>which</em> ore sits at a shared position, and nothing else reports it.</li>
 * <li><b>stub faithfulness</b> - is the terrain generated here the terrain the server has? Can
 * only be proved against a real world, so {@link #againstLoadedChunk} compares a prediction
 * against a chunk the server really sent (in-game only).</li>
 * </ul>
 *
 * <p>This is the 26.3 port; it is unchanged from 26.2 except that the ore table now lives in
 * {@link OreKeys} (the in-game {@code OreScan} module that held it on 26.2 is not restored yet),
 * and placed-ore lists are {@link SeedOres.Placed}.
 */
public final class SeedProof {

	public record Result(int predicted, int present, int found, int missing,
			int asAir, int asRock, int asOtherOre, int asSomethingElse) {

		public double precision() {
			return predicted == 0 ? 1.0 : (double) found / predicted;
		}

		public double recall() {
			return present == 0 ? 1.0 : (double) (present - missing) / present;
		}

		public Result plus(Result other) {
			return new Result(predicted + other.predicted, present + other.present,
					found + other.found, missing + other.missing,
					asAir + other.asAir, asRock + other.asRock,
					asOtherOre + other.asOtherOre, asSomethingElse + other.asSomethingElse);
		}

		public String summary() {
			if (predicted == 0) {
				return "nothing predicted in loaded chunks yet";
			}
			return Math.round(precision() * 100) + "% there"
					+ " | cave " + pct(asAir)
					+ " | rock " + pct(asRock)
					+ " | other ore " + pct(asOtherOre)
					+ " | built " + pct(asSomethingElse)
					+ "  (" + predicted + " checked)";
		}

		public String density() {
			return "predicted " + predicted + " vs " + present + " really in those chunks"
					+ (present == 0 ? "" : "  (x" + String.format("%.1f", (double) predicted / present) + ")");
		}

		private String pct(int n) {
			return Math.round((double) n / predicted * 100) + "%";
		}
	}

	private SeedProof() {
	}

	/**
	 * Diagnostic: run the same origin with and without vanilla's biome filter. Same numbers on
	 * both sides means the filter is innocent (it rejected nothing); a gap is the filter working.
	 */
	public static String biomeFilterProbe(SeedWorld world, int ox, int oz) {
		SeedOres filtered = new SeedOres(world);
		filtered.generateArea(ox, oz, 0);
		SeedOres unfiltered = new SeedOres(world);
		unfiltered.biomeCheck(false);
		unfiltered.generateArea(ox, oz, 0);
		return "with filter   [" + filtered.diagnostics() + "]\n  without filter["
				+ unfiltered.diagnostics() + "]";
	}

	/**
	 * Headless: ores-only and everything-then-filter must produce identical ore.
	 *
	 * @return the number of positions the two passes disagreed on - zero is the only pass mark
	 */
	public static int indexingHolds(SeedWorld world, int ox, int oz) {
		SeedOres oresOnly = new SeedOres(world);
		oresOnly.placeEverything(false);
		oresOnly.generateArea(ox, oz, 1);

		SeedOres everything = new SeedOres(world);
		everything.generateArea(ox, oz, 1);

		int disagreements = 0;
		int onlyOresOnly = 0;
		int onlyFull = 0;
		int wrongBlock = 0;
		int shared = 0;
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				Map<BlockPos, Block> a = oreMap(oresOnly.oresIn(ox + dx, oz + dz));
				Map<BlockPos, Block> b = oreMap(everything.oresIn(ox + dx, oz + dz));
				Set<BlockPos> all = new HashSet<>(a.keySet());
				all.addAll(b.keySet());
				for (BlockPos pos : all) {
					Block inA = a.get(pos);
					Block inB = b.get(pos);
					if (inA == inB) {
						shared++;
					} else if (inA == null) {
						onlyFull++;
						disagreements++;
					} else if (inB == null) {
						onlyOresOnly++;
						disagreements++;
					} else {
						wrongBlock++;
						disagreements++;
					}
				}
			}
		}
		lastBreakdown = "agree=" + shared + " onlyOresOnly=" + onlyOresOnly
				+ " onlyFullDecoration=" + onlyFull + " differentBlock=" + wrongBlock;
		int total = shared + disagreements;
		lastAgreement = total == 0 ? 0.0 : (double) shared / total;
		return disagreements;
	}

	private static String lastBreakdown = "";
	private static double lastAgreement = 1.0;

	public static double agreementRatio() {
		return lastAgreement;
	}

	public static String breakdown() {
		return lastBreakdown;
	}

	private static Map<BlockPos, Block> oreMap(List<SeedOres.Placed> placed) {
		Map<BlockPos, Block> out = new HashMap<>();
		if (placed == null) {
			return out;
		}
		for (SeedOres.Placed p : placed) {
			out.put(p.pos(), p.state().getBlock());
		}
		return out;
	}

	/**
	 * In game: compare a prediction against a chunk the server really sent. Only read, never
	 * requested. Mined-out ore counts against precision here exactly as a wrong prediction would.
	 */
	public static Result againstLoadedChunk(SeedOres ores, net.minecraft.world.level.chunk.ChunkAccess chunk) {
		ChunkPos pos = chunk.getPos();
		List<SeedOres.Placed> predicted = ores.oresIn(pos.x(), pos.z());
		if (predicted == null) {
			return new Result(0, 0, 0, 0, 0, 0, 0, 0);
		}

		Map<BlockPos, Block> actual = new HashMap<>();
		LevelChunkSection[] sections = chunk.getSections();
		int minSection = chunk.getMinSectionY();
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			int baseY = (minSection + i) << 4;
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						Block block = section.getBlockState(x, y, z).getBlock();
						if (OreKeys.keyOf(block) != null) {
							actual.put(new BlockPos((pos.x() << 4) + x, baseY + y, (pos.z() << 4) + z),
									block);
						}
					}
				}
			}
		}

		int found = 0;
		int asAir = 0;
		int asRock = 0;
		int asOtherOre = 0;
		int asSomethingElse = 0;
		Set<BlockPos> predictedAt = new HashSet<>();
		for (SeedOres.Placed p : predicted) {
			predictedAt.add(p.pos());
			Block there = actual.get(p.pos());
			if (there == p.state().getBlock()) {
				found++;
				continue;
			}
			BlockState real = chunk.getBlockState(p.pos());
			if (there != null) {
				asOtherOre++;
			} else if (real.isAir() || !real.getFluidState().isEmpty()) {
				asAir++;
			} else if (real.is(BlockTags.STONE_ORE_REPLACEABLES)
					|| real.is(BlockTags.BASE_STONE_NETHER)
					|| real.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)) {
				asRock++;
			} else {
				asSomethingElse++;
			}
		}
		int missing = 0;
		for (BlockPos at : actual.keySet()) {
			if (!predictedAt.contains(at)) {
				missing++;
			}
		}
		return new Result(predicted.size(), actual.size(), found, missing,
				asAir, asRock, asOtherOre, asSomethingElse);
	}

	/** A few concrete facts about one chunk, for the log. In-game only. */
	public static String sample(SeedOres ores, LevelChunk chunk) {
		ChunkPos pos = chunk.getPos();
		List<SeedOres.Placed> predicted = ores.oresIn(pos.x(), pos.z());
		StringBuilder out = new StringBuilder();
		if (predicted == null || predicted.isEmpty()) {
			return "no prediction for this chunk";
		}
		SeedOres.Placed first = predicted.get(0);
		out.append("first predicted ").append(first.state().getBlock())
				.append(" at ").append(first.pos())
				.append(" - world has ").append(chunk.getBlockState(first.pos()).getBlock());

		LevelChunkSection[] sections = chunk.getSections();
		int minSection = chunk.getMinSectionY();
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			int baseY = (minSection + i) << 4;
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						Block block = section.getBlockState(x, y, z).getBlock();
						if (OreKeys.keyOf(block) == null) {
							continue;
						}
						BlockPos at = new BlockPos((pos.x() << 4) + x, baseY + y, (pos.z() << 4) + z);
						out.append(" || first real ").append(block).append(" at ").append(at)
								.append(" - predicted there: ")
								.append(ores.predictsOreAt(at));
						return out.toString();
					}
				}
			}
		}
		return out.append(" || world has no ore in this chunk at all").toString();
	}

	/** How many of a chunk's columns have the surface the seed says they should. */
	public record Terrain(int columns, int close) {

		public double match() {
			return columns == 0 ? 1.0 : (double) close / columns;
		}

		public Terrain plus(Terrain other) {
			return new Terrain(columns + other.columns, close + other.close);
		}
	}
}
