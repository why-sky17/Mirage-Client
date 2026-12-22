package com.corne.mirage;

import com.corne.mirage.module.Modules;
import java.io.*;
import java.util.Properties;
import java.nio.file.*;
import java.util.List;

/** Named switch sets. Appearance metadata belongs to the card only. */
public final class Profiles {
	private Profiles() {}
	private static Path path(String name) throws IOException {
		if (!name.matches("[a-zA-Z0-9_-][a-zA-Z0-9 _-]{0,31}")) throw new IOException("Use letters, numbers, spaces, _ or -");
		return MirageConfig.profiles().resolve("preset-" + name + ".properties");
	}
	public static List<String> names() throws IOException {
		Path root = MirageConfig.profiles();
		if (!Files.isDirectory(root)) return List.of();
		try (var files = Files.list(root)) {
			return files.filter(f -> Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS))
				.map(f -> f.getFileName().toString()).filter(n -> n.startsWith("preset-") && n.endsWith(".properties"))
				.map(n -> n.substring(7,n.length()-11)).sorted(String.CASE_INSENSITIVE_ORDER).toList();
		}
	}
	public static void save(String name, boolean replace) throws IOException {
		var dest = path(name);
		var p = replace && Files.exists(dest) ? draft(name) : new Properties();
		p.putIfAbsent("theme.anarchy",Boolean.toString(MirageConfig.anarchy));
		p.putIfAbsent("themeColor",String.format("%06X",MirageConfig.themeColor & 0xffffff));
		for(var module:Modules.ALL) if(module!=Modules.THEME)
			p.setProperty("module."+module.id,Boolean.toString(Practice.saved(module)));
		write(dest,p,replace);
	}
	// Older local and shared files may contain a full client snapshot.
	private static Properties preset(Properties source) throws IOException {
		if(!source.containsKey("module.chams"))throw new IOException("Invalid Mirage config");
		var p=new Properties();
		for(String key:List.of("profile.icon","profile.cover","profile.banner","theme.anarchy","themeColor"))
			if(source.containsKey(key))p.setProperty(key,source.getProperty(key));
		for(var module:Modules.ALL) if(module!=Modules.THEME){
			String key="module."+module.id;
			p.setProperty(key,Boolean.toString(Boolean.parseBoolean(source.getProperty(key,"false").trim())));
		}
		return p;
	}
	private static final int LIMIT=65536;
	private static Properties read(Path file) throws IOException {
		if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>LIMIT)
			throw new IOException("Missing or oversized config");
		var p=new Properties();
		try(var r=Files.newBufferedReader(file)){p.load(r);}
		return p;
	}
	private static void write(Path file,Properties p,boolean replace) throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp=Files.createTempFile(file.getParent(),"share-", ".tmp");
		try {
			try(var w=Files.newBufferedWriter(tmp)){p.store(w,null);}
			if(Files.size(tmp)>LIMIT)throw new IOException("Config too large");
			if(replace)Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);
			else Files.move(tmp,file);
		} finally {Files.deleteIfExists(tmp);}
	}
	public static Properties draft(String name) throws IOException {return preset(read(path(name)));}
	public static void edit(String original,String name,Properties settings) throws IOException {
		var source=path(original);
		var dest=path(name);
		if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))throw new IOException("Missing config");
		settings=preset(settings);
		if(name.equals(original)){write(source,settings,true);return;}
		if(names().stream().anyMatch(name::equalsIgnoreCase))throw new IOException("Name taken");
		write(dest,settings,false);
		Files.delete(source);
	}
	public static int icon(String name) throws IOException {
		return icon(read(path(name)));
	}
	public static int icon(Properties p) {
		try{return Math.floorMod(Integer.parseInt(p.getProperty("profile.icon","0")),6);}
		catch(NumberFormatException ignored){return 0;}
	}
	public static void cycleIcon(String name) throws IOException {
		var file=path(name);
		var p=draft(name);
		p.setProperty("profile.icon",Integer.toString((icon(p)+1)%6));
		write(file,p,true);
	}
	public static Path exportFile(String name,Path folder) throws IOException {
		var p=draft(name);
		p.setProperty("profile.name",name);
		p.setProperty("profile.format","Mirage-1");
		Path file=folder.resolve(name+".mirage");
		for(int i=2;Files.exists(file,LinkOption.NOFOLLOW_LINKS);i++)
			file=folder.resolve(name+" ("+i+").mirage");
		write(file,p,false);
		return file;
	}
	public static String importFile(Path file) throws IOException {
		if(!file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mirage"))
			throw new IOException("Choose a .mirage file");
		Properties p;
		try{p=read(file);}catch(IllegalArgumentException ex){throw new IOException("Invalid config file");}
		if(!"Mirage-1".equals(p.getProperty("profile.format")) || !p.containsKey("module.chams"))
			throw new IOException("Invalid Mirage config");
		String base=p.getProperty("profile.name","Imported").strip();
		path(base);
		String name=base;
		var used=new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
		used.addAll(names());
		for(int i=2;used.contains(name);i++){
			String suffix=" "+i;
			name=base.substring(0,Math.min(base.length(),32-suffix.length()))+suffix;
		}
		write(path(name),preset(p),false);
		return name;
	}
	public static void load(String name) throws IOException {
		if (Practice.activePreset()) throw new IOException("Leave the practice preset first");
		var p=draft(name);
		for(var module:Modules.ALL) if(module!=Modules.THEME)
			module.enabled=Boolean.parseBoolean(p.getProperty("module."+module.id));
		Modules.enforceSafe();
		String error = MirageConfig.save();
		if(error!=null)throw new IOException(error);
	}
	public static String describe(String name) throws IOException {
		var file=path(name);
		var p=draft(name);
		long count=p.stringPropertyNames().stream().filter(k->k.startsWith("module.") && Boolean.parseBoolean(p.getProperty(k))).count();
		var date=Files.getLastModifiedTime(file).toInstant().atZone(java.time.ZoneId.systemDefault());
		return count+" active / "+(Boolean.parseBoolean(p.getProperty("theme.anarchy"))?"Anarchy":"Minecraft")
				+" / "+date.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM HH:mm",java.util.Locale.ENGLISH));
	}
	public static void delete(String name) throws IOException { Files.delete(path(name)); }
}
