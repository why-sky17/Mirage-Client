package com.corne.mirage.gui;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Texture the leather only. Keep the pack's own page edges, feather and ink. */
final class BookCover {
    static final String PLAIN="leather";
    private static final List<String> FIRST=List.of(PLAIN,"stone","diorite","end_stone","purpur_block",
        "prismarine","dark_prismarine","deepslate","amethyst_block","quartz_block_side","obsidian",
        "copper_block","oxidized_copper","oak_planks","cherry_planks","crimson_planks","blackstone","moss_block");
    private static final Map<String,int[]> cache=new LinkedHashMap<>(64,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,int[]> e){return size()>96;}
    };
    private static Object resources;
    private static int[] book;
    private static List<String> choices;
    private static void refresh(){
        var manager=Minecraft.getInstance().getResourceManager();
        if(resources==manager)return;
        resources=manager;
        cache.clear();
        choices=null;
        book=read("item/writable_book");
    }
    static List<String> choices(){
        refresh();
        if(choices==null){
            var names=new LinkedHashSet<>(FIRST);
            Minecraft.getInstance().getResourceManager().listResources("textures/block",
                id->id.getNamespace().equals("minecraft") && id.getPath().endsWith(".png"))
                .keySet().stream().map(id->id.getPath().substring(15,id.getPath().length()-4))
                .filter(key->key.matches("[a-z0-9_]+")).sorted().forEach(names::add);
            choices=List.copyOf(names);
        }
        return choices;
    }
    static String label(String key){
        return Character.toUpperCase(key.charAt(0))+key.substring(1).replace('_',' ');
    }
    private static int[] read(String key){
        var id=Identifier.withDefaultNamespace("textures/"+key+".png");
        try(var in=Minecraft.getInstance().getResourceManager().open(id);var image=NativeImage.read(in)){
            int[] pixels=new int[256];
            int h=Math.min(image.getWidth(),image.getHeight());
            for(int i=0;i<256;i++)pixels[i]=image.getPixel((i%16)*image.getWidth()/16,(i/16)*h/16);
            return pixels;
        }catch(java.io.IOException | RuntimeException missing){return new int[0];}
    }
    private static int[] create(String key){
        if(book.length==0 || !key.matches("[a-z0-9_]{1,96}"))return new int[0];
        int[] material=read("block/"+key);
        if(material.length==0)return material;
        int[] result=book.clone();
        for(int i=0;i<256;i++){
            int ink=book[i],r=ink>>16&255,g=ink>>8&255,b=ink&255;
            if((ink>>>24)<128 || r<36 || r<g+22 || g<b)continue;
            int x=i%16,y=i/16;
            // Rotate the tile into the plane of the cover. The spine is in shadow.
            int tile=material[((y*2-x+16)&15)*16+((x+2*y)&15)];
            if((tile>>>24)<96)tile=ink;
            float light=r<85?.34f:r<100?.72f:r<114?.91f:1.16f;
            result[i]=shade(tile,light);
        }
        return result;
    }
    static int shade(int rgb,float light){
        return 0xff000000 | Math.min(255,(int)((rgb>>16&255)*light))<<16
            | Math.min(255,(int)((rgb>>8&255)*light))<<8 | Math.min(255,(int)((rgb&255)*light));
    }
    static void draw(GuiGraphicsExtractor g,String key,int x,int y){
        refresh();
        int[] pixels=key.equals(PLAIN)?null:cache.computeIfAbsent(key,BookCover::create);
        if(pixels==null || pixels.length==0){
            g.item(new ItemStack(Items.WRITABLE_BOOK),x,y);
            return;
        }
        for(int i=0;i<256;){
            int end=i+1;
            while(end%16!=0 && pixels[end]==pixels[i])end++;
            if((pixels[i]>>>24)>0)g.fill(x+i%16,y+i/16,x+i%16+end-i,y+i/16+1,pixels[i]);
            i=end;
        }
    }
    static void banner(GuiGraphicsExtractor g,int x,int y,int w,int h,int rgb,String pattern){
        if(pattern.equals("Plain"))return;
        int span=Math.min(w,160);
        for(int i=0;i<span;i+=4){
            float strength=1f-i/(float)span;
            int c=((int)(62*strength)<<24)|(rgb&0xffffff);
            g.fill(x+i,y,x+Math.min(i+4,span),y+h,c);
            int rise=switch(pattern){
                case "Peaks" -> 3+Math.abs((i+12)%44-22)*2/3;
                case "Bricks" -> 4+((i/12)%2)*4;
                default -> 2+Math.abs(i%32-16)/2;
            };
            g.fill(x+i,y+h-rise,x+Math.min(i+4,span),y+h,((int)(42*strength)<<24)|(rgb&0xffffff));
        }
    }
}
