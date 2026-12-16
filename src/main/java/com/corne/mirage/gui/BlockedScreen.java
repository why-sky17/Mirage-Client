package com.corne.mirage.gui;

import com.corne.mirage.Mirage;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Shown instead of connecting, when the user tries to join a hardcoded-blacklisted server (see
 * {@code ConnectScreenMixin}). It states plainly that this cheat client is installed and that is why the join was
 * refused — the "give me a screen that im using the mod" the user asked for. There is no override here by design.
 */
public final class BlockedScreen extends Screen {

	private final Screen parent;
	private final String host;

	public BlockedScreen(Screen parent, String host) {
		super(Component.literal("Connection blocked"));
		this.parent = parent;
		this.host = host == null ? "that server" : host;
	}

	@Override
	protected void init() {
		addRenderableWidget(Button.builder(Component.literal("Back"), b -> this.minecraft.gui.setScreen(parent))
				.bounds(this.width / 2 - 100, this.height / 2 + 40, 200, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		int cx = this.width / 2, cy = this.height / 2;
		g.centeredText(this.font, Component.literal("⛔ Connection blocked").withStyle(ChatFormatting.RED, ChatFormatting.BOLD), cx, cy - 56, 0xFFFFFFFF);
		g.centeredText(this.font, Component.literal("Mirage (cheat client) is installed on this instance.").withStyle(ChatFormatting.WHITE), cx, cy - 34, 0xFFFFFFFF);
		g.centeredText(this.font, Component.literal(host + " is a hardcoded PvP/anarchy server and cannot be joined").withStyle(ChatFormatting.GRAY), cx, cy - 18, 0xFFFFFFFF);
		g.centeredText(this.font, Component.literal("from this client. This block cannot be turned off.").withStyle(ChatFormatting.GRAY), cx, cy - 6, 0xFFFFFFFF);
		g.centeredText(this.font, Component.literal("Use your normal instance to play there.").withStyle(ChatFormatting.DARK_GRAY), cx, cy + 14, 0xFFFFFFFF);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractBackground(g, mouseX, mouseY, delta);
		int cx = this.width / 2, cy = this.height / 2;
		g.fill(cx - 170, cy - 70, cx + 170, cy + 70, 0xF0101014);
		g.outline(cx - 170, cy - 70, 340, 140, 0xFFD03030);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
