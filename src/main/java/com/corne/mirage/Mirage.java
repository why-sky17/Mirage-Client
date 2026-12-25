package com.corne.mirage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.corne.mirage.feature.AutoEat;
import com.corne.mirage.feature.AutoReconnect;
import com.corne.mirage.feature.AutoLog;
import com.corne.mirage.feature.Combat;
import com.corne.mirage.feature.BreachSwap;
import com.corne.mirage.feature.Cosmetics;
import com.corne.mirage.feature.Freecam;
import com.corne.mirage.feature.KillEffects;
import com.corne.mirage.feature.LogoutSpots;
import com.corne.mirage.gui.ClickGuiScreen;
import com.corne.mirage.hud.MirageHud;
import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import com.corne.mirage.feature.PotionRun;
import com.corne.mirage.scanner.SkybaseClient;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;

/**
 * Mirage — a hacked-client-styled utility client, built for a <b>scripted video on the user's own private
 * SMP</b> (consenting friends, staged "cheating", in the sea4 "I Am A Closet Cheater" genre). It is NOT for
 * competitive play, and it is engineered so it cannot be: see {@link Gate} and {@code ConnectScreenMixin}.
 *
 * <p>"Mirage" is a placeholder watermark/name matched to the user's instance; rename freely (the id
 * {@code mirage} appears in {@code fabric.mod.json}, the mixin package and this HUD identifier).
 *
 * <h2>What this initializer wires</h2>
 * <ul>
 *   <li>one keybind (RShift by default) that opens the click GUI — every module is toggled there, per the
 *       user's "few keybinds" preference;</li>
 *   <li>a client-tick hook that applies the cosmetics and submits the render-cheat gizmos;</li>
 *   <li>the HUD element (watermark + arraylist).</li>
 * </ul>
 * The mixins ({@code PlayerReachMixin}, {@code EntityHitboxMixin}, {@code VelocityMixin},
 * {@code ConnectScreenMixin}) register themselves through {@code mirage.mixins.json}.
 */
public final class Mirage implements ClientModInitializer {

	public static final String MOD_ID = "mirage";
	public static final Logger LOG = LoggerFactory.getLogger("Mirage");

	// Opaque translation keys: the Controls screen shows the readable names from en_us.json, but the keys
	// themselves do not spell out the mod — house style, matched from the other clients in this repo.
	private static final String KEY_MENU = "key.m8d3f0a.menu";
	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "m8d3f0a"));

	private KeyMapping menuKey;
	private static KeyMapping emergencyKey;
	private static boolean waitForRelease;

	public static String emergencyLabel() {
		return emergencyKey.isUnbound() ? "None" : emergencyKey.getTranslatedKeyMessage().getString();
	}

	public static void bindEmergency(int code) {
		emergencyKey.setKey(code == InputConstants.KEY_ESCAPE ? InputConstants.UNKNOWN
				: InputConstants.Type.KEYBOARD.getOrCreate(code));
		KeyMapping.resetMapping();
		waitForRelease = true;
		Minecraft.getInstance().options.save();
	}
	private boolean emergencyHeld;

	public static void emergency() {
		MouseBind.drain();
		Practice.emergency();
		Modules.disableAll();
		AutoReconnect.cancel();
		AutoEat.tick(Minecraft.getInstance());
		pingListener = null;
		PotionRun.cancel();
		com.corne.mirage.feature.AutoTotem.cancel();
        com.corne.mirage.feature.CartRestock.cancel();
        com.corne.mirage.feature.CartArmor.tick(Minecraft.getInstance());
		com.corne.mirage.feature.AutoCombat.cancel();
		Combat.updateAxe(Minecraft.getInstance());
		BreachSwap.tick(Minecraft.getInstance());
		Combat.clearTargets();
		com.corne.mirage.feature.WTap.cancel();
		Freecam.off();
		String error = MirageConfig.save();
		if (error != null) LOG.warn(error);
	}

	public static void toggle(Module m) {
		if(Modules.potionAction(m)){PotionRun.play(m);return;}
		if (!Modules.toggle(m)) return;
		com.corne.mirage.gui.SwitchFeedback.toggle(m,m.enabled);
		if (m == Modules.SAFE && m.enabled) pingListener = null;
		String error = MirageConfig.save();
		if (error != null) LOG.warn(error);
	}

	@Override
	public void onInitializeClient() {
		String warn = MirageConfig.load(FabricLoader.getInstance().getConfigDir().resolve("mirage.properties"));
		if (warn != null) {
			LOG.warn(warn);
		}

		// Default RShift (344 = GLFW_KEY_RIGHT_SHIFT), the genre default for a click GUI. Rebind in Controls.
		menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				KEY_MENU, InputConstants.Type.KEYBOARD, 344, CATEGORY));

		emergencyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.m8d3f0a.emergency", InputConstants.Type.KEYBOARD, InputConstants.KEY_F8, CATEGORY));

		ClientTickEvents.START_CLIENT_TICK.register(Combat::updateAxe);
		ClientTickEvents.START_CLIENT_TICK.register(BreachSwap::tick);
		ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            boolean blocked=emergencyKey.isDown() || menuKey.isDown();
            if(!blocked)PotionRun.input(mc);
            boolean reserved=blocked || PotionRun.busy();
            com.corne.mirage.feature.AutoCombat.input(mc,reserved || com.corne.mirage.feature.VillagerCycle.running());
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> SkybaseClient.reset());

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "overlay"),
				(graphics, delta) -> {
					try {
						MirageHud.render(graphics);
					} catch (Throwable t) {
						LOG.error("Mirage: HUD render failed", t);
					}
				});

		LOG.info("Mirage ready — gate is the authority; default is OFF everywhere. Watermark is a placeholder name.");
	}

	// Publish only the authorized play listener to the network thread. A reconnect gets a fresh listener.
	private static volatile ClientPacketListener pingListener;

	public static boolean delayPingReply(ClientPacketListener listener) {
		return listener != null && listener == pingListener && !Modules.SAFE.enabled && Modules.PINGSPOOF.enabled;
	}

	private Object warnedSeedWorld;
	private void warnMissingSeed(Minecraft mc){
		if(mc.level==null || !active(Modules.SEEDRAY) || SkybaseClient.config().hasSeed()){
			warnedSeedWorld=null;
		}else if(mc.player!=null && mc.gui.screen()==null && warnedSeedWorld!=mc.level){
			mc.gui.hud.setOverlayMessage(net.minecraft.network.chat.Component.literal(
					"SeedRay needs a world seed. Right-click Seed in WORLD.").withColor(0xFFBD59),false);
			warnedSeedWorld=mc.level;
		}
	}

	private void tick(Minecraft mc) {
		Practice.tick(mc);
        com.corne.mirage.feature.VillagerCycle.tick(mc);
		boolean pressed = false;
		while (emergencyKey.consumeClick()) pressed = true;
		var key = ((com.corne.mirage.mixin.KeyMappingAccessor)(Object) emergencyKey).mirage$key();
		boolean held = key.getType() == InputConstants.Type.KEYBOARD && key.getValue() >= 0
				&& mc.isWindowActive() && InputConstants.isKeyDown(key.getValue());
		if (waitForRelease || (mc.gui.screen() instanceof ClickGuiScreen screen && screen.bindingEmergency())) {
			waitForRelease = held;
		} else if (pressed || (held && !emergencyHeld)) emergency();
		emergencyHeld = held;
		pingListener = mc.level != null && mc.player != null && !mc.hasSingleplayerServer()
				&& active(Modules.PINGSPOOF) ? mc.getConnection() : null;
		while (menuKey.consumeClick()) {
			mc.gui.setScreen(new ClickGuiScreen(null));
		}
		// Per-module quick-toggle binds — only when no screen owns the keyboard (not in the GUI, chat, etc).
		int clicks=MouseBind.drain();
		if (!held && mc.gui.screen() == null && mc.isWindowActive()) {
			pollModuleBinds(clicks);
		}
		// Classify trial spawns before AimAssist reads this tick's targets, including after a bind change.
		com.corne.mirage.render.WorldHighlights.tick(mc);
		SkybaseClient.tick(mc);
		warnMissingSeed(mc);
		KillEffects.tick(mc);
		if (AutoLog.tick(mc)){PotionRun.cancel();return;}
		PotionRun.tick(mc);
		AutoReconnect.tick(mc);
		if(!PotionRun.busy())AutoEat.tick(mc);
		com.corne.mirage.feature.CartArmor.tick(mc);
        if(mc.player==null || mc.level==null)com.corne.mirage.feature.CartRestock.cancel();
		if (mc.level == null || mc.player == null) {
			Freecam.off(); // never leave the camera detached across a disconnect
			return;
		}
		try {
			// Cosmetics are free (ungated); they manage their own enable/restore.
			Cosmetics.tick(mc);
			// Logout Spots: watch the player list for other players disconnecting (never touches the local player).
			LogoutSpots.tick(mc);
			// Freecam follows its module (camera-only; the frozen player is handled in KeyboardInputMixin).
			Freecam.sync(mc);
			// TriggerBot is gated — it does nothing unless the layer is active. (The render cheats are
			// submitted per frame from LevelRendererMixin, not here, so they track entities smoothly.)
			if (cheatsActive() && !PotionRun.busy()) {
				Combat.tick(mc);
			}
            if(!PotionRun.busy())com.corne.mirage.feature.CartRestock.tick(mc);
		} catch (Throwable t) {
			LOG.error("Mirage: tick failed", t);
		}
	}

	/** Edge-detected poll of each module's optional quick-toggle key: a rising edge flips {@code enabled}. */
	private void pollModuleBinds(int clicks) {
		for (Module m : Modules.ALL) {
			int key = m.key;
			if (key < 0) {
				m.keyWasDown = false;
				continue;
			}
			if(MouseBind.mouse(key)){
                if(MouseBind.pressed(clicks,key) && (m==Modules.SAFE || key!=Modules.SAFE.key))toggle(m);
                continue;
            }
            boolean down = InputConstants.isKeyDown(key);
			if (down && !m.keyWasDown && (m == Modules.SAFE || key != Modules.SAFE.key)) {
				toggle(m);
			}
			m.keyWasDown = down;
		}
	}

	// ---- the live gate: the only place in the mod that reads the current server and asks Gate.decide

	/** The current gate decision for the server the client is on right now. */
	public static Gate.Decision cheatDecision() {
		Minecraft mc = Minecraft.getInstance();
		boolean singleplayer = mc.hasSingleplayerServer() || mc.isLocalServer();
		ServerData s = mc.getCurrentServer();
		String host = s != null ? s.ip : null;
		return Gate.decide(host, singleplayer);
	}

	/** True only where gated modules may actually function (everywhere except the hardcoded PvP blacklist). */
	public static boolean cheatsActive() {
		return cheatDecision() == Gate.Decision.ACTIVE;
	}

	/** The host the client is connected to, or null in singleplayer. For the GUI status line. */
	public static String currentHost() {
		ServerData s = Minecraft.getInstance().getCurrentServer();
		return s != null ? s.ip : null;
	}

	/** A module whose effects should currently apply: enabled, and (if gated) the layer is active. */
	public static boolean active(com.corne.mirage.module.Module m) {
		return m.enabled && !Modules.locked(m) && (!m.gated || cheatsActive());
	}

	/** For the arraylist: is this module both on and actually doing something right now? */
	public static boolean effective(com.corne.mirage.module.Module m) {
		return active(m);
	}

	public static boolean anyRenderActive() {
		return active(Modules.CHAMS) || active(Modules.ESP) || active(Modules.TRACERS);
	}
}
