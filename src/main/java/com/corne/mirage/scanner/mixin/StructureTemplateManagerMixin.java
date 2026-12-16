package com.corne.mirage.scanner.mixin;

import java.nio.file.Path;

import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Lets a {@link StructureTemplateManager} be built with no world folder.
 *
 * <p>Structure boxes need a template manager, because jigsaw structures (villages,
 * bastions, ancient cities, trial chambers) are assembled out of the NBT pieces it loads.
 * Its constructor takes a {@code LevelStorageAccess} purely to work out {@code generatedDir}
 * - the folder a world keeps player-saved structures in - and dereferences it
 * unconditionally:
 *
 * <pre>
 *   this.generatedDir = levelStorage.getLevelPath(LevelResource.GENERATED_DIR).normalize();
 * </pre>
 *
 * <p>We have no world folder: this runs on a client connected to someone else's server, off
 * the client jar's own data pack. Passing null is correct in meaning and fatal in practice,
 * hence this redirect.
 *
 * <p>The field is only read by {@code loadFromGenerated}, which is the <em>last</em> of the
 * three lookup sources tried, so for vanilla structures - all of which are found in the
 * resource pack first - it is never touched. The path handed back is deliberately one that
 * cannot exist, so if that assumption is ever wrong the lookup misses rather than reading
 * something unexpected off disk.
 *
 * <p>Vanilla never passes null here, so this changes nothing about the game's own behaviour.
 */
@Mixin(StructureTemplateManager.class)
public class StructureTemplateManagerMixin {

	private static final Path NO_GENERATED_DIR = Path.of("skybaseclient-no-generated-structures");

	@Redirect(
			method = "<init>",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;"
							+ "getLevelPath(Lnet/minecraft/world/level/storage/LevelResource;)"
							+ "Ljava/nio/file/Path;"))
	private Path skybase$allowNoLevelStorage(LevelStorageSource.LevelStorageAccess access,
			LevelResource resource) {
		return access != null ? access.getLevelPath(resource) : NO_GENERATED_DIR;
	}
}
