package com.corne.mirage;

import java.io.*;
import java.util.*;
import java.nio.file.*;

/** Coordinates are fractions of the remaining space so edge anchors survive GUI resizing. */
public final class Layout {
	private Layout(){}
	public static boolean snap=true;
	public static final String[] HUD={"Watermark","Active modules","Shield bar","Armor alerts"};
	public static final String LOGO="Logo",LISTS="Columns";
	private static final Map<String,Float> values=new HashMap<>();
	public record Box(int x,int y,int w,int h){
		public boolean intersects(int a,int b,int c,int d){
			return x<Math.max(a,c) && x+w>Math.min(a,c) && y<Math.max(b,d) && y+h>Math.min(b,d);
		}
		public boolean hit(double a,double b){return a>=x && a<x+w && b>=y && b<y+h;}
	}
	public static void reset(){values.clear();snap=true;}
	static void load(Path path, Properties legacy) throws IOException {
		Properties p=legacy;
		if(Files.exists(path)){
			p=new Properties();
			try(var reader=Files.newBufferedReader(path)){p.load(reader);}
		}
		load(p);
		if(p==legacy && p.stringPropertyNames().stream().anyMatch(k->k.startsWith("layout.")))save(path);
	}
	static void save(Path path) throws IOException {
		var buffer=new StringWriter();
		write(buffer);
		String text=buffer.toString();
		if(Files.exists(path) && Files.readString(path).equals(text))return;
		Path tmp=Files.createTempFile(path.getParent(),"layout-", ".tmp");
		try {
			Files.writeString(tmp,text);
			Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);
		} finally {Files.deleteIfExists(tmp);}
	}
	public static void load(Properties p){
		reset();
		snap=Boolean.parseBoolean(p.getProperty("layout.snap","true"));
		for(String key:p.stringPropertyNames())if(key.startsWith("layout.") && !key.equals("layout.snap")){
			try{
				float value=Float.parseFloat(p.getProperty(key));
				if(Float.isFinite(value))values.put(key.substring(7),value);
			}catch(NumberFormatException ignored){}
		}
	}
	public static void write(Writer w)throws IOException{
		w.write("layout.snap="+snap+"\n");
		for(var e:new TreeMap<>(values).entrySet())w.write("layout."+e.getKey()+"="+e.getValue()+"\n");
	}
	private static String key(String id){
		return (MirageConfig.anarchy?"anarchy.":"minecraft.")+id.replace(' ','_');
	}
	public static float scale(String id){return Math.clamp(values.getOrDefault(key(id)+".scale",1f),.5f,2f);}
	public static void resetSize(String id){values.remove(key(id)+".scale");}
	public static void zoom(String id,double direction){
		values.put(key(id)+".scale",Math.clamp(Math.round(scale(id)*10+Math.signum(direction))/10f,.5f,2f));
	}
	public static int align(int n,int span){
		if(span<=0)return 0;
		if(snap)for(int stop:new int[]{0,span,8,span-8,span/2})
			if(Math.abs(stop-n)<=2)return Math.clamp(stop,0,span);
		return Math.clamp(n,0,span);
	}
	public static void move(String id,int x,int y,int spaceX,int spaceY){
		place(id,align(x,spaceX),align(y,spaceY),spaceX,spaceY);
	}
	public static void place(String id,int x,int y,int spaceX,int spaceY){
		values.put(key(id)+".x",Math.clamp(x,0,Math.max(0,spaceX))/(float)Math.max(1,spaceX));
		values.put(key(id)+".y",Math.clamp(y,0,Math.max(0,spaceY))/(float)Math.max(1,spaceY));
	}
	private static int pos(String k,int span,int fallback){
		if(span<=0)return 0;
		return Math.clamp(values.containsKey(k)?Math.round(span*values.get(k)):fallback,0,span);
	}
	public static Box box(String id,int sw,int sh,int w,int h,int dx,int dy){
		return new Box(pos(key(id)+".x",sw-w,dx),pos(key(id)+".y",sh-h,dy),w,h);
	}
}
