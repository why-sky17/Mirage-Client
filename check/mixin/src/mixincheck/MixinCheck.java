package mixincheck;

import java.lang.reflect.Method;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * Runs inside real Fabric Loader (KnotClient, no window): loads each class Mirage mixes into, without
 * initialising it, and checks that both the vanilla target method and our handler are present on it. A mixin
 * that stops applying fails here loudly, which is what {@code defaultRequire: 1} and this check are for.
 *
 * <p>Targets verified: Reach ({@code Player.entityInteractionRange}), Hitboxes ({@code ProjectileUtil.getEntityHitResult}),
 * Velocity ({@code ClientPacketListener.handleSetEntityMotion}), and the connection block
 * ({@code ConnectScreen.startConnecting}).
 */
public final class MixinCheck implements PreLaunchEntrypoint {
	static int pass, fail;

	@Override
	public void onPreLaunch() {
		ClassLoader cl = getClass().getClassLoader();
		try {
			String tracker = "com.corne.mirage.scanner.TrialTracker";
			check(cl, tracker, "event", "mirage$eject");
			check(cl, tracker, "arrival", "mirage$arrival");
			check(cl, tracker, "tick", "mirage$lootMarkers");
			check(cl, tracker + "$CooldownFocus", "consider", "mirage$hidePending");
			check(cl, "net.minecraft.world.entity.player.Player", "entityInteractionRange", "mirage$reach");
			check(cl, "net.minecraft.world.entity.player.Player", "blockInteractionRange", "mirage$blockReach");
			check(cl, "net.minecraft.client.multiplayer.MultiPlayerGameMode", "useItemOn", "mirage$beforeUse");
			check(cl, "net.minecraft.world.item.BucketItem", "emptyContents", "mirage$placedWater");
			check(cl, "net.minecraft.client.multiplayer.MultiPlayerGameMode", "useItemOn", "mirage$afterUse");
			check(cl, "net.minecraft.client.renderer.debug.EntityHitboxDebugRenderer", "emitGizmos", "mirage$filter");
			check(cl, "net.minecraft.world.entity.projectile.ProjectileUtil", "getEntityHitResult", "mirage$hitbox");
			check(cl, "net.minecraft.client.renderer.entity.EntityRenderer", "createRenderState", "mirage$revealInvisible");
			check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleSetEntityMotion", "mirage$velocity");
			check(cl, "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl", "handleKeepAlive", "mirage$dispatchKeepAlive");
			check(cl, "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl", "handleKeepAlive", "mirage$pingSpoof");
			check(cl, "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl", "handlePing", "mirage$delayPong");
			check(cl, "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl", "sendDeferredPackets", "mirage$flushPongs");
			check(cl, "net.minecraft.client.gui.screens.ConnectScreen", "startConnecting", "mirage$blockBlacklisted");
			check(cl, "net.minecraft.client.player.KeyboardInput", "tick", "mirage$moveInGui");
			String inventory = "net.minecraft.client.gui.screens.inventory.AbstractContainerScreen";
            check(cl, inventory, "onClose", "mirage$guardTrade");
            check(cl, inventory, "extractRenderState", "mirage$tradeBanner");
            check(cl, "net.minecraft.client.Minecraft", "continueAttack", "mirage$mineLectern");
            check(cl, "net.minecraft.client.Minecraft", "pauseGame", "mirage$backgroundTrade");
            check(cl, "net.minecraft.client.KeyboardHandler", "keyPress", "mirage$stopCycle");
            check(cl, "net.minecraft.client.MouseHandler", "grabMouse", "mirage$freeTradeCursor");
            ok("villager use",Class.forName("com.corne.mirage.mixin.VillageUseAccess",false,cl).isAssignableFrom(Class.forName("net.minecraft.client.Minecraft",false,cl)));
			check(cl, inventory, "slotClicked", "mirage$clickSlot");
			check(cl, inventory, "getMenu", "mirage$left");
			check(cl, inventory, "getMenu", "mirage$top");
			check(cl, "net.minecraft.client.particle.ParticleEngine", "createTrackingEmitter", "mirage$replaceCrit");
			check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleDamageEvent", "mirage$meleeHit");
            check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleExplosion", "mirage$cartBlast");
			check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleEntityEvent", "mirage$killEffect");
			check(cl, "net.minecraft.client.renderer.Lightmap", "render", "mirage$fullbright");
			check(cl, "net.minecraft.client.renderer.GameRenderer", "bobHurt", "mirage$noHurtCam");
			check(cl, "net.minecraft.client.renderer.GameRenderer", "bobView", "mirage$noBob");
			check(cl, "net.minecraft.client.renderer.LevelRenderer", "finalizeGizmoCollection", "mirage$submitRenderCheats");
			check(cl, "net.minecraft.client.renderer.LevelRenderer", "render", "mirage$drawChams");
			check(cl, "net.minecraft.client.renderer.LevelRenderer", "close", "mirage$closeChams");
			check(cl, "net.minecraft.client.renderer.extract.LevelExtractor", "extractVisibleEntities", "mirage$extractChams");
			check(cl, "net.minecraft.client.renderer.state.level.LevelRenderState", "reset", "mirage$models");
			check(cl, "net.minecraft.world.entity.Entity", "turn", "mirage$turnView");
            check(cl, "net.minecraft.client.MouseHandler", "onScroll", "mirage$flightSpeed");
            check(cl, "net.minecraft.client.MouseHandler", "onButton", "mirage$press");
			check(cl, "net.minecraft.client.Camera", "update", "mirage$cameraActions");
			check(cl, "net.minecraft.client.Camera", "alignWithEntity", "mirage$freecam");
			check(cl, "net.minecraft.client.multiplayer.MultiPlayerGameMode", "attack", "mirage$recordHit");
			check(cl, "net.minecraft.client.multiplayer.MultiPlayerGameMode", "attack", "mirage$restoreSword");
			check(cl, "net.minecraft.client.multiplayer.MultiPlayerGameMode", "releaseUsingItem", "mirage$keepEating");
			check(cl, "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl", "handleDisconnect", "mirage$kicked");
			var mode = Class.forName("net.minecraft.client.multiplayer.MultiPlayerGameMode", false, cl);
            ok("sync selected armor slot", Class.forName("com.corne.mirage.mixin.CarriedItemAccess",false,cl).isAssignableFrom(mode));
			ok("no immediate slot restoration", java.util.Arrays.stream(mode.getDeclaredMethods())
					.noneMatch(m -> m.getName().contains("mirage$restoreSlot")));
			check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleContainerSetSlot", "mirage$offhandSlot");
			check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleSetPlayerInventory", "mirage$offhandInventory");
			check(cl, "net.minecraft.client.multiplayer.MultiPlayerGameMode", "destroyBlock", "skybase$afterBreak");
			check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleLevelEvent", "skybase$trialEvent");
			check(cl, "net.minecraft.client.multiplayer.ClientPacketListener", "handleAddEntity", "skybase$trialMob");
			Class<?> templates = Class.forName("net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager", false, cl);
			ok("seed template storage redirect applied", java.util.Arrays.stream(templates.getDeclaredMethods())
					.anyMatch(m -> m.getName().contains("skybase$allowNoLevelStorage")));
		} catch (Throwable t) {
			t.printStackTrace();
			fail++;
		}
		System.out.println("MIXIN CHECK: " + pass + " passed, " + fail + " failed");
		System.exit(fail > 0 ? 1 : 0);
	}

	private static void check(ClassLoader cl, String className, String targetMethod, String handlerFragment) throws Exception {
		Class<?> c = Class.forName(className, false, cl);
		boolean target = false, handler = false;
		for (Method m : c.getDeclaredMethods()) {
			if (m.getName().equals(targetMethod)) {
				target = true;
			}
			if (m.getName().contains(handlerFragment)) {
				handler = true;
			}
		}
		ok(className + "." + targetMethod + " exists", target);
		ok(handlerFragment + " landed in " + className, handler);
	}

	static void ok(String what, boolean good) {
		if (good) {
			pass++;
		} else {
			fail++;
			System.out.println("FAIL " + what);
		}
	}
}
