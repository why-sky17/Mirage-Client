package com.corne.mirage.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/** Keep the menu instance, including its selected module and scroll position. */
final class MenuChat extends ChatScreen {
    private final Screen menu;
    private boolean opening=true;

    MenuChat(Screen menu) {
        super("",false);
        this.menu=menu;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta) {
        // Keep the live menu under vanilla chat. Only chat owns input and hover while typing.
        if(menu.width!=width || menu.height!=height)menu.resize(width,height);
        menu.extractRenderState(g,-10000,-10000,delta);
        g.nextStratum();
        super.extractRenderState(g,mouseX,mouseY,delta);
    }

    @Override public boolean charTyped(CharacterEvent event) {
        // The character for the opening hotkey can arrive after the screen change.
        return opening || super.charTyped(event);
    }

    @Override public void tick() {
        opening=false;
        super.tick();
    }

    @Override public boolean keyPressed(KeyEvent event) {
        opening=false;
        boolean handled=super.keyPressed(event);
        // Vanilla closes directly on send. Leave other screens (links, disconnects) alone.
        if(minecraft.gui.screen()==null && minecraft.level!=null && minecraft.player!=null)
            minecraft.gui.setScreen(menu);
        return handled;
    }
}
