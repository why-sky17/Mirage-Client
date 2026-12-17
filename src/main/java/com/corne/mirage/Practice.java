package com.corne.mirage;

import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** A temporary preset for the local Ring server. Never accept arbitrary module ids. */
final class Practice {
    private static final Set<String> DRILLS = Set.of("chams","fullbright","trial","seedray","structures",
        "aimassist","velocity","wtap","reach","shieldbreaker","breachswap","autoeat","autolog","autoreconnect","autototem","antiinvis","logout",
        "nohurtcam","hiteffects","killeffects","dummy","spar");
    private static final Map<Module,Boolean> previous = new HashMap<>();
    private static String last = "";

    static void tick(Minecraft mc) {
        String state = "", mine = "";
        var listener = mc.getConnection();
        if (listener != null && mc.level != null && mc.player != null
                && listener.getConnection().getRemoteAddress() instanceof InetSocketAddress address
                && address.getPort() == 25576 && address.getAddress() != null && address.getAddress().isLoopbackAddress()) {
            var team = mc.level.getScoreboard().getPlayerTeam("ring_auto");
            if (team != null) {
                state = team.getPlayerPrefix().getString();
                String suffix = team.getPlayerSuffix().getString();
                if (suffix.startsWith("mine/")) mine = suffix;
            }
        }
        com.corne.mirage.scanner.SkybaseClient.practiceMine(mine);
        // Keep the temporary retry permission until the disconnect screen is dismissed or the retry starts.
        if (state.isEmpty() && last.startsWith("autoreconnect/")
                && com.corne.mirage.feature.AutoReconnect.awaitingRetry()) return;
        apply(state);
    }

    static void apply(String state) {
        if (state.equals(last)) return;
        last = state;
        String id = state.split("/",2)[0];
        if (!DRILLS.contains(id)) {
            previous.forEach((m,on) -> m.enabled = on);
            previous.clear();
            Modules.enforceSafe();
            return;
        }
        for (Module m : Modules.ALL) {
            if (m == Modules.SAFE || m == Modules.THEME) continue;
            previous.putIfAbsent(m,m.enabled);
            boolean paired = id.equals("autolog") && m == Modules.AUTO_RECONNECT;
            m.enabled = (m.id.equals(id) || paired) && !Modules.locked(m);
        }
    }

    static boolean saved(Module m) {
        return !Modules.locked(m) && previous.getOrDefault(m,m.enabled);
    }

    static void emergency() {
        previous.clear();
    }
}
