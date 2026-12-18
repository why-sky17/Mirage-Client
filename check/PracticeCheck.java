package com.corne.mirage;

import com.corne.mirage.module.Modules;

public class PracticeCheck {
    public static void main(String[] args) {
        Modules.disableAll();
        Modules.ESP.enabled = true;
        for (String id : "chams fullbright aimassist wtap trial velocity reach shieldbreaker breachswap autoeat autoreconnect autototem antiinvis logout nohurtcam hiteffects killeffects structures seedray".split(" ")) {
            Practice.apply(id+"/1");
            assert Modules.byId(id).enabled : id;
            assert Modules.ALL.stream().filter(m -> m.enabled).count()==1;
            assert Practice.saved(Modules.ESP) && !Practice.saved(Modules.byId(id));
        }
        for (var module : Modules.ALL) {
            if (module == Modules.SAFE || module == Modules.THEME || module == Modules.AUTO_LOG) continue;
            Practice.apply(module.id+"/100");
            assert module.enabled : module.id;
            assert Modules.ALL.stream().filter(m -> m.enabled).count()==1;
        }
        assert com.corne.mirage.feature.AutoLog.probe();
        assert com.corne.mirage.feature.AutoReconnect.probe();
        Practice.apply("autolog/2");
        assert Modules.AUTO_LOG.enabled && Modules.AUTO_RECONNECT.enabled;
        assert Modules.ALL.stream().filter(m -> m.enabled).count()==2;
        assert !Practice.saved(Modules.AUTO_RECONNECT);
        Practice.apply("spar/2");
        assert Modules.ALL.stream().noneMatch(m -> m.enabled);
        Practice.apply("");
        assert Modules.ESP.enabled;
        Modules.SAFE.enabled=true;
        Practice.apply("reach/3");
        assert !Modules.REACH.enabled && Modules.SAFE.enabled;
        Practice.apply("breachswap/3");
        assert !Modules.BREACH_SWAP.enabled && Modules.SAFE.enabled;
        Practice.apply("fullbright/4");
        Practice.emergency();
        Modules.disableAll();
        Practice.apply("fullbright/4");
        Practice.apply("");
        assert !Modules.ESP.enabled && !Modules.FULLBRIGHT.enabled;
        System.out.println("Practice preset checks passed");
    }
}
