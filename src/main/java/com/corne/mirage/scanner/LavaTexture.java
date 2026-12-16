package com.corne.mirage.scanner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.AnimationFrame;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.world.phys.Vec3;

/** Sample the active pack at vanilla resolution. Gizmo quads have no texture coordinates. */
public final class LavaTexture {
	private static final int SIZE = 16;
	private static final SpriteId STILL = new SpriteId(TextureAtlas.LOCATION_BLOCKS,
			Identifier.withDefaultNamespace("block/lava_still"));
	private static TextureAtlasSprite loadedSprite;
	private static LavaTexture cached;

	private record Frame(int[] colors, int end) {}
	private record Animation(List<Frame> frames) {
		int[] at(int tick) {
			int time = Math.floorMod(tick, frames.getLast().end);
			for (Frame f : frames) if (time < f.end) return f.colors;
			throw new IllegalStateException("Empty lava animation");
		}
	}

	private final Animation still, flow;

	public LavaTexture(ResourceProvider resources) throws IOException {
		still = read(resources, "still");
		flow = read(resources, "flow");
	}

	static LavaTexture current(Minecraft mc) {
		var sprite = mc.getAtlasManager().get(STILL);
		if (loadedSprite != sprite) {
			loadedSprite = sprite;
			try {
				cached = new LavaTexture(mc.getResourceManager());
			} catch (IOException | RuntimeException badPack) {
				cached = null;
				SkybaseClient.LOGGER.warn("Using tinted pockets until lava textures reload", badPack);
			}
		}
		return cached;
	}

	private static Animation read(ResourceProvider resources, String kind) throws IOException {
		var file = resources.getResourceOrThrow(Identifier.withDefaultNamespace("textures/block/lava_" + kind + ".png"));
		var meta = file.metadata().getSection(AnimationMetadataSection.TYPE);
		try (var stream = file.open(); var image = NativeImage.read(stream)) {
			var size = meta.map(m -> m.calculateFrameSize(image.getWidth(), image.getHeight()))
					.orElse(new FrameSize(image.getWidth(), image.getHeight()));
			int w = size.width(), h = size.height(), columns = image.getWidth() / w;
			int count = columns * (image.getHeight() / h);
			int duration = meta.map(AnimationMetadataSection::defaultFrameTime).orElse(1);
			var sequence = meta.flatMap(AnimationMetadataSection::frames).orElse(List.of());
			List<Frame> frames = new ArrayList<>();
			int end = 0;
			for (int i = 0; i < (sequence.isEmpty() ? count : sequence.size()); i++) {
				var frame = sequence.isEmpty() ? new AnimationFrame(i) : sequence.get(i);
				if (frame.index() < 0 || frame.index() >= count) continue;
				int x = frame.index() % columns * w, y = frame.index() / columns * h;
				// Vanilla side UVs cover half the width and height of the flow sprite.
				int span = kind.equals("flow") ? 2 : 1;
				int[] pixels = new int[SIZE * SIZE];
				for (int j = 0; j < pixels.length; j++) {
					pixels[j] = image.getPixel(x + (j % SIZE) * w / (SIZE * span),
							y + (j / SIZE) * h / (SIZE * span)) & 0xFFFFFF;
				}
				end = Math.addExact(end, Math.max(1, frame.timeOr(duration)));
				frames.add(new Frame(pixels, end));
			}
			if (frames.isEmpty()) throw new IOException("No usable lava frames");
			return new Animation(frames);
		}
	}

	void face(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int tick, int alpha, OreTint.FaceSink out) {
		boolean horizontal = a.y == c.y;
		boolean verticalFirst = a.y != b.y;
		int[] pixels = (horizontal ? still : flow).at(tick);
		Vec3 u = b.subtract(a).scale(1.0 / SIZE), v = d.subtract(a).scale(1.0 / SIZE);
		for (int row = 0; row < SIZE; row++) {
			Vec3 start = a.add(v.scale(row));
			for (int col = 0; col < SIZE; col++) {
				int x = verticalFirst ? row : col;
				int y = horizontal ? row : SIZE - 1 - (verticalFirst ? col : row);
				int color = (alpha << 24) | pixels[y * SIZE + x];
				Vec3 end = start.add(u);
				out.addQuad(start, end, end.add(v), start.add(v), color);
				start = end;
			}
		}
	}
}
