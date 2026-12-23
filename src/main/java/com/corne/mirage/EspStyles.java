package com.corne.mirage;

import java.io.IOException;
import java.io.Writer;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/** Registry IDs are scoped by the library. Null overrides follow its live defaults. */
public final class EspStyles {
    public record Style(Boolean outline, Boolean lines, Integer rgb) {
        public int color(){return rgb==null?MirageConfig.espColor:0xff000000|rgb;}
    }
    public static final Style DEFAULT=new Style(null,null,null);
    private final Map<String,Style> types=new TreeMap<>();
    private final String prefix;
    public boolean outline,lines;

    EspStyles(String prefix){this.prefix=prefix;}
    public Style get(String id){return types.getOrDefault(id,DEFAULT);}
    public void put(String id,Style style){
        if(DEFAULT.equals(style))types.remove(id);
        else types.put(id,style);
    }
    public boolean outlined(Style style){return style.outline==null?outline:style.outline;}
    public boolean traced(Style style){return style.lines==null?lines:style.lines;}

    void reset(){types.clear();outline=lines=false;}
    void read(Properties p){
        reset();
        outline=Boolean.parseBoolean(p.getProperty(prefix+"Outline"));
        lines=Boolean.parseBoolean(p.getProperty(prefix+"Lines"));
        String start=prefix+"Esp.";
        for(String key:p.stringPropertyNames()){
            if(!key.startsWith(start))continue;
            String id=key.substring(start.length());
            String[] parts=p.getProperty(key).split(",",-1);
            if(!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || parts.length!=3)continue;
            Integer rgb=parts[2].matches("[a-fA-F0-9]{6}")?Integer.valueOf(parts[2],16):null;
            put(id,new Style(flag(parts[0]),flag(parts[1]),rgb));
        }
    }
    private static Boolean flag(String value){
        return switch(value){case "true"->Boolean.TRUE;case "false"->Boolean.FALSE;default->null;};
    }
    void write(Writer out)throws IOException{
        out.write(prefix+"Outline="+outline+"\n"+prefix+"Lines="+lines+"\n");
        for(var entry:types.entrySet()){
            Style s=entry.getValue();
            String rgb=s.rgb==null?"":String.format("%06X",s.rgb&0xffffff);
            out.write(prefix+"Esp."+entry.getKey().replace(":","\\:")+"="+
                (s.outline==null?"":s.outline)+","+(s.lines==null?"":s.lines)+","+rgb+"\n");
        }
    }
}
