import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;

public final class SafeCheck {
	public static void main(String[] args) throws Exception {
		Path config = Path.of(args[0], "safe-test.properties");
		Files.writeString(config, "module.reach=true\n");
		assert MirageConfig.load(config) == null;
		assert !Modules.SAFE.enabled && Modules.REACH.enabled;
		assert MirageConfig.axeHoldMs == 100 && MirageConfig.maceHoldMs == 100;
		assert MirageConfig.holdMs(-1) == 0 && MirageConfig.holdMs(800) == 500;
		for (int ms=0; ms<=500; ms+=5) assert MirageConfig.holdMs(ms)==ms;
		assert MirageConfig.holdMs(12)==10 && MirageConfig.holdMs(13)==15;
		MirageConfig.axeHoldMs = 0;
		MirageConfig.maceHoldMs = 350;
		var blocked = Set.of("reach", "hitbox", "velocity", "pingspoof", "triggerbot");
		for (var m : Modules.ALL) if (m != Modules.SAFE) m.enabled = true;
		assert Modules.toggle(Modules.SAFE);
		for (var m : Modules.ALL) {
			assert Modules.locked(m) == blocked.contains(m.id) : m.id;
			assert m.enabled != Modules.locked(m) : m.id;
			if (Modules.locked(m)) assert !Modules.toggle(m) && !m.enabled;
		}
		Modules.REACH.enabled = true; // Contradictory config from a manual edit.
		Modules.REACH.key = 72;
		Modules.TRIGGERBOT.enabled = true;
		Modules.TRIGGERBOT.key = 75;
		assert MirageConfig.save() == null;
		assert MirageConfig.load(config) == null;
		assert MirageConfig.axeHoldMs == 0 && MirageConfig.maceHoldMs == 350;
		assert Modules.SAFE.enabled && !Modules.REACH.enabled && Modules.REACH.key == 72;
		assert !Modules.TRIGGERBOT.enabled && Modules.TRIGGERBOT.key == 75;
		for (var m : Modules.ALL) {
			if (m == Modules.SAFE || blocked.contains(m.id)) continue;
			if (m == Modules.HP_POT || m == Modules.BUFF_POT) {
				assert !m.enabled && !Modules.toggle(m) && !m.enabled : m.id;
				continue;
			}
			assert m.enabled && Modules.toggle(m) && !m.enabled : m.id;
			assert Modules.toggle(m) && m.enabled : m.id;
		}
		assert Modules.toggle(Modules.SAFE) && !Modules.REACH.enabled;
		assert !Modules.TRIGGERBOT.enabled && Modules.toggle(Modules.TRIGGERBOT);
		assert Modules.toggle(Modules.REACH) && Modules.REACH.enabled;
		Modules.toggle(Modules.SAFE);
		Modules.disableAll();
		for (var m : Modules.ALL) assert m.enabled == (m == Modules.SAFE);
		System.out.println("SAFE checks passed");
	}
}
