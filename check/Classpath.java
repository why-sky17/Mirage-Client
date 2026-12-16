import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Prints a classpath of the client jar and its libraries from the launcher's version json (for the headless mixin check). */
public final class Classpath {
	public static void main(String[] args) throws Exception {
		Path meta = Path.of(System.getenv("APPDATA"), "ModrinthApp", "meta");
		String v = args.length > 0 ? args[0] : "26.3-0.19.5";
		String base = "versions/" + v + "/" + v;
		String json = Files.readString(meta.resolve(base + ".json"));
		List<String> cp = new ArrayList<>(List.of(meta.resolve(base + ".jar").toString()));
		Matcher m = Pattern.compile("\"name\"\\s*:\\s*\"([^\":]+):([^\":]+):([^\":]+)(?::([^\":]+))?\"").matcher(json);
		while (m.find()) {
			String classifier = m.group(4) == null ? "" : "-" + m.group(4);
			Path jar = meta.resolve("libraries").resolve(m.group(1).replace('.', '/')).resolve(m.group(2))
					.resolve(m.group(3)).resolve(m.group(2) + "-" + m.group(3) + classifier + ".jar");
			if (Files.exists(jar) && !cp.contains(jar.toString())) {
				cp.add(jar.toString());
			}
		}
		System.out.print(String.join(";", cp));
	}
}
