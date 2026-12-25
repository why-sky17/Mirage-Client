package com.corne.mirage.gui;
import com.corne.mirage.feature.PotionRun;
import com.corne.mirage.MouseBind;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.corne.mirage.MirageConfig;
import com.corne.mirage.Layout;
import com.corne.mirage.hud.MirageHud;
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
	static int TEXT_DIMON = 0xFFC9B6E8;
	static int BIND_BG = 0xFF241A33;
	static int BIND_ACTIVE = 0xFF3A2A52;
	private static int KEY_TEXT = 0xFF7E6A9E;      // the "[key]" quick-toggle hint on a module row
	static final int SHADOW = 0x66000000;        // panel drop shadow
	static int PANEL_BG = 0xF5121319;
	static int PANEL_EDGE = 0xFF30313A;
	static final int ROW_HOVER = 0x18FFFFFF;
	private static final int TRACK_BG = 0xFF201A2A;
	private static final int TRACK_EDGE = 0xFF000000;
	private static int SWITCH_OFF = 0xFF373944;
	private static final int KNOB = 0xFFEDE4FA;
	static int TEXT_OFF = 0xFFA9ABB9;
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
		boolean modern=MirageConfig.anarchy;
		TITLE_H=modern?16:15;
		PANEL_W=modern?94:110;
		ROW_H=modern?12:14;
		PANEL_BG=modern?0xF5121319:0xF00E0E12;
		PANEL_EDGE=modern?0xFF30313A:0xFF2A2233;
		SWITCH_OFF=modern?0xFF373944:0xFF342B40;
		TEXT_OFF=modern?0xFFA9ABB9:0xFF8A8296;
		ROW_ON = (modern?0x20000000:0x33000000) | t;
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

	private static int TITLE_H = 15;
	private static int PANEL_W = 110, ROW_H = 14;
	private static final int SLIDER_H = 18;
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
	private final ThemePicker picker=new ThemePicker();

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
		refreshTheme();
		panelX=new int[Category.values().length];
		panelY=new int[panelX.length];
		positionPanels();
	}

	private boolean editing,hudPage;
	private String resizeTarget=Layout.LISTS;
	private final java.util.Set<String> selection=new java.util.LinkedHashSet<>();
	private final java.util.Map<String,Layout.Box> origins=new java.util.LinkedHashMap<>();
	private int startX,startY,endX,endY;
	private boolean marking;
	private int pw(Category cat){return Math.round(PANEL_W*Layout.scale(cat.name()));}
	private int ph(Category cat){return Math.round(panelHeight(cat)*Layout.scale(cat.name()));}
	private float scale=1;
	private static final int NAV=132;
	private int logicalWidth(){return (int)(width/scale);}
	private int logicalHeight(){return (int)(height/scale);}
	private void positionPanels(){
		boolean modern=MirageConfig.anarchy;
		int gap=modern?19:GAP;
		int needed=Category.values().length*(PANEL_W+gap)+(modern?NAV+8:6);
		scale=Math.min(1f,width/(float)needed)*Layout.scale(Layout.LISTS);
		int sw=logicalWidth(),sh=logicalHeight();
		for(Category cat:Category.values()){
			int i=cat.ordinal();
			var b=Layout.box(cat.name(),sw,sh,pw(cat),ph(cat),
				(modern?9:START_X)+(PANEL_W+gap)*i,modern?4:START_Y);
			panelX[i]=b.x();panelY[i]=b.y();
		}
	}
	private Layout.Box logo(){
		float z=Layout.scale(Layout.LOGO);
		int w=Math.round((MirageConfig.anarchy?font.width(ui("M I R A G E"))*1.65f:font.width("MIRAGE")*2f+12)*z);
		int h=Math.round(20*z);
		return Layout.box(Layout.LOGO,width,height,w,h,8,MirageConfig.anarchy?height-h-8:6);
	}
	private void edit(boolean active){
		editing=active;hudPage=false;resizeTarget=Layout.LISTS;selection.clear();origins.clear();marking=false;dragPanel=null;dragSlider=null;
		settingsFor=bindingModule=null;emergencyCapture=hexFocused=false;
		stopFreelook();
		if(!active)MirageConfig.save();
	}

	private enum Kind { PANEL, TITLE, MODULE, SEED, SOUNDS, EMERGENCY, BOX, SLIDER, TOTEM_MODE, STYLE, TOGGLE, BIND, BOXCLOSE, HEX }

	private enum Toggle {
		VEL_GROUND,
		VEL_AIR,
		VEL_LIQUID,
		VEL_SNEAK,
		TB_WEAPON,
		TB_HOLD,
		TB_ALLIES,
		TB_SHIELD,
		TB_INVIS,
		WT_WEAPON,
		WT_GROUND,
		WT_ALLIES,
		AIM_WEAPON,
		AIM_ALLIES,
		AIM_HOLD,
		CART_AUTODRAW, CART_BLAST, XBOW_BLAST, CART_DEADLY, CART_RESTOCK, XBOW_RESTOCK, ANCHOR_TOTEM, ANCHOR_RETURN, REACH_COMBO, REACH_SPRINT, HB_INVISIBLE, HB_WEAPON, ANCHOR_SAFE, LAST_TOTEM, VELJITTER, PLAYERS, MOBS, TRIAL_SPAWNS, ENTITIES, SPAWNERS, MARK_MOBS, NORMAL_VAULTS, OMINOUS_VAULTS, ALERTS }

	private static List<Toggle> togglesFor(Module m) {
		if (m == Modules.AUTO_CART) return List.of(Toggle.CART_RESTOCK,Toggle.CART_BLAST,Toggle.CART_DEADLY,Toggle.CART_AUTODRAW);
        if (m == Modules.AUTO_XBOW) return List.of(Toggle.XBOW_RESTOCK,Toggle.XBOW_BLAST);
        if (m == Modules.AUTO_ANCHOR) return List.of(Toggle.ANCHOR_SAFE,Toggle.ANCHOR_TOTEM,Toggle.ANCHOR_RETURN);
		if (m == Modules.HITBOX) return List.of(Toggle.HB_INVISIBLE,Toggle.PLAYERS,Toggle.MOBS,Toggle.TRIAL_SPAWNS,Toggle.ENTITIES,Toggle.HB_WEAPON);
		if (m == Modules.REACH) return List.of(Toggle.REACH_COMBO,Toggle.REACH_SPRINT);
		if (m == Modules.AUTO_LOG) return List.of(Toggle.LAST_TOTEM);
		if (m == Modules.VELOCITY) return List.of(Toggle.VEL_GROUND,Toggle.VEL_AIR,Toggle.VEL_LIQUID,Toggle.VEL_SNEAK,Toggle.VELJITTER);
		if (m == Modules.TRIGGERBOT) return List.of(Toggle.PLAYERS,Toggle.MOBS,Toggle.TRIAL_SPAWNS,Toggle.ENTITIES,
				Toggle.TB_WEAPON,Toggle.TB_HOLD,Toggle.TB_ALLIES,Toggle.TB_SHIELD,Toggle.TB_INVIS);
		if (m == Modules.WTAP) return List.of(Toggle.PLAYERS,Toggle.MOBS,Toggle.TRIAL_SPAWNS,Toggle.ENTITIES,
				Toggle.WT_WEAPON,Toggle.WT_GROUND,Toggle.WT_ALLIES);
		if (m == Modules.TRIAL) return List.of(Toggle.SPAWNERS, Toggle.MARK_MOBS,
				Toggle.NORMAL_VAULTS, Toggle.OMINOUS_VAULTS, Toggle.ALERTS);
		if (m == Modules.AIMASSIST) return List.of(Toggle.PLAYERS, Toggle.MOBS, Toggle.TRIAL_SPAWNS,
				Toggle.AIM_WEAPON,Toggle.AIM_ALLIES,Toggle.AIM_HOLD);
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
		if (m == Modules.FREECAM) return List.of(SliderId.FLY_SPEED);
		if (m == Modules.WTAP) return List.of(SliderId.TAP_TICKS);
		if (m == Modules.TRIGGERBOT) return List.of(SliderId.TRIGGER_RANGE);
		if (m == Modules.AUTO_ANCHOR) return List.of(SliderId.ANCHOR_SPEED,SliderId.ANCHOR_DELAY);
		if (m == Modules.AUTO_CRYSTAL) return List.of(SliderId.CRYSTAL_SPEED,SliderId.CRYSTAL_DELAY,SliderId.CRYSTAL_MARGIN);
		if (m == Modules.AUTO_HITWEB) return List.of(SliderId.WEB_SPEED,SliderId.WEB_DELAY);
		if (m == Modules.AUTO_DRAIN) return List.of(SliderId.DRAIN_SPEED,SliderId.DRAIN_DELAY);
		if (m == Modules.AUTO_XBOW) return List.of(SliderId.XBOW_SPEED,SliderId.XBOW_DELAY);
		if (m == Modules.AUTO_CART) return List.of(SliderId.CART_SPEED,SliderId.CART_LEAD);
		if (m == Modules.AUTO_EAT) return List.of(SliderId.EAT_AT);
		if (m == Modules.AUTO_RECONNECT) return List.of(SliderId.RECONNECT_DELAY);
		if (m == Modules.AUTO_LOG) return List.of(SliderId.LOG_HP);
		if (m == Modules.AUTO_TOTEM) return MirageConfig.totemMode == MirageConfig.TotemMode.MANUAL
				? List.of() : MirageConfig.totemMode == MirageConfig.TotemMode.FAST
                ? List.of(SliderId.TOTEM_SPEED,SliderId.TOTEM_HEARTS) : List.of(SliderId.TOTEM_HEARTS);
		if (m == Modules.REACH) {
			return List.of(SliderId.BLOCK_REACH,SliderId.REACH);
		}
		if (m == Modules.HITBOX) {
			return List.of(SliderId.HITBOX,SliderId.HB_HEIGHT,SliderId.HB_DISTANCE);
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
		return TITLE_H + (Modules.inCategory(cat).size() + (cat == Category.MISC ? 2 : cat == Category.WORLD ? 1 : 0)) * ROW_H;
	}

	/** A module has a settings box iff it has sliders, a sub-toggle, or (always) a keybind — i.e. every module. */
	private List<Elem> buildLayout() {
		List<Elem> out = new ArrayList<>();
		Category[] cats = Category.values();
		for (int c = 0; c < cats.length; c++) {
			Category cat = cats[c];
			int first=out.size();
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
			if (cat == Category.MISC) {
				out.add(new Elem(Kind.SOUNDS,x,ry,PANEL_W,ROW_H));
				ry+=ROW_H;
				out.add(new Elem(Kind.EMERGENCY,x,ry,PANEL_W,ROW_H));
			}
			if (cat == Category.WORLD) out.add(new Elem(Kind.SEED, x, ry, PANEL_W, ROW_H));
			for(int i=first;i<out.size();i++)out.get(i).cat=cat;
		}

		// the floating settings box, drawn (and hit) on top of everything
		if (settingsFor != null) {
			addBox(out, settingsFor);
		}
		return out;
	}

	private void addBox(List<Elem> out, Module m) {
		int ci = m.category.ordinal();
		int width=logicalWidth(),height=logicalHeight();

		boolean themeBox = m == Modules.THEME;
		List<SliderId> sliders = themeBox ? List.of() : slidersFor(m);
		List<Toggle> toggles = togglesFor(m);
		boolean side=MirageConfig.anarchy && !themeBox;
		int header=side?0:TITLE_H;
		int h = themeBox
				? TITLE_H + ROW_H + ThemePicker.HEIGHT
				: header + sliders.size() * SLIDER_H + toggles.size() * ROW_H + ROW_H; // + bind row

		// Drop the box BELOW its own panel, not beside it — the panels sit in a top row, so to the right it
		// would cover the next panel (what it used to do). Below the panel is empty space.
		if (m == Modules.AUTO_TOTEM) h += ROW_H;
		int panelH = ph(m.category);
		int bx = panelX[ci];
		int by = panelY[ci] + panelH + GAP;
		if (bx + BOX_W > width) {
			bx = Math.max(0, width - BOX_W - 2);
		}
		if (by + h > height) {
			by = panelY[ci] - h - GAP;
			if (by < 0) {
				// Tall AimAssist and TRIAL boxes may fit on neither side vertically.
				int right = panelX[ci] + pw(m.category) + GAP;
				bx = right + BOX_W <= width ? right : Math.max(0, panelX[ci] - BOX_W - GAP);
				by = Math.clamp(panelY[ci], 0, Math.max(0, height - h));
			}
		}
		if(side){
			int right=panelX[ci]+pw(m.category)+1;
			bx=right+BOX_W<=width?right:Math.max(0,panelX[ci]-BOX_W-1);
			for(Elem row:out)if(row.kind==Kind.MODULE && row.module==m){
				by=Math.clamp(panelY[ci]+Math.round((row.y-panelY[ci])*Layout.scale(m.category.name())),0,Math.max(0,height-h));
				break;
			}
		}
		Elem box = new Elem(Kind.BOX, bx, by, BOX_W, h);
		box.module = m;
		out.add(box);
		Elem close = new Elem(Kind.BOXCLOSE, bx + BOX_W - 13, by, 13, TITLE_H);
		if(!side)out.add(close);

		if (themeBox) {
			out.add(new Elem(Kind.STYLE,bx,by+TITLE_H,BOX_W,ROW_H));
			Elem hex = new Elem(Kind.HEX, bx, by + TITLE_H + ROW_H, BOX_W, ThemePicker.HEIGHT);
			hex.module = m;
			out.add(hex);
			return;
		}

		int ry = by + header;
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
			case CART_AUTODRAW -> "Autodraw Min";
			case CART_BLAST, XBOW_BLAST -> "Equip Blast Prot";
            case CART_DEADLY -> "Cancel when deadly";
            case CART_RESTOCK, XBOW_RESTOCK -> "Restock cart";
            case ANCHOR_TOTEM -> "Use totem";
			case ANCHOR_RETURN -> "Back to anchor";
			case REACH_COMBO -> "Combo";
			case REACH_SPRINT -> "Only sprinting";
			case HB_INVISIBLE -> "Vanilla-size outline";
			case HB_WEAPON -> "Only weapon";
			case ANCHOR_SAFE -> "Safe (cover)";
			case LAST_TOTEM -> "Last totem";
			case VEL_GROUND -> "On ground";
			case VEL_AIR -> "In air";
			case VEL_LIQUID -> "Skip liquids";
			case VEL_SNEAK -> "Skip sneaking";
			case TB_WEAPON -> "Weapon only";
			case TB_HOLD -> "Hold attack";
			case TB_ALLIES -> "Skip allies";
			case TB_SHIELD -> "Skip blocking";
			case TB_INVIS -> "Skip invisible";
			case WT_WEAPON -> "Weapon only";
			case WT_GROUND -> "Ground only";
			case WT_ALLIES -> "Skip allies";
			case AIM_WEAPON -> "Weapon only";
			case AIM_ALLIES -> "Skip allies";
			case AIM_HOLD -> "Hold attack";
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
			case CART_AUTODRAW -> MirageConfig.cartAutodrawMin;
			case CART_BLAST -> MirageConfig.cartBlastProt;
            case XBOW_BLAST -> MirageConfig.xbowBlastProt;
            case CART_DEADLY -> MirageConfig.cartCancelDeadly;
            case CART_RESTOCK -> MirageConfig.cartRestock;
            case XBOW_RESTOCK -> MirageConfig.xbowRestock;
            case ANCHOR_TOTEM -> MirageConfig.anchorTotem;
			case ANCHOR_RETURN -> MirageConfig.anchorReturn;
			case REACH_COMBO -> MirageConfig.reachCombo;
			case REACH_SPRINT -> MirageConfig.reachSprint;
			case HB_INVISIBLE -> MirageConfig.hbInvisible;
			case HB_WEAPON -> MirageConfig.hbWeapon;
			case ANCHOR_SAFE -> MirageConfig.anchorSafe;
			case LAST_TOTEM -> MirageConfig.logLastTotem;
			case VEL_GROUND -> MirageConfig.velGround;
			case VEL_AIR -> MirageConfig.velAir;
			case VEL_LIQUID -> MirageConfig.velSkipLiquid;
			case VEL_SNEAK -> MirageConfig.velSkipSneak;
			case TB_WEAPON -> MirageConfig.triggerWeapon;
			case TB_HOLD -> MirageConfig.triggerHold;
			case TB_ALLIES -> MirageConfig.triggerAllies;
			case TB_SHIELD -> MirageConfig.triggerShield;
			case TB_INVIS -> MirageConfig.triggerInvis;
			case WT_WEAPON -> MirageConfig.tapWeapon;
			case WT_GROUND -> MirageConfig.tapGround;
			case WT_ALLIES -> MirageConfig.tapAllies;
			case AIM_WEAPON -> MirageConfig.aimWeapon;
			case AIM_ALLIES -> MirageConfig.aimAllies;
			case AIM_HOLD -> MirageConfig.aimHold;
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
			case CART_AUTODRAW -> MirageConfig.cartAutodrawMin=on;
			case CART_BLAST -> MirageConfig.cartBlastProt=on;
            case XBOW_BLAST -> MirageConfig.xbowBlastProt=on;
            case CART_DEADLY -> MirageConfig.cartCancelDeadly=on;
            case CART_RESTOCK -> MirageConfig.cartRestock=on;
            case XBOW_RESTOCK -> MirageConfig.xbowRestock=on;
            case ANCHOR_TOTEM -> MirageConfig.anchorTotem = on;
			case ANCHOR_RETURN -> MirageConfig.anchorReturn = on;
			case REACH_COMBO -> MirageConfig.reachCombo = on;
			case REACH_SPRINT -> MirageConfig.reachSprint = on;
			case HB_INVISIBLE -> MirageConfig.hbInvisible = on;
			case HB_WEAPON -> MirageConfig.hbWeapon = on;
			case ANCHOR_SAFE -> MirageConfig.anchorSafe = on;
			case LAST_TOTEM -> MirageConfig.logLastTotem = on;
			case VEL_GROUND -> MirageConfig.velGround = on;
			case VEL_AIR -> MirageConfig.velAir = on;
			case VEL_LIQUID -> MirageConfig.velSkipLiquid = on;
			case VEL_SNEAK -> MirageConfig.velSkipSneak = on;
			case TB_WEAPON -> MirageConfig.triggerWeapon = on;
			case TB_HOLD -> MirageConfig.triggerHold = on;
			case TB_ALLIES -> MirageConfig.triggerAllies = on;
			case TB_SHIELD -> MirageConfig.triggerShield = on;
			case TB_INVIS -> MirageConfig.triggerInvis = on;
			case WT_WEAPON -> MirageConfig.tapWeapon = on;
			case WT_GROUND -> MirageConfig.tapGround = on;
			case WT_ALLIES -> MirageConfig.tapAllies = on;
			case AIM_WEAPON -> MirageConfig.aimWeapon = on;
			case AIM_ALLIES -> MirageConfig.aimAllies = on;
			case AIM_HOLD -> MirageConfig.aimHold = on;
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

		positionPanels();
		if(editing && hudPage){
			for(int i=0;i<Layout.HUD.length;i++){
				MirageHud.element(g,minecraft,i,true);
				var r=MirageHud.bounds(i,width,height,font);
				g.outline(r.x(),r.y(),r.w(),r.h(),ACCENT);
				g.text(font,ui(Layout.HUD[i]),r.x(),r.y()>11?r.y()-10:r.y()+r.h()+2,TEXT_ON,true);
			}
			editorBar(g);
			return;
		}
		var logo=logo();
		var pose=g.pose();
		pose.pushMatrix();pose.translate(logo.x(),logo.y());
		float z=Layout.scale(Layout.LOGO);pose.scale(z,z);
		pose.translate(-START_X-2,MirageConfig.anarchy?-11:-6);
		drawWordmark(g,font);
		pose.popMatrix();
		if(editing)g.outline(logo.x(),logo.y(),logo.w(),logo.h(),ACCENT);
		pose.pushMatrix();pose.scale(scale,scale);
		mouseX=(int)(mouseX/scale);mouseY=(int)(mouseY/scale);
		List<Elem> layout = buildLayout();
		for (Elem e : layout) {
			if(e.cat==null)continue;
			int i=e.cat.ordinal(),ox=panelX[i],oy=panelY[i],oldX=mouseX,oldY=mouseY;
			float factor=Layout.scale(e.cat.name());
			pose.pushMatrix();
			try{
			pose.translate((float)ox,(float)oy);pose.scale(factor,factor);pose.translate((float)-ox,(float)-oy);
			mouseX=ox+(int)Math.floor((mouseX-ox)/factor);mouseY=oy+(int)Math.floor((mouseY-oy)/factor);
			if (e.kind == Kind.PANEL) {
				if(MirageConfig.anarchy){
					g.fill(e.x,e.y+TITLE_H,e.x+e.w,e.y+e.h,0xd716181f);
					g.fill(e.x,e.y+e.h,e.x+e.w,e.y+e.h+1,0xff080910);
				}else{
					g.fill(e.x+3,e.y+4,e.x+e.w+3,e.y+e.h+4,SHADOW);
					g.fill(e.x-1,e.y-1,e.x+e.w+1,e.y+e.h+1,PANEL_EDGE);
					g.fill(e.x,e.y,e.x+e.w,e.y+e.h,PANEL_BG);
				}
				if(editing)g.outline(e.x-1,e.y-1,e.w+2,e.h+2,ACCENT);
				continue;
			}
			if(MirageConfig.anarchy && (e.kind==Kind.SEED || e.kind==Kind.EMERGENCY)){
				String name=switch(e.kind){
					case SEED->"Seed";
					default->emergencyCapture?"Press key":"Emergency";
				};
				modernRow(g,e.x,e.y,e.w,e.h,name,false,e.hit(mouseX,mouseY),e.kind==Kind.EMERGENCY?0xffffa4a4:TEXT_ON);
				continue;
			}
			switch (e.kind) {
				case TITLE -> drawTitle(g, font, e);
				case EMERGENCY -> {
					boolean hover = e.hit(mouseX, mouseY);
					g.fill(e.x, e.y, e.x + e.w, e.y + e.h, hover ? 0x994B182C : 0x662B101E);
					g.text(font, ui("EMERGENCY"), e.x + 8, e.y + 3, 0xFFFF8199, false);
					String key = emergencyCapture ? "Key?" : Mirage.emergencyLabel();
					int room = e.w - font.width("EMERGENCY") - 24;
					if (font.width(ui(key)) > room) key = font.plainSubstrByWidth(key, room - font.width("?")) + "?";
					int left = e.x + e.w - font.width(ui(key)) - 10;
					g.fill(left-3, e.y+1, e.x+e.w-7, e.y+e.h-1, emergencyCapture ? 0xFF923852 : 0xFF502438);
					g.text(font, ui(key), left, e.y + 3, 0xFFFFBEC9, false);
				}
				case SOUNDS -> {
					if(e.hit(mouseX,mouseY))g.fill(e.x,e.y,e.x+e.w,e.y+e.h,ROW_HOVER);
					g.text(font,ui("Click Sounds"),e.x+7,e.y+(e.h-8)/2,MirageConfig.clickSounds?TEXT_ON:TEXT_OFF,false);
					drawSwitch(g,e.x+e.w-23,e.y+(e.h-8)/2,MirageConfig.clickSounds,Kind.SOUNDS);
				}
				case SEED -> {
					if (e.hit(mouseX, mouseY)) g.fill(e.x, e.y, e.x + e.w, e.y + e.h, ROW_HOVER);
					g.text(font, ui("Seed"), e.x + 8, e.y + 3, TEXT_DIMON, false);
					g.text(font, "›", e.x + e.w - 30, e.y + 3, ACCENT, false);
				}
				case MODULE -> drawModule(g, font, e.module, e.x, e.y, e.w, e.h, mouseX, mouseY);
				default -> { }
			}
			}finally{pose.popMatrix();mouseX=oldX;mouseY=oldY;}
		}
		// box on top of the panels
		for (Elem e : layout) {
			if (e.kind == Kind.BOX) {
				drawBox(g, font, e);
			}
		}
		for (Elem e : layout) {
			switch (e.kind) {
				case STYLE -> {
					String style = MirageConfig.anarchy ? "Anarchy" : "Minecraft";
					g.text(font,ui("Style"),e.x+8,e.y+3,TEXT_LABEL,!MirageConfig.anarchy);
					g.text(font,ui(style+"  >"),e.x+e.w-font.width(ui(style+"  >"))-8,e.y+3,ACCENT,!MirageConfig.anarchy);
				}
				case TOTEM_MODE -> {
					g.text(font, ui("Mode"), e.x + 10, e.y + 3, TEXT_ON, false);
					String name = MirageConfig.totemMode.label + " ›";
					g.text(font, ui(name), e.x + e.w - font.width(ui(name)) - 7, e.y + 3, ACCENT, false);
				}
				case SLIDER -> drawSlider(g, font, e.slider, e.x, e.y, e.w, e.h);
				case TOGGLE -> {
					boolean on = toggleState(e);
					if(MirageConfig.anarchy){
						if(e.hit(mouseX,mouseY))g.fill(e.x,e.y,e.x+e.w,e.y+e.h,0x22ffffff);
						drawSwitch(g,e.x+2,e.y+2,on,e.module.id+":"+e.toggle);
						g.text(font,ui(toggleLabel(e)),e.x+21,e.y+2,TEXT_ON,false);
						break;
					}
					g.text(font, ui(toggleLabel(e)), e.x + 10, e.y + 3, on ? TEXT_ON : TEXT_OFF, false);
					drawSwitch(g, e.x + e.w - 22, e.y + 3, on,e.module.id+":"+e.toggle);
				}
				case BIND -> drawBind(g, font, e, e.hit(mouseX, mouseY));
				case HEX -> drawHex(g, font, e, mouseX, mouseY);
				case BOXCLOSE -> g.text(font, "✕", e.x + 3, e.y + 4, TEXT_OFF, false);
				default -> { }
			}
		}
		if(!editing)nav(g,mouseX,mouseY);
		pose.popMatrix();
		if(editing)editorBar(g);
	}

	private void modernRow(GuiGraphicsExtractor g,int x,int y,int w,int h,String text,boolean on,boolean hover,int color){
		if(on || hover)g.fill(x,y,x+w,y+h,on?darken(ACCENT,hover?.95:.80):0x35ffffff);
		var name=ui(text);
		g.text(font,name,x+(w-font.width(name))/2,y+(h-8)/2,color,false);
	}
	private static final String[] TABS={"Modules","Configs","Layout"};
	private static final String[] LINKS={"Saved Configs","Edit Layout"};
	private int navWidth(){return MirageConfig.anarchy?NAV:164;}
	private int navHeight(){return MirageConfig.anarchy?12:16;}
	private int navChoice(double mx,double my){
		double offset=mx-(logicalWidth()-navWidth()-4);
		if(my<4 || my>=4+navHeight() || offset<0 || offset>=navWidth())return -1;
		return MirageConfig.anarchy?(int)offset/44:1+(int)offset/82;
	}
	private void nav(GuiGraphicsExtractor g,int mx,int my){
		int x=logicalWidth()-navWidth()-4;
		boolean modern=MirageConfig.anarchy;
		String[] labels=modern?TABS:LINKS;
		int cell=navWidth()/labels.length;
		int hovered=navChoice(mx,my);
		g.fill(x,4,x+navWidth(),4+navHeight(),modern?0xef11131c:PANEL_BG);
		for(int i=0;i<labels.length;i++){
			int choice=modern?i:i+1;
			if(!modern)g.outline(x+i*cell,4,cell,navHeight(),hovered==choice?ACCENT:PANEL_EDGE);
			modernRow(g,x+i*cell,4,cell,navHeight(),labels[i],false,hovered==choice,choice==0?KEY_TEXT:TEXT_ON);
		}
	}
	private void editorBar(GuiGraphicsExtractor g){
		if(marking){
			int l=Math.min(startX,endX),t=Math.min(startY,endY),w=Math.abs(endX-startX),h=Math.abs(endY-startY);
			g.fill(l,t,l+w,t+h,(ACCENT&0xffffff)|0x33000000);g.outline(l,t,w,h,ACCENT);
		}
		var boxes=editorBoxes();
		for(String id:selection){
			var b=boxes.get(id);
			g.fill(b.x(),b.y(),b.x()+b.w(),b.y()+b.h(),(ACCENT&0xffffff)|0x33000000);
			g.outline(b.x()-1,b.y()-1,b.w()+2,b.h()+2,0xffffffff);
		}
		int x=width/2-132,y=height-22;
		String[] labels={hudPage?"Menu":"HUD",Layout.snap?"Snap on":"Snap off","Reset","Done"};
		round(g,x-3,y-24,270,45,0xf00d1019);
		g.fill(x,y-3,x+264,y-2,PANEL_EDGE);
		modernRow(g,x,y-21,102,17,selection.size()>1?selection.size()+" selected":resizeTarget+"  >",false,false,TEXT_DIMON);
		modernRow(g,x+103,y-21,20,17,"-",false,true,TEXT_ON);
		modernRow(g,x+124,y-21,46,17,Math.round(Layout.scale(resizeTarget)*100)+"%",false,false,TEXT_ON);
		modernRow(g,x+171,y-21,20,17,"+",false,true,TEXT_ON);
		modernRow(g,x+192,y-21,72,17,"Reset size",false,false,TEXT_LABEL);
		for(int i=0;i<4;i++)modernRow(g,x+i*66,y,66,17,labels[i],i==3,false,TEXT_ON);
	}
	private boolean editorClick(double x,double y){
		int ix=width/2-132;
		if(y>=height-46 && y<height-22 && x>=ix-3 && x<ix+267){
			double dx=x-ix;
			if(dx<103){
				selection.clear();var choices=hudPage?Layout.HUD:new String[]{Layout.LISTS,Layout.LOGO};
				int index=java.util.Arrays.asList(choices).indexOf(resizeTarget);
				resizeTarget=choices[(index+1)%choices.length];
			}else if(dx<123)resize(-1);
			else if(dx>=171 && dx<192)resize(1);
			else resize(0);
			return true;
		}
		if(y>=height-22 && y<height-5 && x>=ix && x<ix+264){
			switch((int)(x-ix)/66){
				case 0->{selection.clear();hudPage=!hudPage;resizeTarget=hudPage?Layout.HUD[0]:Layout.LISTS;}
				case 1->{Layout.snap=!Layout.snap;SwitchFeedback.click();}
				case 2->Layout.reset();
				case 3->edit(false);
			}
			return true;
		}
		startX=endX=(int)x;startY=endY=(int)y;
		origins.clear();
		var boxes=editorBoxes();
		String hit=null;
		for(var entry:boxes.entrySet())if(entry.getValue().hit(x,y))hit=entry.getKey();
		marking=hit==null;
		if(marking || !selection.contains(hit))selection.clear();
		if(!marking){
			selection.add(hit);
			resizeTarget=hit;
			for(String key:selection)origins.put(key,boxes.get(key));
		}
		return true;
	}
	private java.util.Map<String,Layout.Box> editorBoxes(){
		var boxes=new java.util.LinkedHashMap<String,Layout.Box>();
		if(hudPage){
			for(int i=0;i<Layout.HUD.length;i++)boxes.put(Layout.HUD[i],MirageHud.bounds(i,width,height,font));
		}else{
			boxes.put(Layout.LOGO,logo());
			for(var cat:Category.values()){
				int i=cat.ordinal();
				boxes.put(cat.name(),new Layout.Box(Math.round(panelX[i]*scale),Math.round(panelY[i]*scale),
					Math.round(pw(cat)*scale),Math.round(ph(cat)*scale)));
			}
		}
		return boxes;
	}
	private void place(String id,int x,int y,Layout.Box b){
		if(hudPage || id.equals(Layout.LOGO)) Layout.place(id,x,y,width-b.w(),height-b.h());
		else{
			var c=Category.valueOf(id);
			Layout.place(id,Math.round(x/scale),Math.round(y/scale),logicalWidth()-pw(c),logicalHeight()-ph(c));
		}
	}
	private void resize(double step){
		if(selection.isEmpty()){
			if(step==0)Layout.resetSize(resizeTarget);else Layout.zoom(resizeTarget,step);
			return;
		}
		var before=editorBoxes();
		int x=width,y=height;
		for(String id:selection){
			x=Math.min(x,before.get(id).x());y=Math.min(y,before.get(id).y());
			if(step==0)Layout.resetSize(id);else Layout.zoom(id,step);
		}
		var after=editorBoxes();
		for(String id:selection){
			var b=before.get(id);var next=after.get(id);
			place(id,x+Math.round((b.x()-x)*next.w()/(float)Math.max(1,b.w())),
				y+Math.round((b.y()-y)*next.h()/(float)Math.max(1,b.h())),next);
		}
		positionPanels();
	}
	@Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
		if(!editing){
			if(settingsFor!=null && vertical!=0)for(var e:buildLayout()){
				if(e.kind!=Kind.SLIDER || !e.hit(x/scale,y/scale))continue;
				var s=e.slider;
				double step=s.speed!=null?.05:switch(s){
					case REACH,BLOCK_REACH -> .001;
					case HITBOX -> .0003;
					case HB_HEIGHT -> .0009;
					case HB_DISTANCE,AIM_RANGE -> .1;
					case AIM_STRENGTH -> .01;
					case AXE_HOLD,MACE_HOLD -> 5;
					default -> 1;
				};
				s.set(Math.clamp(s.get()+Math.signum(vertical)*step,s.min,s.max));
				MirageConfig.save();return true;
			}
			return super.mouseScrolled(x,y,horizontal,vertical);
		}
		if(!selection.isEmpty()){resize(vertical);return true;}
		if(y<height-46 || Math.abs(x-width/2d)>135){
			if(hudPage){
				for(int i=Layout.HUD.length-1;i>=0;i--)if(MirageHud.bounds(i,width,height,font).hit(x,y)){
					resizeTarget=Layout.HUD[i];break;
				}
			}else resizeTarget=logo().hit(x,y)?Layout.LOGO:Layout.LISTS;
		}
		Layout.zoom(resizeTarget,vertical);
		return true;
	}

	// Match the atlas texel grid to the actual framebuffer scale. Fractional
	// nearest-neighbour scaling drops whole strokes from small TTF glyphs.
	private static net.minecraft.network.chat.FontDescription.Resource[] fonts(String base,int original){
		var fonts=new net.minecraft.network.chat.FontDescription.Resource[7];
		for(int i=1;i<=6;i++)fonts[i]=new net.minecraft.network.chat.FontDescription.Resource(
			net.minecraft.resources.Identifier.fromNamespaceAndPath("mirage",i==original?base:base+i));
		return fonts;
	}
	private static final net.minecraft.network.chat.FontDescription.Resource[] UI=fonts("ui",4),HEADING=fonts("heading",6);
	private static int fontScale(){return Math.clamp(Minecraft.getInstance().getWindow().getGuiScale(),1,6);}
	static void formatField(net.minecraft.client.gui.components.EditBox field){
		if(MirageConfig.anarchy)field.addFormatter((value,start)->ui(value).getVisualOrderText());
	}
	static Component ui(String text) {
		if(!MirageConfig.anarchy)return Component.literal(text);
		return Component.literal(text).withStyle(style -> style.withFont(UI[fontScale()]));
	}
	static void round(GuiGraphicsExtractor g,int x,int y,int w,int h,int color) {
		if(!MirageConfig.anarchy){g.fill(x,y,x+w,y+h,color);return;}
		g.fill(x+2,y,x+w-2,y+1,color);
		g.fill(x+1,y+1,x+w-1,y+2,color);
		g.fill(x,y+2,x+w,y+h-2,color);
		g.fill(x+1,y+h-2,x+w-1,y+h-1,color);
		g.fill(x+2,y+h-1,x+w-2,y+h,color);
	}
	private void drawWordmark(GuiGraphicsExtractor g, Font font) {
		if (!MirageConfig.anarchy) {
			Matrix3x2fStack pose = g.pose();
			pose.pushMatrix();
			pose.translate(START_X + 2f, 6f);
			pose.scale(2.0f, 2.0f);
			g.text(font, Component.literal("MIRAGE").withStyle(ChatFormatting.BOLD), 1, 1, 0xFF000000, false);
			g.text(font, Component.literal("MIRAGE").withStyle(ChatFormatting.BOLD), 0, 0, ACCENT, false);
			pose.popMatrix();
			int wordW = (int) (font.width("MIRAGE") * 2.0f);
			g.fill(START_X + 2, 6 + 18, START_X + 2 + wordW, 6 + 19, ACCENT);
			return;
		}
		var pose=g.pose();
		pose.pushMatrix();
		pose.translate(START_X+2f,11f);
		pose.scale(1.65f,1.65f);
		g.text(font,ui("M I R A G E"),0,0,ACCENT,false);
		pose.popMatrix();
	}

	private void drawTitle(GuiGraphicsExtractor g, Font font, Elem e) {
		if (!MirageConfig.anarchy) {
			int mid = e.y + e.h / 2;
			g.fill(e.x, e.y, e.x + e.w, mid, TITLE_TOP);
			g.fill(e.x, mid, e.x + e.w, e.y + e.h, TITLE_BOT);
			g.fill(e.x, e.y + e.h - 1, e.x + e.w, e.y + e.h, ACCENT);
			g.fill(e.x + 4, e.y + 4, e.x + 6, e.y + e.h - 4, ACCENT); // accent tick
			g.text(font, Component.literal(e.cat.label).withStyle(ChatFormatting.BOLD), e.x + 10, e.y + 4, TEXT_ON, true);
			return;
		}
		g.fill(e.x-5,e.y,e.x+e.w+5,e.y+e.h,0xec11131a);
		var label=Component.literal(e.cat==Category.WORLD?"World":e.cat.label).withStyle(style -> style.withFont(HEADING[fontScale()]));
		g.text(font,label,e.x+(e.w-font.width(label))/2,e.y+4,TEXT_ON,false);
	}

	private void drawModule(GuiGraphicsExtractor g, Font font, Module m, int x, int y, int w, int h, int mouseX, int mouseY) {
		boolean isTheme = m == Modules.THEME;
		boolean active = Mirage.active(m);
		boolean gatedOff = m.enabled && !active;
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		boolean open = m == settingsFor;
		if(MirageConfig.anarchy){
			boolean trade=m==Modules.VILLAGER || Modules.potionAction(m);
            float amount=trade?0:SwitchFeedback.position(m,m.enabled && !isTheme?1:0);
			if(amount>0)g.fill(x,y,x+w,y+h,mix(0x00101018,darken(ACCENT,hover?.95:.80),amount));
			modernRow(g,x,y,trade?w-17:w,h,m.name,false,amount==0 && (hover || open),Modules.locked(m)?TEXT_OFF:TEXT_ON);
            if(trade)TradeIcons.action(g,x+w-16,y+(h-10)/2,m==Modules.VILLAGER?VillageScreen.working():PotionRun.running(m),hover);
			return;
		}
		if (!isTheme && m.enabled) {
			if(MirageConfig.anarchy)round(g,x+3,y,w-6,h-1,ROW_ON);
			else {
				g.fill(x,y,x+w,y+h,ROW_ON);
				g.fill(x,y,x+2,y+h,active?ACCENT:ACCENT_DIM);
			}
		} else if (hover || open) {
			round(g,x+3,y,w-6,h-1,ROW_HOVER);
		}
		int color = isTheme ? TEXT_DIMON : active ? TEXT_ON : gatedOff ? TEXT_DIMON : TEXT_OFF;
		g.text(font, ui(m.name), x + 8, y + 3, color, !MirageConfig.anarchy);
		if (m.key >= 0) {
			int start = x + 11 + font.width(ui(m.name));
			int space = x + w - (open || m.category == Category.WORLD ? 34 : 24) - start;
			String hint = "[" + keyName(m.key) + "]";
			if (font.width(ui(hint)) <= space) g.text(font, ui(hint), start, y + 3, KEY_TEXT, false);
		}
		if (open || m.category == Category.WORLD) {
			g.text(font, "›", x + w - 30, y + 3, ACCENT, false);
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
		} else if(m==Modules.VILLAGER || Modules.potionAction(m)){
            drawTradeButton(g,x+w-23,y+3,m==Modules.VILLAGER?VillageScreen.working():PotionRun.running(m),hover);
        } else {
			drawSwitch(g, x + w - 23, y + 3, m.enabled,m);
		}
	}

	private void drawBox(GuiGraphicsExtractor g, Font font, Elem e) {
		if (!MirageConfig.anarchy) {
			g.fill(e.x + 3, e.y + 4, e.x + e.w + 3, e.y + e.h + 4, SHADOW);
			g.fill(e.x - 1, e.y - 1, e.x + e.w + 1, e.y + e.h + 1, ACCENT);
			g.fill(e.x, e.y, e.x + e.w, e.y + e.h, BOX_BG);
			// header
			g.fill(e.x, e.y, e.x + e.w, e.y + TITLE_H, TITLE_TOP);
			g.fill(e.x, e.y + TITLE_H - 1, e.x + e.w, e.y + TITLE_H, ACCENT);
			g.text(font, Component.literal(e.module.name).withStyle(ChatFormatting.BOLD), e.x + 6, e.y + 4, ACCENT, true);
			return;
		}
		if(e.module!=Modules.THEME){
			g.fill(e.x-1,e.y-1,e.x+e.w+1,e.y+e.h+1,0x9905090c);
			g.fill(e.x,e.y,e.x+e.w,e.y+e.h,0xc4151619);
			return;
		}
		round(g,e.x+1,e.y+3,e.w,e.h,SHADOW);
		round(g,e.x-1,e.y-1,e.w+2,e.h+2,PANEL_EDGE);
		round(g,e.x,e.y,e.w,e.h,BOX_BG);
		g.text(font,ui(e.module.name),e.x+7,e.y+5,ACCENT,false);
	}

	private void drawBind(GuiGraphicsExtractor g, Font font, Elem e, boolean hover) {
		boolean capturing = bindingModule == e.module;
		String label = capturing ? "Key / mouse" : e.module.key < 0 ? "None" : keyName(e.module.key);
		if(MirageConfig.anarchy){
			modernRow(g,e.x+1,e.y,e.w-2,e.h,capturing?label:"Bind: "+label,capturing,hover,TEXT_ON);
			return;
		}
		int available = e.w - 28 - font.width("Keybind");
		if (font.width(ui(label)) > available) label = font.plainSubstrByWidth(label, available - font.width("…")) + "…";
		int cap = Math.max(26, font.width(ui(label)) + 10);
		int x = e.x + e.w - 7 - cap, y = e.y + 1;
		int edge = capturing ? ACCENT : hover ? TEXT_DIMON : ACCENT_DIM;
		g.text(font, ui("Keybind"), e.x + 9, e.y + 3, capturing || hover ? TEXT_ON : TEXT_LABEL, false);
		round(g,x,y,cap,12,edge);
		round(g,x+1,y+1,cap-2,9,capturing || hover ? BIND_ACTIVE : BIND_BG);
		g.text(font, ui(label), x + (cap - font.width(ui(label))) / 2, y + 2, capturing ? TEXT_ON : TEXT_DIMON, false);
	}

	private void drawHex(GuiGraphicsExtractor g, Font font, Elem e,int mx,int my) {
		int theme = MirageConfig.themeColor & 0xFFFFFF;
		picker.sync(theme);
		picker.draw(g,e.x,e.y);
		String shown = hexFocused ? hexBuffer : String.format(Locale.ROOT, "%06X", theme);
		int x=e.x+6,y=e.y+ThemePicker.FIELD_Y,right=e.x+e.w-6,reset=e.x+ThemePicker.RESET_X;
		int bottom=y+ThemePicker.FIELD_H;
		g.fill(x-1,y-1,reset-4,bottom+1,hexFocused?TEXT_DIMON:TRACK_EDGE);
		g.fill(x,y,reset-5,bottom,0xff21212b);
		g.text(font,ui("#"+shown+(hexFocused?"_":"")),x+4,y+3,TEXT_ON,false);
		boolean hover=mx>=reset && mx<right && my>=y && my<bottom;
		g.fill(reset,y,right,bottom,hover?0xff45455a:0xff30303e);
		g.text(font,ui("Reset"),(reset+right-font.width(ui("Reset")))/2,y+3,TEXT_ON,false);
	}

	private void updatePicker(double mx,double my){
		MirageConfig.themeColor=picker.move(mx,my);
		MirageConfig.applyTheme();
		refreshTheme();
	}

	private static int mix(int a,int b,float t){
		int result=0;
		for(int shift=0;shift<32;shift+=8){
			int from=a>>>shift&255,to=b>>>shift&255;
			result|=Math.round(from+(to-from)*t)<<shift;
		}
		return result;
	}

	// Recessed track and raised square thumb with a one-pixel bevel.
	static void drawSwitch(GuiGraphicsExtractor g,int x,int y,boolean on,Object key){
		float amount=SwitchFeedback.position(key,on?1:0);
		int track=mix(SWITCH_OFF,ACCENT,amount);
		g.fill(x-1,y-1,x+17,y+9,TRACK_EDGE);
		g.fill(x,y,x+16,y+8,track);
		g.fill(x,y,x+16,y+1,0x64000000);
		g.fill(x,y+7,x+16,y+8,0x32ffffff);
		thumb(g,x+Math.round(9*amount),y);
	}

	static void thumb(GuiGraphicsExtractor g,int x,int y){
		raisedFace(g,x,y,7);
		g.fill(x+3,y+2,x+4,y+5,0xffa4a8b7);
	}

	private static void raisedFace(GuiGraphicsExtractor g,int x,int y,int width){
		g.fill(x,y,x+width,y+8,0xff747887);
		g.fill(x,y,x+width,y+6,0xffe6e8ed);
		g.fill(x,y,x+width,y+1,0xffffffff);
		g.fill(x,y+1,x+1,y+6,0xfff9faff);
		g.fill(x+width-1,y+1,x+width,y+6,0xffbdc1ce);
	}

	private static void drawTradeButton(GuiGraphicsExtractor g,int x,int y,boolean stop,boolean hover){
		g.fill(x-1,y-1,x+17,y+9,TRACK_EDGE);
		raisedFace(g,x,y,16);
		int ink=stop?0xff963441:SWITCH_OFF;
		if(hover)ink=stop?0xffcd223b:0xff11111a;
		if(stop)g.fill(x+6,y+1,x+10,y+5,ink);
		else for(int i=0;i<3;i++)g.fill(x+6,y+1+i,x+7+i*2,y+6-i,ink);
	}

	private void drawSlider(GuiGraphicsExtractor g, Font font, SliderId s, int x, int y, int w, int h) {
		int pad = 8;
		int trackX = x + pad, trackW = w - 2 * pad, trackY = y + 12;
		double frac = (s.get() - s.min) / (s.max - s.min);
		frac = Math.max(0, Math.min(1, frac));
		if(MirageConfig.anarchy){
			g.text(font,ui(s.label+": "+s.display()),x+4,y+1,TEXT_ON,false);
			int cx=trackX+(int)Math.round(trackW*frac);
			g.fill(trackX,trackY,trackX+trackW,trackY+2,0xff85868a);
			g.fill(trackX,trackY,cx,trackY+2,ACCENT);
			round(g,cx-3,trackY-2,6,6,ACCENT);
			return;
		}
		g.text(font, ui(s.label), trackX, y + 1, TEXT_LABEL, false);
		String val = s.display();
		g.text(font, ui(val), x + w - pad - font.width(ui(val)), y + 1, ACCENT, false);
		g.fill(trackX - 1, trackY - 1, trackX + trackW + 1, trackY + 4, TRACK_EDGE);
		g.fill(trackX, trackY, trackX + trackW, trackY + 3, TRACK_BG);
		int fillW = (int) Math.round(trackW * frac);
		g.fill(trackX, trackY, trackX + fillW, trackY + 3, ACCENT);
		int hx = trackX + Math.max(0, Math.min(trackW - 3, fillW - 1));
		g.fill(hx, trackY - 2, hx + 3, trackY + 5, KNOB);
	}

	static String keyName(int key) {
        if(MouseBind.mouse(key))return MouseBind.label(key);
		try {
			return InputConstants.Type.KEYBOARD.getOrCreate(key).getDisplayName().getString();
		} catch (Throwable t) {
			return "key" + key;
		}
	}

	// ----- input -----

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
		int btn = event.button();
        if(bindingModule!=null && MouseBind.capture(bindingModule,btn)){
            bindingModule=null;
            MirageConfig.save();
            return true;
        }
		if(editing)return btn!=InputConstants.MOUSE_BUTTON_LEFT || editorClick(event.x(),event.y());
		double mx = event.x()/scale, my = event.y()/scale;
		int choice=navChoice(mx,my);
		if(choice>=0){
			if(btn!=InputConstants.MOUSE_BUTTON_LEFT)return true;
			emergencyCapture=false;
			settingsFor=bindingModule=null;hexFocused=false;
			if(choice==1)minecraft.gui.setScreen(new LibraryScreen(this,null));
			if(choice==2)edit(true);
			return true;
		}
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
						&& e.kind != Kind.BOXCLOSE && e.kind != Kind.HEX && e.kind != Kind.TOTEM_MODE && e.kind != Kind.STYLE) {
					continue;
				}
				if (!e.hit(mx, my)) {
					continue;
				}
				switch (e.kind) {
					case STYLE -> {
						if(btn==menuPrimary){
							hexFocused=false;
							MirageConfig.anarchy=!MirageConfig.anarchy;
							SwitchFeedback.click();
							refreshTheme();
							MirageConfig.save();
						}
						return true;
					}
					case TOTEM_MODE -> {
						if (btn == menuPrimary) {
							MirageConfig.totemMode = MirageConfig.totemMode.next();
							SwitchFeedback.click();
							MirageConfig.save();
						}
						return true;
					}
					case BOXCLOSE -> { settingsFor = null; bindingModule = null; hexFocused = false; return true; }
					case HEX -> {
						if(btn!=menuPrimary)return true;
						hexFocused=false;
						picker.sync(MirageConfig.themeColor);
						if(picker.begin(e.x,e.y,mx,my))updatePicker(mx,my);
						else if(my>=e.y+ThemePicker.FIELD_Y && my<e.y+ThemePicker.FIELD_Y+ThemePicker.FIELD_H){
							if(mx>=e.x+ThemePicker.RESET_X && mx<e.x+e.w-6){
								setHex(String.format(Locale.ROOT,"%06X",MirageConfig.DEFAULT_THEME));
								SwitchFeedback.click();
							}else if(mx>=e.x+6 && mx<e.x+ThemePicker.RESET_X-5){
								hexFocused=true;
								hexBuffer="";
							}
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
							boolean before=toggleState(e);
							flipToggle(e);
							if(toggleState(e)!=before)SwitchFeedback.toggle(e.module.id+":"+e.toggle,!before);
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
		for (int index=layout.size()-1;index>=0;index--) {
			Elem e=layout.get(index);
			if(e.cat==null)continue;
			int i=e.cat.ordinal();
			float factor=Layout.scale(e.cat.name());
			mx=panelX[i]+(event.x()/scale-panelX[i])/factor;
			my=panelY[i]+(event.y()/scale-panelY[i])/factor;
			if(e.kind==Kind.TITLE && e.hit(mx,my) && btn==menuSecondary){
				dragPanel=e.cat;dragOffX=(int)(event.x()/scale)-e.x;dragOffY=(int)(event.y()/scale)-e.y;return true;
			}
			if(e.kind==Kind.PANEL && e.hit(mx,my))return true;
			if(e.kind==Kind.SOUNDS && e.hit(mx,my) && btn==menuPrimary){
				MirageConfig.clickSounds=!MirageConfig.clickSounds;
				SwitchFeedback.toggle(Kind.SOUNDS,MirageConfig.clickSounds);
				MirageConfig.save();
				return true;
			}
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
            if(Modules.potionAction(e.module)){
                if(btn==menuSecondary)minecraft.gui.setScreen(new PotScreen(this,e.module));
                else if(btn==menuPrimary){
                    var slots=e.module==Modules.HP_POT?MirageConfig.pots.hp:MirageConfig.pots.buffs;
                    if(!PotionRun.running(e.module) && java.util.Arrays.stream(slots).allMatch(v->v==com.corne.mirage.feature.PotPlan.Effect.NONE))
                        minecraft.gui.setScreen(new PotScreen(this,e.module));
                    else {onClose();Mirage.toggle(e.module);}
                }
                return true;
            }
            if(e.module==Modules.VILLAGER && btn==menuPrimary){
                VillageScreen.quick(minecraft,this);
                return true;
            }
            if(e.module==Modules.VILLAGER && btn==menuSecondary){
                minecraft.gui.setScreen(new VillageScreen(this));
                return true;
            }
			boolean world = e.kind == Kind.SEED || e.module.category == Category.WORLD;
			if (world && btn == InputConstants.MOUSE_BUTTON_RIGHT) {
				if (e.module == Modules.BLOCK_ESP || e.module == Modules.ENTITY_ESP)
					minecraft.gui.setScreen(new LibraryScreen(this,e.module));
				else openScanner(e.module);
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
		if(picker.dragging() && event.button()==menuPrimary){
			updatePicker(event.x()/scale,event.y()/scale);
			return true;
		}
		if (freelook) {
			// camera turn is driven per-frame from SDL relative motion (see applyFreelookMotion), not from here
			return true;
		}
		if(marking){
			endX=(int)event.x();endY=(int)event.y();selection.clear();
			editorBoxes().forEach((id,b)->{
				if(b.intersects(startX,startY,endX,endY))selection.add(id);
			});
			if(!selection.isEmpty())resizeTarget=selection.iterator().next();
			return true;
		}
		if(!origins.isEmpty()){
			int l=width,t=height,r=0,bottom=0;
			for(var b:origins.values()){
				l=Math.min(l,b.x());t=Math.min(t,b.y());r=Math.max(r,b.x()+b.w());bottom=Math.max(bottom,b.y()+b.h());
			}
			int dx=Layout.align(l+(int)event.x()-startX,width-r+l)-l;
			int dy=Layout.align(t+(int)event.y()-startY,height-bottom+t)-t;
			origins.forEach((id,b)->place(id,b.x()+dx,b.y()+dy,b));
			positionPanels();return true;
		}
		if (dragPanel != null) {
			Layout.move(dragPanel.name(),(int)(event.x()/scale)-dragOffX,(int)(event.y()/scale)-dragOffY,
					logicalWidth()-pw(dragPanel),logicalHeight()-ph(dragPanel));
			positionPanels();
			return true;
		}
		if (dragSlider != null) {
			applySlider(event.x()/scale);
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if(picker.dragging() && event.button()==menuPrimary){
			picker.end();
			MirageConfig.save();
			return true;
		}
		// Freelook is NOT stopped here: SDL can emit a spurious button-up when relative mode engages, which would
		// end the look on the same frame it began. The per-frame secondaryHeld() poll in extractRenderState ends it.
		if (freelook && event.button() == menuSecondary) {
			return true;
		}
		boolean was = marking || !origins.isEmpty() || dragPanel != null || dragSlider != null;
		if(marking || !origins.isEmpty())MirageConfig.save();
		marking=false;origins.clear();
		if (dragSlider != null) {
			MirageConfig.save();
		}
		dragPanel = null;
		dragSlider = null;
		return was || super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
        if(!emergencyCapture && !hexFocused && bindingModule==null && minecraft.player!=null && minecraft.options.keyChat.matches(event)){
            stopFreelook();
            dragPanel=null;dragSlider=null;marking=false;origins.clear();
            minecraft.gui.setScreen(new MenuChat(this));
            return true;
        }
		if(editing){if(event.key()==InputConstants.KEY_ESCAPE)edit(false);return true;}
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
		int p = mouseButtonOf(mc.options.keyAttack, InputConstants.MOUSE_BUTTON_LEFT);
		int s = mouseButtonOf(mc.options.keyUse, InputConstants.MOUSE_BUTTON_RIGHT);
		if (p == s) { // both on the same (or neither) mouse button — don't collapse the two actions
			p = InputConstants.MOUSE_BUTTON_LEFT;
			s = InputConstants.MOUSE_BUTTON_RIGHT;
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
		picker.end();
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
		ANCHOR_SPEED(MirageConfig.AutoSpeed.ANCHOR),
		CRYSTAL_SPEED(MirageConfig.AutoSpeed.CRYSTAL),
		CART_SPEED(MirageConfig.AutoSpeed.CART),
		XBOW_SPEED(MirageConfig.AutoSpeed.XBOW),
		WEB_SPEED(MirageConfig.AutoSpeed.WEB),
		DRAIN_SPEED(MirageConfig.AutoSpeed.DRAIN),
		TOTEM_SPEED(MirageConfig.AutoSpeed.TOTEM),
		ANCHOR_DELAY("Step delay", 1, 8),
		CRYSTAL_DELAY("Cycle delay", 1, 10),
		CRYSTAL_MARGIN("Health buffer", 0, 10),
		WEB_DELAY("Cooldown", 5, 100),
		DRAIN_DELAY("Cooldown", 4, 50),
		XBOW_DELAY("Step delay", 1, 6),
		CART_LEAD("Lead time", 4, 20),
		BLOCK_REACH("Blocks", -1.5, 1.5),
		HB_DISTANCE("Distance", 0, 6),
		HB_HEIGHT("Height", 0, 0.9),
		EAT_AT("Hunger", 1, 19),
		RECONNECT_DELAY("Retry in", 1, 60),
		LOG_HP("Log at", 0, 20),
		TOTEM_HEARTS("Swap at", 1, 10),
		REACH("Entities", MirageConfig.MIN_REACH_EXTRA, MirageConfig.MAX_REACH_EXTRA),
		HITBOX("Width", MirageConfig.MIN_HITBOX, MirageConfig.MAX_HITBOX),
		TAP_TICKS("Release",1,5),
		TRIGGER_RANGE("Max distance",0,60),
		VELH("KB horiz", MirageConfig.MIN_VEL, MirageConfig.MAX_VEL),
		VELV("KB vert", MirageConfig.MIN_VEL, MirageConfig.MAX_VEL),
		AIM_STRENGTH("Strength", MirageConfig.MIN_AIM_STRENGTH, MirageConfig.MAX_AIM_STRENGTH),
		AIM_FOV("FOV", MirageConfig.MIN_AIM_FOV, MirageConfig.MAX_AIM_FOV),
		FLY_SPEED("Speed", 1, 50),
		AIM_RANGE("Range", MirageConfig.MIN_AIM_RANGE, MirageConfig.MAX_AIM_RANGE),
		AXE_HOLD("Hold axe", 0, MirageConfig.MAX_HOLD_MS),
		MACE_HOLD("Hold mace", 0, MirageConfig.MAX_HOLD_MS),
		PING_DELAY("Delay", MirageConfig.MIN_PING_MS, MirageConfig.MAX_PING_MS);

		final String label;
		final double min, max;

        MirageConfig.AutoSpeed speed;
        SliderId(MirageConfig.AutoSpeed speed) {
            this("Speed",.25,3);
            this.speed=speed;
        }
        SliderId(String label, double min, double max) {
			this.label = label;
			this.min = min;
			this.max = max;
		}

		double get() {
			return switch (this) {
				case ANCHOR_SPEED,CRYSTAL_SPEED,CART_SPEED,XBOW_SPEED,WEB_SPEED,DRAIN_SPEED,TOTEM_SPEED -> speed.multiplier();
				case ANCHOR_DELAY -> MirageConfig.anchorDelay;
				case CRYSTAL_DELAY -> MirageConfig.crystalDelay;
				case CRYSTAL_MARGIN -> MirageConfig.crystalMargin;
				case WEB_DELAY -> MirageConfig.webCooldown;
				case DRAIN_DELAY -> MirageConfig.drainCooldown;
				case XBOW_DELAY -> MirageConfig.xbowDelay;
				case CART_LEAD -> MirageConfig.cartLead;
				case BLOCK_REACH -> MirageConfig.blockExtra;
				case HB_DISTANCE -> MirageConfig.hbDistance;
				case HB_HEIGHT -> MirageConfig.hbHeight;
				case REACH -> MirageConfig.reachExtra;
				case HITBOX -> MirageConfig.hitboxExtra;
				case TAP_TICKS -> MirageConfig.tapTicks;
				case TRIGGER_RANGE -> MirageConfig.triggerRange;
				case VELH -> MirageConfig.velHorizontal;
				case VELV -> MirageConfig.velVertical;
				case AIM_STRENGTH -> MirageConfig.aimStrength;
				case AIM_FOV -> MirageConfig.aimFov;
				case FLY_SPEED -> MirageConfig.freecamTenths;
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
				case ANCHOR_SPEED,CRYSTAL_SPEED,CART_SPEED,XBOW_SPEED,WEB_SPEED,DRAIN_SPEED,TOTEM_SPEED -> speed.set(v);
				case ANCHOR_DELAY -> MirageConfig.anchorDelay = (int)Math.round(v);
				case CRYSTAL_DELAY -> MirageConfig.crystalDelay = (int)Math.round(v);
				case CRYSTAL_MARGIN -> MirageConfig.crystalMargin = (int)Math.round(v);
				case WEB_DELAY -> MirageConfig.webCooldown = (int)Math.round(v);
				case DRAIN_DELAY -> MirageConfig.drainCooldown = (int)Math.round(v);
				case XBOW_DELAY -> MirageConfig.xbowDelay = (int)Math.round(v);
				case CART_LEAD -> MirageConfig.cartLead = (int)Math.round(v);
				case BLOCK_REACH -> MirageConfig.blockExtra = Math.round(v*1000)/1000d;
				case HB_DISTANCE -> MirageConfig.hbDistance = Math.round(v*1000)/1000d;
				case HB_HEIGHT -> MirageConfig.hbHeight = MirageConfig.clampD(v,min,max);
				case REACH -> MirageConfig.reachExtra = MirageConfig.clampD(v, min, max);
				case HITBOX -> MirageConfig.hitboxExtra = MirageConfig.clampD(v, min, max);
				case TAP_TICKS -> MirageConfig.tapTicks = (int)Math.round(v);
				case TRIGGER_RANGE -> MirageConfig.triggerRange = (int)Math.round(v);
				case VELH -> MirageConfig.velHorizontal = MirageConfig.clampI((int) Math.round(v), (int) min, (int) max);
				case VELV -> MirageConfig.velVertical = MirageConfig.clampI((int) Math.round(v), (int) min, (int) max);
				case AIM_STRENGTH -> MirageConfig.aimStrength = MirageConfig.clampD(v, min, max);
				case AIM_FOV -> MirageConfig.aimFov = MirageConfig.clampD(v, min, max);
				case FLY_SPEED -> MirageConfig.freecamTenths=(int)Math.round(v);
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
				case ANCHOR_SPEED,CRYSTAL_SPEED,CART_SPEED,XBOW_SPEED,WEB_SPEED,DRAIN_SPEED,TOTEM_SPEED -> String.format(java.util.Locale.ROOT,"%.2fx",speed.multiplier());
				case ANCHOR_DELAY -> MirageConfig.anchorDelay + " ticks";
				case CRYSTAL_DELAY -> MirageConfig.crystalDelay + " ticks";
				case CRYSTAL_MARGIN -> MirageConfig.crystalMargin + " HP";
				case WEB_DELAY -> MirageConfig.webCooldown + " ticks";
				case DRAIN_DELAY -> MirageConfig.drainCooldown + " ticks";
				case XBOW_DELAY -> MirageConfig.xbowDelay + " ticks";
				case CART_LEAD -> MirageConfig.cartLead + " ticks";
				case REACH, BLOCK_REACH -> String.format(Locale.ROOT, "%.3f", (this==REACH?3.0:4.5)+get());
				case HB_DISTANCE -> get()==0?"Off":String.format(Locale.ROOT,"%.2f",get());
				case HITBOX, HB_HEIGHT -> String.format(Locale.ROOT, "%.1f%%",100+get()*(this==HITBOX?200/.6:200/1.8));
				case TAP_TICKS -> MirageConfig.tapTicks + (MirageConfig.tapTicks==1?" tick":" ticks");
				case TRIGGER_RANGE -> MirageConfig.triggerRange==0?"Off":MirageConfig.triggerRange/10.0+" blocks";
				case VELH -> MirageConfig.velHorizontal + "%";
				case VELV -> MirageConfig.velVertical + "%";
				case AIM_STRENGTH -> Math.round(MirageConfig.aimStrength * 100) + "%";
				case AIM_FOV -> String.format(Locale.ROOT, "%.0f°", MirageConfig.aimFov);
				case FLY_SPEED -> com.corne.mirage.feature.Freecam.speedLabel();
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
