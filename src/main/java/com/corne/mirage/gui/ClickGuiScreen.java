package com.corne.mirage.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.corne.mirage.MirageConfig;
import com.corne.mirage.Mirage;
import com.corne.mirage.mixin.KeyMappingAccessor;
import com.corne.mirage.module.Category;
import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;

import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import com.mojang.blaze3d.platform.InputConstants;

import org.joml.Matrix3x2fStack;

/**
 * Mirage's click GUI — styled as an <b>external hacked-client overlay</b> (dark panels, a neon-purple accent,
 * drop shadows, on/off switches and a scaled wordmark), not a vanilla menu. Draggable category panels sit
 * top-left over the live game.
 *
 * <h2>Input (the whole contract)</h2>
 * <ul>
 *   <li><b>Left-click a module row</b> → toggle it on/off (the whole row is the hit-box, not just the switch).</li>
 *   <li><b>Right-click a module row</b> → open that module's <b>settings box</b> (sliders, sub-toggles and a
 *       quick-toggle keybind). Right-click it again, or click empty space, to close the box.</li>
 *   <li><b>Right-drag empty space</b> → look around (the camera), cursor hidden and pinned — MC's own
 *       {@code grabMouse}/{@code releaseMouse}, so there is no edge-of-screen snap and no cursor-grab lag.</li>
 *   <li><b>Right-drag a panel title</b> → move that panel.</li>
 *   <li>In the settings box, <b>click Bind then press a key</b> to bind a quick on/off toggle (ESC clears it).</li>
 * </ul>
 *
 * <p>All hit-testing and all drawing read one {@link #buildLayout()} so a click lands on exactly what is drawn.
 * Mouse coordinates arrive from {@code MouseButtonEvent} already in scaled GUI space (the layout's space),
 * verified against the 26.3 {@code MouseHandler}.
 */
public final class ClickGuiScreen extends Screen {

	// --- theme. The accent family is DERIVED from MirageConfig.themeColor by refreshTheme() every frame, so one
	// hex re-skins the whole menu. The near-black structural colours below stay fixed.
	static int ACCENT = 0xFFB46BFF;        // on / wordmark
	private static int ACCENT_DIM = 0xFF6A3BA0;    // enabled but gated-off here
	static int TITLE_TOP = 0xFF241A33;
	static int TITLE_BOT = 0xFF1A1326;
	static int ROW_ON = 0x33B46BFF;
	private static int TEXT_DIMON = 0xFFC9B6E8;
	static int BIND_BG = 0xFF241A33;
	private static int BIND_ACTIVE = 0xFF3A2A52;
	private static int KEY_TEXT = 0xFF7E6A9E;      // the "[key]" quick-toggle hint on a module row
	static final int SHADOW = 0x66000000;        // panel drop shadow
	static final int PANEL_BG = 0xF00E0E12;
	static final int PANEL_EDGE = 0xFF2A2233;
	static final int ROW_HOVER = 0x18FFFFFF;
	private static final int TRACK_BG = 0xFF201A2A;
	private static final int TRACK_EDGE = 0xFF000000;
	private static final int SWITCH_OFF = 0xFF342B40;
	private static final int KNOB = 0xFFEDE4FA;
	static final int TEXT_OFF = 0xFF8A8296;
	static final int TEXT_ON = 0xFFFFFFFF;
	static final int TEXT_LABEL = 0xFFB9ADCB;
	private static final int BOX_BG = 0xF012101A;

	/** Re-derive the accent family from the theme hex. Cheap; called once per frame before drawing. */
	static void refreshTheme() {
		int t = MirageConfig.themeColor & 0xFFFFFF;
		ACCENT = 0xFF000000 | t;
		ACCENT_DIM = darken(t, 0.55);
		TITLE_TOP = darken(t, 0.17);
		TITLE_BOT = darken(t, 0.11);
		BIND_BG = TITLE_TOP;
		BIND_ACTIVE = darken(t, 0.30);
		ROW_ON = 0x33000000 | t;
		TEXT_DIMON = mixWhite(t, 0.55);
		KEY_TEXT = mixWhite(t, 0.28);
	}

	/** Scale an RGB toward black by {@code f} (brightness fraction), opaque. */
	private static int darken(int rgb, double f) {
		int r = (int) (((rgb >> 16) & 0xFF) * f);
		int g = (int) (((rgb >> 8) & 0xFF) * f);
		int b = (int) ((rgb & 0xFF) * f);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	/** Blend an RGB toward white by {@code f}, opaque. */
	private static int mixWhite(int rgb, double f) {
		int r = (int) (((rgb >> 16) & 0xFF) + (255 - ((rgb >> 16) & 0xFF)) * f);
		int g = (int) (((rgb >> 8) & 0xFF) + (255 - ((rgb >> 8) & 0xFF)) * f);
		int b = (int) ((rgb & 0xFF) + (255 - (rgb & 0xFF)) * f);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	private static final int PANEL_W = 110, TITLE_H = 15, ROW_H = 14, SLIDER_H = 18;
	private static final int START_X = 6, START_Y = 40, GAP = 6;
	private static final int BOX_W = 128;

	// The menu never assumes GLFW's 0=left/1=right. It reads the player's OWN bindings: whatever mouse button
	// you ATTACK with is the primary (toggle/sliders/interact), whatever you USE-ITEM with is the secondary
	// (settings box / look / move panel). So the menu matches your hand no matter how your buttons are numbered
	// or swapped. Resolved in init(); falls back to the vanilla 0/1 if either isn't bound to a mouse button.
	private boolean emergencyCapture;
	public boolean bindingEmergency() { return emergencyCapture; }
	private int menuPrimary = 0;
	private int menuSecondary = 1;

	// Panel positions + the open settings box persist for the session so a drag / open box survives reopening.
	private static int[] panelX, panelY;
	private static Module settingsFor;      // which module's box is open (null = none)
	private static Module bindingModule;    // module waiting to capture its next key press (null = none)
	// Theme hex field (in the Theme module's box): focused = capturing typed hex digits into hexBuffer.
	private static boolean hexFocused;
	private static String hexBuffer = "";

	private final Screen parent;

	// drag state
	private Category dragPanel;
	private int dragOffX, dragOffY;
	private SliderId dragSlider;
	private int sliderTrackX, sliderTrackW;

	// right-drag freelook (camera): low-level cursor grab that does NOT close the screen, so the menu stays
	// open while you look around. (Minecraft's own mouseHandler.grabMouse() calls setScreen(null) and would
	// close the menu — hence the direct InputConstants.grabMouse here.) freezeX/Y restore the cursor on release.
	private boolean freelook;
	private double freezeX, freezeY;

	public ClickGuiScreen(Screen parent) {
		super(Component.literal("Mirage"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		super.init();
		resolveButtons();
		Category[] cats = Category.values();
		if (panelX == null || panelX.length != cats.length) {
			panelX = new int[cats.length];
			panelY = new int[cats.length];
			int x = START_X;
			for (int i = 0; i < cats.length; i++) {
				panelX[i] = x;
				panelY[i] = START_Y;
				x += PANEL_W + GAP;
			}
		}
	}

	// ----- layout (one source of truth for drawing and hit-testing) -----

	private enum Kind { PANEL, TITLE, MODULE, SEED, EMERGENCY, BOX, SLIDER, TOTEM_MODE, TOGGLE, BIND, BOXCLOSE, HEX }

	private enum Toggle { LAST_TOTEM, VELJITTER, PLAYERS, MOBS, TRIAL_SPAWNS, ENTITIES, SPAWNERS, MARK_MOBS, NORMAL_VAULTS, OMINOUS_VAULTS, ALERTS }

	private static List<Toggle> togglesFor(Module m) {
		if (m == Modules.AUTO_LOG) return List.of(Toggle.LAST_TOTEM);
		if (m == Modules.VELOCITY) return List.of(Toggle.VELJITTER);
		if (m == Modules.TRIAL) return List.of(Toggle.SPAWNERS, Toggle.MARK_MOBS,
				Toggle.NORMAL_VAULTS, Toggle.OMINOUS_VAULTS, Toggle.ALERTS);
		if (m == Modules.AIMASSIST) return List.of(Toggle.PLAYERS, Toggle.MOBS, Toggle.TRIAL_SPAWNS);
		return MirageConfig.targetsFor(m) == null ? List.of() : List.of(Toggle.PLAYERS, Toggle.MOBS, Toggle.TRIAL_SPAWNS, Toggle.ENTITIES);
	}

	private static final class Elem {
		final Kind kind;
		final int x, y, w, h;
		Category cat;
		Module module;
		SliderId slider;
		Toggle toggle;

		Elem(Kind kind, int x, int y, int w, int h) {
			this.kind = kind;
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
		}

		boolean hit(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private static List<SliderId> slidersFor(Module m) {
		if (m == Modules.AUTO_EAT) return List.of(SliderId.EAT_AT);
		if (m == Modules.AUTO_RECONNECT) return List.of(SliderId.RECONNECT_DELAY);
		if (m == Modules.AUTO_LOG) return List.of(SliderId.LOG_HP);
		if (m == Modules.AUTO_TOTEM) return MirageConfig.totemMode == MirageConfig.TotemMode.MANUAL
				? List.of() : List.of(SliderId.TOTEM_HEARTS);
		if (m == Modules.REACH) {
			return List.of(SliderId.REACH);
		}
		if (m == Modules.HITBOX) {
			return List.of(SliderId.HITBOX);
		}
		if (m == Modules.SHIELDBREAKER) return List.of(SliderId.AXE_HOLD);
		if (m == Modules.BREACH_SWAP) return List.of(SliderId.MACE_HOLD);
		if (m == Modules.PINGSPOOF) {
			return List.of(SliderId.PING_DELAY);
		}
		if (m == Modules.AIMASSIST) {
			return List.of(SliderId.AIM_STRENGTH, SliderId.AIM_FOV, SliderId.AIM_RANGE);
		}
		if (m == Modules.VELOCITY) {
			return List.of(SliderId.VELH, SliderId.VELV);
		}
		return List.of();
	}

	private static int panelHeight(Category cat) {
		return TITLE_H + (Modules.inCategory(cat).size() + (cat == Category.WORLD || cat == Category.MISC ? 1 : 0)) * ROW_H;
	}

	/** A module has a settings box iff it has sliders, a sub-toggle, or (always) a keybind — i.e. every module. */
	private List<Elem> buildLayout() {
		List<Elem> out = new ArrayList<>();
		Category[] cats = Category.values();
		for (int c = 0; c < cats.length; c++) {
			Category cat = cats[c];
			int x = panelX[c], y = panelY[c];

			int h = panelHeight(cat);

			Elem panel = new Elem(Kind.PANEL, x, y, PANEL_W, h);
			panel.cat = cat;
			out.add(panel);
			Elem title = new Elem(Kind.TITLE, x, y, PANEL_W, TITLE_H);
			title.cat = cat;
			out.add(title);

			int ry = y + TITLE_H;
			for (Module m : Modules.inCategory(cat)) {
				Elem row = new Elem(Kind.MODULE, x, ry, PANEL_W, ROW_H);
				row.module = m;
				out.add(row);
				ry += ROW_H;
			}
			if (cat == Category.MISC) out.add(new Elem(Kind.EMERGENCY, x, ry, PANEL_W, ROW_H));
			if (cat == Category.WORLD) out.add(new Elem(Kind.SEED, x, ry, PANEL_W, ROW_H));
		}

		// the floating settings box, drawn (and hit) on top of everything
		if (settingsFor != null) {
			addBox(out, settingsFor);
		}
		return out;
	}

	private void addBox(List<Elem> out, Module m) {
		int ci = m.category.ordinal();

		boolean themeBox = m == Modules.THEME;
		List<SliderId> sliders = themeBox ? List.of() : slidersFor(m);
		List<Toggle> toggles = togglesFor(m);
		int h = themeBox
				? TITLE_H + 30 // hex field + hint
				: TITLE_H + sliders.size() * SLIDER_H + toggles.size() * ROW_H + ROW_H; // + bind row

		// Drop the box BELOW its own panel, not beside it — the panels sit in a top row, so to the right it
		// would cover the next panel (what it used to do). Below the panel is empty space.
		if (m == Modules.AUTO_TOTEM) h += ROW_H;
		int panelH = panelHeight(m.category);
		int bx = panelX[ci];
		int by = panelY[ci] + panelH + GAP;
		if (bx + BOX_W > this.width) {
			bx = Math.max(0, this.width - BOX_W - 2);
		}
		if (by + h > this.height) {
			by = panelY[ci] - h - GAP;
			if (by < 0) {
				// Tall AimAssist and TRIAL boxes may fit on neither side vertically.
				int right = panelX[ci] + PANEL_W + GAP;
				bx = right + BOX_W <= width ? right : Math.max(0, panelX[ci] - BOX_W - GAP);
				by = Math.clamp(panelY[ci], 0, Math.max(0, height - h));
			}
		}
		Elem box = new Elem(Kind.BOX, bx, by, BOX_W, h);
		box.module = m;
		out.add(box);
		Elem close = new Elem(Kind.BOXCLOSE, bx + BOX_W - 13, by, 13, TITLE_H);
		out.add(close);

		if (themeBox) {
			Elem hex = new Elem(Kind.HEX, bx, by + TITLE_H, BOX_W, h - TITLE_H);
			hex.module = m;
			out.add(hex);
			return;
		}

		int ry = by + TITLE_H;
		if (m == Modules.AUTO_TOTEM) {
			out.add(new Elem(Kind.TOTEM_MODE, bx, ry, BOX_W, ROW_H));
			ry += ROW_H;
		}
		for (SliderId s : sliders) {
			Elem se = new Elem(Kind.SLIDER, bx, ry, BOX_W, SLIDER_H);
			se.module = m;
			se.slider = s;
			out.add(se);
			ry += SLIDER_H;
		}
		for (Toggle t : toggles) ry = addToggle(out, m, t, bx, ry);
		Elem bind = new Elem(Kind.BIND, bx, ry, BOX_W, ROW_H);
		bind.module = m;
		out.add(bind);
	}

	private int addToggle(List<Elem> out, Module m, Toggle t, int bx, int ry) {
		Elem te = new Elem(Kind.TOGGLE, bx, ry, BOX_W, ROW_H);
		te.module = m;
		te.toggle = t;
		out.add(te);
		return ry + ROW_H;
	}

	private static String toggleLabel(Elem e) {
		return switch (e.toggle) {
			case LAST_TOTEM -> "Last totem";
			case VELJITTER -> "KB jitter";
			case PLAYERS -> "Players";
			case MOBS -> "Mobs";
			case TRIAL_SPAWNS -> "TRIAL";
			case ENTITIES -> "Other entities";
			case SPAWNERS -> "Spawners (30m)";
			case MARK_MOBS -> "Mob tint";
			case NORMAL_VAULTS -> "Normal vaults";
			case OMINOUS_VAULTS -> "Ominous vaults";
			case ALERTS -> "Loot markers";
		};
	}

	private static boolean toggleState(Elem e) {
		MirageConfig.TargetMask m = MirageConfig.targetsFor(e.module);
		return switch (e.toggle) {
			case LAST_TOTEM -> MirageConfig.logLastTotem;
			case VELJITTER -> MirageConfig.velJitter;
			case SPAWNERS -> MirageConfig.trialSpawners;
			case MARK_MOBS -> MirageConfig.trialMobs;
			case NORMAL_VAULTS -> MirageConfig.trialNormalVaults;
			case OMINOUS_VAULTS -> MirageConfig.trialOminousVaults;
			case ALERTS -> MirageConfig.trialAlerts;
			case PLAYERS -> m.players;
			case MOBS -> m.mobs;
			case TRIAL_SPAWNS -> m.trial;
			case ENTITIES -> m.other;
		};
	}

	private static void flipToggle(Elem e) {
		MirageConfig.TargetMask m = MirageConfig.targetsFor(e.module);
		boolean on = !toggleState(e);
		switch (e.toggle) {
			case LAST_TOTEM -> MirageConfig.logLastTotem = on;
			case VELJITTER -> MirageConfig.velJitter = on;
			case SPAWNERS -> MirageConfig.trialSpawners = on;
			case MARK_MOBS -> MirageConfig.trialMobs = on;
			case NORMAL_VAULTS -> MirageConfig.trialNormalVaults = on;
			case OMINOUS_VAULTS -> MirageConfig.trialOminousVaults = on;
			case ALERTS -> MirageConfig.trialAlerts = on;
			case PLAYERS -> m.players = on;
			case MOBS -> m.mobs = on;
			case TRIAL_SPAWNS -> m.trial = on;
			case ENTITIES -> m.other = on;
		}
	}

	// ----- rendering -----

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		// no-op: keep the live game visible — this is an overlay, not a full menu.
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		// Freelook runs here, once per frame: while the look button is held we read SDL's relative-motion deltas
		// (clean in relative-mouse mode) and turn the camera. MC does NOT dispatch mouseDragged in relative mode —
		// it thinks no button is down and sends mouseMoved instead — so driving the turn from SDL directly is the
		// only reliable path. When the button is released, drop the grab (the SDL poll is the ground truth).
		if (freelook && this.minecraft != null) {
			if (secondaryHeld()) {
				applyFreelookMotion();
			} else {
				stopFreelook();
			}
		}
		refreshTheme(); // one hex re-skins the whole accent family, re-derived each frame

		Font font = this.font;

		drawWordmark(g, font);
		List<Elem> layout = buildLayout();
		for (Elem e : layout) {
			if (e.kind == Kind.PANEL) {
				g.fill(e.x + 3, e.y + 4, e.x + e.w + 3, e.y + e.h + 4, SHADOW);
				g.fill(e.x - 1, e.y - 1, e.x + e.w + 1, e.y + e.h + 1, PANEL_EDGE);
				g.fill(e.x, e.y, e.x + e.w, e.y + e.h, PANEL_BG);
			}
		}
		for (Elem e : layout) {
			switch (e.kind) {
				case TITLE -> drawTitle(g, font, e);
				case EMERGENCY -> {
					boolean hover = e.hit(mouseX, mouseY);
					g.fill(e.x, e.y, e.x + e.w, e.y + e.h, hover ? 0x994B182C : 0x662B101E);
					g.text(font, "EMERGENCY", e.x + 8, e.y + 3, 0xFFFF8199, true);
					String key = emergencyCapture ? "Key?" : Mirage.emergencyLabel();
					int room = e.w - font.width("EMERGENCY") - 24;
					if (font.width(key) > room) key = font.plainSubstrByWidth(key, room - font.width("?")) + "?";
					int left = e.x + e.w - font.width(key) - 10;
					g.fill(left-3, e.y+1, e.x+e.w-7, e.y+e.h-1, emergencyCapture ? 0xFF923852 : 0xFF502438);
					g.text(font, key, left, e.y + 3, 0xFFFFBEC9, false);
				}
				case SEED -> {
					if (e.hit(mouseX, mouseY)) g.fill(e.x, e.y, e.x + e.w, e.y + e.h, ROW_HOVER);
					g.text(font, "Seed", e.x + 8, e.y + 3, TEXT_DIMON, true);
					g.text(font, "›", e.x + e.w - 30, e.y + 3, ACCENT, true);
				}
				case MODULE -> drawModule(g, font, e.module, e.x, e.y, e.w, e.h, mouseX, mouseY);
				default -> { }
			}
		}
		// box on top of the panels
		for (Elem e : layout) {
			if (e.kind == Kind.BOX) {
				drawBox(g, font, e);
			}
		}
		for (Elem e : layout) {
			switch (e.kind) {
				case TOTEM_MODE -> {
					g.text(font, "Mode", e.x + 10, e.y + 3, TEXT_ON, true);
					String name = MirageConfig.totemMode.label + " ›";
					g.text(font, name, e.x + e.w - font.width(name) - 7, e.y + 3, ACCENT, true);
				}
				case SLIDER -> drawSlider(g, font, e.slider, e.x, e.y, e.w, e.h);
				case TOGGLE -> {
					boolean on = toggleState(e);
					g.text(font, toggleLabel(e), e.x + 10, e.y + 3, on ? TEXT_ON : TEXT_OFF, true);
					drawSwitch(g, e.x + e.w - 22, e.y + 3, on);
				}
				case BIND -> drawBind(g, font, e, e.hit(mouseX, mouseY));
				case HEX -> drawHex(g, font, e);
				case BOXCLOSE -> g.text(font, "✕", e.x + 3, e.y + 4, TEXT_OFF, true);
				default -> { }
			}
		}
	}

	/** Big, clean MIRAGE wordmark via a scaled pose + a single drop shadow — no muddy glow halo. */
	private void drawWordmark(GuiGraphicsExtractor g, Font font) {
		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(START_X + 2f, 6f);
		pose.scale(2.0f, 2.0f);
		g.text(font, Component.literal("MIRAGE").withStyle(ChatFormatting.BOLD), 1, 1, 0xFF000000, false);
		g.text(font, Component.literal("MIRAGE").withStyle(ChatFormatting.BOLD), 0, 0, ACCENT, false);
		pose.popMatrix();
		int wordW = (int) (font.width("MIRAGE") * 2.0f);
		g.fill(START_X + 2, 6 + 18, START_X + 2 + wordW, 6 + 19, ACCENT);
	}

	private void drawTitle(GuiGraphicsExtractor g, Font font, Elem e) {
		int mid = e.y + e.h / 2;
		g.fill(e.x, e.y, e.x + e.w, mid, TITLE_TOP);
		g.fill(e.x, mid, e.x + e.w, e.y + e.h, TITLE_BOT);
		g.fill(e.x, e.y + e.h - 1, e.x + e.w, e.y + e.h, ACCENT);
		g.fill(e.x + 4, e.y + 4, e.x + 6, e.y + e.h - 4, ACCENT); // accent tick
		g.text(font, Component.literal(e.cat.label).withStyle(ChatFormatting.BOLD), e.x + 10, e.y + 4, TEXT_ON, true);
	}

	private void drawModule(GuiGraphicsExtractor g, Font font, Module m, int x, int y, int w, int h, int mouseX, int mouseY) {
		boolean isTheme = m == Modules.THEME;
		boolean active = Mirage.active(m);
		boolean gatedOff = m.enabled && !active;
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		boolean open = m == settingsFor;
		if (!isTheme && m.enabled) {
			g.fill(x, y, x + w, y + h, ROW_ON);
			g.fill(x, y, x + 2, y + h, active ? ACCENT : ACCENT_DIM);
		} else if (hover || open) {
			g.fill(x, y, x + w, y + h, ROW_HOVER);
		}
		int color = isTheme ? TEXT_DIMON : active ? TEXT_ON : gatedOff ? TEXT_DIMON : TEXT_OFF;
		g.text(font, m.name, x + 8, y + 3, color, true);
		if (m.key >= 0) {
			int start = x + 11 + font.width(m.name);
			int space = x + w - (open || m.category == Category.WORLD ? 34 : 24) - start;
			String hint = "[" + keyName(m.key) + "]";
			if (font.width(hint) <= space) g.text(font, hint, start, y + 3, KEY_TEXT, true);
		}
		if (open || m.category == Category.WORLD) {
			g.text(font, "›", x + w - 30, y + 3, ACCENT, true);
		}
		if (Modules.locked(m)) {
			// Small padlock occupies the switch while settings remain editable.
			int lx = x + w - 16;
			g.fill(lx + 1, y + 2, lx + 7, y + 7, TEXT_OFF);
			g.fill(lx + 2, y + 3, lx + 6, y + 6, ROW_HOVER);
			g.fill(lx, y + 6, lx + 8, y + 11, TEXT_OFF);
			g.fill(lx + 3, y + 7, lx + 5, y + 9, ROW_HOVER);
		} else if (isTheme) {
			// a live colour swatch in place of the on/off switch — the row opens the hex editor
			int sw = 16, sx = x + w - 20, sy = y + 3;
			g.fill(sx - 1, sy - 1, sx + sw + 1, sy + 9, TRACK_EDGE);
			g.fill(sx, sy, sx + sw, sy + 8, 0xFF000000 | (MirageConfig.themeColor & 0xFFFFFF));
		} else {
			drawSwitch(g, x + w - 20, y + 3, m.enabled);
		}
	}

	private void drawBox(GuiGraphicsExtractor g, Font font, Elem e) {
		g.fill(e.x + 3, e.y + 4, e.x + e.w + 3, e.y + e.h + 4, SHADOW);
		g.fill(e.x - 1, e.y - 1, e.x + e.w + 1, e.y + e.h + 1, ACCENT);
		g.fill(e.x, e.y, e.x + e.w, e.y + e.h, BOX_BG);
		// header
		g.fill(e.x, e.y, e.x + e.w, e.y + TITLE_H, TITLE_TOP);
		g.fill(e.x, e.y + TITLE_H - 1, e.x + e.w, e.y + TITLE_H, ACCENT);
		g.text(font, Component.literal(e.module.name).withStyle(ChatFormatting.BOLD), e.x + 6, e.y + 4, ACCENT, true);
	}

	private void drawBind(GuiGraphicsExtractor g, Font font, Elem e, boolean hover) {
		boolean capturing = bindingModule == e.module;
		String label = capturing ? "Press key" : e.module.key < 0 ? "None" : keyName(e.module.key);
		int available = e.w - 28 - font.width("Keybind");
		if (font.width(label) > available) label = font.plainSubstrByWidth(label, available - font.width("…")) + "…";
		int cap = Math.max(26, font.width(label) + 10);
		int x = e.x + e.w - 7 - cap, y = e.y + 1;
		int edge = capturing ? ACCENT : hover ? TEXT_DIMON : ACCENT_DIM;
		g.text(font, "Keybind", e.x + 9, e.y + 3, capturing || hover ? TEXT_ON : TEXT_LABEL, true);
		g.fill(x, y, x + cap, y + 12, edge);
		g.fill(x + 1, y + 1, x + cap - 1, y + 10, capturing || hover ? BIND_ACTIVE : BIND_BG);
		g.text(font, label, x + (cap - font.width(label)) / 2, y + 2, capturing ? TEXT_ON : TEXT_DIMON, false);
	}

	/** The Theme box: a hex field (click + type 6 digits) and a live colour swatch. */
	private void drawHex(GuiGraphicsExtractor g, Font font, Elem e) {
		int theme = MirageConfig.themeColor & 0xFFFFFF;
		String shown = hexFocused ? hexBuffer : String.format(Locale.ROOT, "%06X", theme);
		int fx = e.x + 6, fy = e.y + 4, fh = 12;
		int sw = 14;                        // swatch size
		int sx = e.x + e.w - 6 - sw;        // swatch on the right
		int fw = sx - 4 - fx;               // field fills the space left of the swatch
		g.fill(fx, fy, fx + fw, fy + fh, hexFocused ? BIND_ACTIVE : BIND_BG);
		g.text(font, "#" + shown + (hexFocused ? "_" : ""), fx + 4, fy + 2, hexFocused ? ACCENT : TEXT_LABEL, true);
		g.fill(sx - 1, fy - 1, sx + sw + 1, fy + fh + 1, TRACK_EDGE);
		g.fill(sx, fy, sx + sw, fy + fh, 0xFF000000 | theme);
		g.text(font, "Type or paste 6 digits", e.x + 6, fy + fh + 4, TEXT_OFF, true);
	}

	/** A small on/off switch: dark track when off, accent track + knob-right when on. */
	static void drawSwitch(GuiGraphicsExtractor g, int x, int y, boolean on) {
		int w = 16, h = 8;
		g.fill(x - 1, y - 1, x + w + 1, y + h + 1, TRACK_EDGE);
		g.fill(x, y, x + w, y + h, on ? ACCENT : SWITCH_OFF);
		int kx = on ? x + w - 7 : x + 1;
		g.fill(kx, y + 1, kx + 6, y + h - 1, KNOB);
	}

	private void drawSlider(GuiGraphicsExtractor g, Font font, SliderId s, int x, int y, int w, int h) {
		int pad = 8;
		int trackX = x + pad, trackW = w - 2 * pad, trackY = y + 12;
		double frac = (s.get() - s.min) / (s.max - s.min);
		frac = Math.max(0, Math.min(1, frac));
		g.text(font, s.label, trackX, y + 1, TEXT_LABEL, true);
		String val = s.display();
		g.text(font, val, x + w - pad - font.width(val), y + 1, ACCENT, true);
		g.fill(trackX - 1, trackY - 1, trackX + trackW + 1, trackY + 4, TRACK_EDGE);
		g.fill(trackX, trackY, trackX + trackW, trackY + 3, TRACK_BG);
		int fillW = (int) Math.round(trackW * frac);
		g.fill(trackX, trackY, trackX + fillW, trackY + 3, ACCENT);
		int hx = trackX + Math.max(0, Math.min(trackW - 3, fillW - 1));
		g.fill(hx, trackY - 2, hx + 3, trackY + 5, KNOB);
	}

	private String keyName(int key) {
		try {
			return InputConstants.Type.KEYBOARD.getOrCreate(key).getDisplayName().getString();
		} catch (Throwable t) {
			return "key" + key;
		}
	}

	// ----- input -----

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
		double mx = event.x(), my = event.y();
		int btn = event.button();
		boolean wasCapturing = emergencyCapture;
		emergencyCapture = false;
		List<Elem> layout = buildLayout();

		// 1) settings-box widgets first (drawn on top). The BOX panel itself covers the whole box, so it must be
		// matched LAST — otherwise it swallows every slider/toggle/bind click that lands inside it.
		if (settingsFor != null) {
			Elem boxPanel = null;
			for (Elem e : layout) {
				if (e.kind == Kind.BOX) {
					boxPanel = e;
					continue;
				}
				if (e.kind != Kind.SLIDER && e.kind != Kind.TOGGLE && e.kind != Kind.BIND
						&& e.kind != Kind.BOXCLOSE && e.kind != Kind.HEX && e.kind != Kind.TOTEM_MODE) {
					continue;
				}
				if (!e.hit(mx, my)) {
					continue;
				}
				switch (e.kind) {
					case TOTEM_MODE -> {
						if (btn == menuPrimary) {
							MirageConfig.totemMode = MirageConfig.totemMode.next();
							MirageConfig.save();
						}
						return true;
					}
					case BOXCLOSE -> { settingsFor = null; bindingModule = null; hexFocused = false; return true; }
					case HEX -> {
						if (btn == menuPrimary) {
							hexFocused = true;
							hexBuffer = ""; // type a fresh 6-digit hex; the swatch still shows the live colour
						}
						return true;
					}
					case SLIDER -> {
						if (btn == menuPrimary) {
							dragSlider = e.slider;
							sliderTrackX = e.x + 8;
							sliderTrackW = e.w - 16;
							applySlider(mx);
						}
						return true;
					}
					case TOGGLE -> {
						if (btn == menuPrimary) {
							flipToggle(e);
							MirageConfig.save();
						}
						return true;
					}
					case BIND -> {
						if (btn == menuPrimary) {
							bindingModule = (bindingModule == e.module) ? null : e.module;
						}
						return true;
					}
					default -> { }
				}
			}
			// a click on the box but not on a widget (its chrome / padding) is swallowed, not passed through
			if (boxPanel != null && boxPanel.hit(mx, my)) {
				hexFocused = false; // clicking the box background drops hex focus
				return true;
			}
		}

		// 2) module rows: left = toggle, right = open/close its settings box
		for (Elem e : layout) {
			if (e.kind == Kind.EMERGENCY && e.hit(mx, my)) {
				if (btn == InputConstants.MOUSE_BUTTON_RIGHT) {
					settingsFor = bindingModule = null;
					hexFocused = false;
					emergencyCapture = !wasCapturing;
				} else if (btn == InputConstants.MOUSE_BUTTON_LEFT) {
					settingsFor = bindingModule = null;
					hexFocused = false;
					Mirage.emergency();
				}
				return true;
			}
			if ((e.kind != Kind.MODULE && e.kind != Kind.SEED) || !e.hit(mx, my)) continue;
			boolean world = e.kind == Kind.SEED || e.module.category == Category.WORLD;
			if (world && btn == InputConstants.MOUSE_BUTTON_RIGHT) {
				openScanner(e.module);
				return true;
			}
			if (e.kind == Kind.SEED) return true;
			if (btn == (world ? InputConstants.MOUSE_BUTTON_LEFT : menuPrimary)) {
				if (e.module == Modules.THEME) {
					settingsFor = (settingsFor == e.module) ? null : e.module; // no toggle — open its hex editor
					bindingModule = null;
					hexFocused = false;
				} else {
					Mirage.toggle(e.module);
				}
			} else if (btn == (world ? InputConstants.MOUSE_BUTTON_MIDDLE : menuSecondary)) {
				settingsFor = (settingsFor == e.module) ? null : e.module;
				bindingModule = null;
				hexFocused = false;
			}
			return true;
		}

		// 3) secondary-drag a title moves that panel
		if (btn == menuSecondary) {
			for (Elem e : layout) {
				if (e.kind == Kind.TITLE && e.hit(mx, my)) {
					dragPanel = e.cat;
					dragOffX = (int) mx - e.x;
					dragOffY = (int) my - e.y;
					return true;
				}
			}
			// 5) secondary-click on empty space → look around (camera), cursor hidden + pinned
			startFreelook();
			return true;
		}

		// 6) primary-click empty space → dismiss an open box
		if (btn == menuPrimary && settingsFor != null) {
			settingsFor = null;
			bindingModule = null;
			hexFocused = false;
			return true;
		}
		return super.mouseClicked(event, doubled);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (freelook) {
			// camera turn is driven per-frame from SDL relative motion (see applyFreelookMotion), not from here
			return true;
		}
		if (dragPanel != null) {
			double mx = event.x(), my = event.y();
			int i = dragPanel.ordinal();
			panelX[i] = (int) mx - dragOffX;
			panelY[i] = (int) my - dragOffY;
			return true;
		}
		if (dragSlider != null) {
			applySlider(event.x());
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		// Freelook is NOT stopped here: SDL can emit a spurious button-up when relative mode engages, which would
		// end the look on the same frame it began. The per-frame secondaryHeld() poll in extractRenderState ends it.
		if (freelook && event.button() == menuSecondary) {
			return true;
		}
		boolean was = dragPanel != null || dragSlider != null;
		if (dragSlider != null) {
			MirageConfig.save();
		}
		dragPanel = null;
		dragSlider = null;
		return was || super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (emergencyCapture) {
			if (event.key() >= 0) {
				Mirage.bindEmergency(event.key());
				emergencyCapture = false;
			}
			return true;
		}
		if (hexFocused) {
			int k = event.key();
			if (k == InputConstants.KEY_ESCAPE || k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) { // ESC / ENTER — finish editing
				hexFocused = false;
				return true;
			}
			if (k == InputConstants.KEY_BACKSPACE) { // BACKSPACE
				if (!hexBuffer.isEmpty()) {
					hexBuffer = hexBuffer.substring(0, hexBuffer.length() - 1);
				}
				return true;
			}
			if (event.isPaste()) {
				String pasted = minecraft.keyboardHandler.getClipboard().strip();
				if (pasted.matches("#?[0-9a-fA-F]{6}")) setHex(pasted.replace("#", "").toUpperCase(Locale.ROOT));
			} else {
				char c = hexCharOf(k);
				if (c != 0 && hexBuffer.length() < 6) setHex(hexBuffer + c);
			}
			return true;
		}
		if (bindingModule != null) {
			int k = event.key();
			// ESC clears the bind; anything else becomes the quick-toggle key
			bindingModule.key = (k == InputConstants.KEY_ESCAPE) ? -1 : k;
			MirageConfig.save();
			bindingModule = null;
			return true;
		}
		return super.keyPressed(event);
	}

	private static void setHex(String digits) {
		hexBuffer = digits;
		if (digits.length() == 6) {
			MirageConfig.themeColor = MirageConfig.parseHex(digits, MirageConfig.themeColor);
			MirageConfig.applyTheme();
			MirageConfig.save();
		}
	}

	// 26.3 KeyEvent.key() is an SDL scancode. Zero follows nine on both digit rows.
	private static char hexCharOf(int k) {
		if (k >= InputConstants.KEY_A && k <= InputConstants.KEY_F) return (char) ('A' + k - InputConstants.KEY_A);
		if (k == InputConstants.KEY_0 || k == InputConstants.KEY_NUMPAD0) return '0';
		if (k >= InputConstants.KEY_1 && k <= InputConstants.KEY_9) return (char) ('1' + k - InputConstants.KEY_1);
		if (k >= InputConstants.KEY_NUMPAD1 && k <= InputConstants.KEY_NUMPAD9) return (char) ('1' + k - InputConstants.KEY_NUMPAD1);
		return 0;
	}

	private void applySlider(double mx) {
		double frac = (mx - sliderTrackX) / Math.max(1, sliderTrackW);
		frac = Math.max(0, Math.min(1, frac));
		dragSlider.set(dragSlider.min + frac * (dragSlider.max - dragSlider.min));
	}

	/** Point the menu's primary/secondary at the player's own attack / use-item mouse buttons. */
	private void resolveButtons() {
		Minecraft mc = Minecraft.getInstance();
		int p = mouseButtonOf(mc.options.keyAttack, 0);
		int s = mouseButtonOf(mc.options.keyUse, 1);
		if (p == s) { // both on the same (or neither) mouse button — don't collapse the two actions
			p = 0;
			s = 1;
		}
		menuPrimary = p;
		menuSecondary = s;
	}

	/** The GLFW mouse-button this keybind is bound to, or {@code fallback} if it is not bound to a mouse button. */
	private static int mouseButtonOf(KeyMapping km, int fallback) {
		InputConstants.Key k = ((KeyMappingAccessor) (Object) km).mirage$key();
		return (k != null && k.getType() == InputConstants.Type.MOUSE) ? k.getValue() : fallback;
	}

	/**
	 * Is the secondary (look) mouse button physically held? 26.3 windows on SDL, and entering SDL relative-mouse
	 * mode (InputConstants.grabMouse) makes MouseHandler.isRightPressed briefly report released — which was
	 * dropping freelook after a single frame. SDL_GetMouseState polls the true hardware button bitmask and is
	 * correct in relative mode. menuSecondary is MC's GLFW-style button index (0 left, 1 right, 2 middle).
	 */
	private boolean secondaryHeld() {
		int buttons = org.lwjgl.sdl.SDLMouse.SDL_GetMouseState((java.nio.FloatBuffer) null, (java.nio.FloatBuffer) null);
		int mask = switch (menuSecondary) {
			case 0 -> org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LMASK;
			case 2 -> org.lwjgl.sdl.SDLMouse.SDL_BUTTON_MMASK;
			default -> org.lwjgl.sdl.SDLMouse.SDL_BUTTON_RMASK;
		};
		return (buttons & mask) != 0;
	}

	/** Disable + pin the cursor (relative look, no edge-snap) WITHOUT closing the menu. */
	private void startFreelook() {
		if (freelook || this.minecraft == null) {
			return;
		}
		freelook = true;
		freezeX = this.minecraft.mouseHandler.xpos();
		freezeY = this.minecraft.mouseHandler.ypos();
		InputConstants.grabMouse(this.minecraft.getWindow(), freezeX, freezeY);
		// clear SDL's relative accumulator so the first frame doesn't apply a stale jump
		org.lwjgl.sdl.SDLMouse.SDL_GetRelativeMouseState((java.nio.FloatBuffer) null, (java.nio.FloatBuffer) null);
	}

	/** Give the cursor back where it was. */
	private void stopFreelook() {
		if (!freelook || this.minecraft == null) {
			return;
		}
		freelook = false;
		InputConstants.releaseMouse(this.minecraft.getWindow(), freezeX, freezeY);
	}

	/** Per-frame: turn the camera by SDL's relative mouse motion while the look button is held. */
	private void applyFreelookMotion() {
		if (this.minecraft.player == null) {
			return;
		}
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			java.nio.FloatBuffer dx = stack.mallocFloat(1);
			java.nio.FloatBuffer dy = stack.mallocFloat(1);
			org.lwjgl.sdl.SDLMouse.SDL_GetRelativeMouseState(dx, dy);
			double rx = dx.get(0), ry = dy.get(0);
			if (rx != 0 || ry != 0) {
				// turn() multiplies by 0.15 internally, matching the old GUI-space drag path's feel
				this.minecraft.player.turn(rx, ry);
			}
		}
	}

	private void openScanner(Module module) {
		stopFreelook();
		settingsFor = bindingModule = null;
		hexFocused = false;
		minecraft.gui.setScreen(new ScannerScreen(this, module, InputConstants.MOUSE_BUTTON_LEFT));
	}

	@Override
	public void onClose() {
		stopFreelook();
		bindingModule = null;
		hexFocused = false;
		MirageConfig.save();
		this.minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ----- sliders -----

	private enum SliderId {
		EAT_AT("Hunger", 1, 19),
		RECONNECT_DELAY("Retry in", 1, 60),
		LOG_HP("Log at", 0, 20),
		TOTEM_HEARTS("Swap at", 1, 10),
		REACH("Reach", MirageConfig.MIN_REACH_EXTRA, MirageConfig.MAX_REACH_EXTRA),
		HITBOX("Hitbox", MirageConfig.MIN_HITBOX, MirageConfig.MAX_HITBOX),
		VELH("KB horiz", MirageConfig.MIN_VEL, MirageConfig.MAX_VEL),
		VELV("KB vert", MirageConfig.MIN_VEL, MirageConfig.MAX_VEL),
		AIM_STRENGTH("Strength", MirageConfig.MIN_AIM_STRENGTH, MirageConfig.MAX_AIM_STRENGTH),
		AIM_FOV("FOV", MirageConfig.MIN_AIM_FOV, MirageConfig.MAX_AIM_FOV),
		AIM_RANGE("Range", MirageConfig.MIN_AIM_RANGE, MirageConfig.MAX_AIM_RANGE),
		AXE_HOLD("Hold axe", 0, MirageConfig.MAX_HOLD_MS),
		MACE_HOLD("Hold mace", 0, MirageConfig.MAX_HOLD_MS),
		PING_DELAY("Delay", MirageConfig.MIN_PING_MS, MirageConfig.MAX_PING_MS);

		final String label;
		final double min, max;

		SliderId(String label, double min, double max) {
			this.label = label;
			this.min = min;
			this.max = max;
		}

		double get() {
			return switch (this) {
				case REACH -> MirageConfig.reachExtra;
				case HITBOX -> MirageConfig.hitboxExtra;
				case VELH -> MirageConfig.velHorizontal;
				case VELV -> MirageConfig.velVertical;
				case AIM_STRENGTH -> MirageConfig.aimStrength;
				case AIM_FOV -> MirageConfig.aimFov;
				case AIM_RANGE -> MirageConfig.aimRange;
				case AXE_HOLD -> MirageConfig.axeHoldMs;
				case MACE_HOLD -> MirageConfig.maceHoldMs;
				case PING_DELAY -> MirageConfig.pingDelayMs;
				case EAT_AT -> MirageConfig.eatAt;
				case RECONNECT_DELAY -> MirageConfig.reconnectSeconds;
				case LOG_HP -> MirageConfig.logHp;
				case TOTEM_HEARTS -> MirageConfig.totemHearts;
			};
		}

		void set(double v) {
			switch (this) {
				case REACH -> MirageConfig.reachExtra = MirageConfig.clampD(v, min, max);
				case HITBOX -> MirageConfig.hitboxExtra = MirageConfig.clampD(v, min, max);
				case VELH -> MirageConfig.velHorizontal = MirageConfig.clampI((int) Math.round(v), (int) min, (int) max);
				case VELV -> MirageConfig.velVertical = MirageConfig.clampI((int) Math.round(v), (int) min, (int) max);
				case AIM_STRENGTH -> MirageConfig.aimStrength = MirageConfig.clampD(v, min, max);
				case AIM_FOV -> MirageConfig.aimFov = MirageConfig.clampD(v, min, max);
				case AIM_RANGE -> MirageConfig.aimRange = MirageConfig.clampD(v, min, max);
				case AXE_HOLD -> MirageConfig.axeHoldMs = MirageConfig.holdMs(v);
				case MACE_HOLD -> MirageConfig.maceHoldMs = MirageConfig.holdMs(v);
				case PING_DELAY -> MirageConfig.pingDelayMs = MirageConfig.clampI((int) Math.round(v), (int) min, (int) max);
				case EAT_AT -> MirageConfig.eatAt = MirageConfig.clampI((int) Math.round(v), 1, 19);
				case RECONNECT_DELAY -> MirageConfig.reconnectSeconds = MirageConfig.clampI((int) Math.round(v), 1, 60);
				case LOG_HP -> MirageConfig.logHp = MirageConfig.clampI((int) Math.round(v), 0, 20);
				case TOTEM_HEARTS -> MirageConfig.totemHearts = MirageConfig.clampI((int) Math.round(v), 1, 10);
			}
		}

		String display() {
			return switch (this) {
				case REACH -> String.format(Locale.ROOT, "%.2f", 3.0 + MirageConfig.reachExtra);
				case HITBOX -> String.format(Locale.ROOT, "+%.2f", MirageConfig.hitboxExtra);
				case VELH -> MirageConfig.velHorizontal + "%";
				case VELV -> MirageConfig.velVertical + "%";
				case AIM_STRENGTH -> Math.round(MirageConfig.aimStrength * 100) + "%";
				case AIM_FOV -> String.format(Locale.ROOT, "%.0f°", MirageConfig.aimFov);
				case AIM_RANGE -> String.format(Locale.ROOT, "%.1f", MirageConfig.aimRange);
				case AXE_HOLD, MACE_HOLD -> get() == 0 ? "Instant" : (int) get() + " ms";
				case PING_DELAY -> MirageConfig.pingDelayMs + " ms";
				case EAT_AT -> (MirageConfig.eatAt / 2) + (MirageConfig.eatAt % 2 == 0 ? "/10" : ".5/10");
				case RECONNECT_DELAY -> MirageConfig.reconnectSeconds + " s";
				case LOG_HP -> MirageConfig.logHp == 0 ? "Off" : (MirageConfig.logHp / 2) + (MirageConfig.logHp % 2 == 0 ? " ♥" : ".5 ♥");
				case TOTEM_HEARTS -> MirageConfig.totemHearts + " ♥";
			};
		}
	}
}
