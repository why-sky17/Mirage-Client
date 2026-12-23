package com.corne.mirage.gui;

import static com.corne.mirage.gui.ClickGuiScreen.*;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.Profiles;
import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/** Null module is the local profile library. Registry pages share filtering and pagination. */
final class LibraryScreen extends Screen {
	private final Screen parent;
	private final Module module;
	private final Set<String> selected;
	private record Entry(String id,String label,String group,Item icon){}
	private record Action(int x,int y,int w,int h,String id){
		boolean hit(double a,double b){return a>=x && b>=y && a<x+w && b<y+h;}
	}
	private final List<Entry> all=new ArrayList<>();
	private final Map<String,Entry> entries=new HashMap<>();
	private final List<Action> actions=new ArrayList<>();
	private final Map<String,Item> groups=new LinkedHashMap<>();
	private List<Entry> shown=List.of();
	private EditBox search;
	private String notice="",pending="",group="All",loaded="";
	private final Map<String,Properties> previews=new HashMap<>();
	void edited(String old,String next){
		if(loaded.equals(old))loaded="";
		search.setValue("");
		notice="Saved "+next;
	}
	private Path folder;
	private String exporting;
	private List<Path> files=List.of();
	private int x,y,rows,page,w,h,step;
	private final int TOP;
    private final com.corne.mirage.EspStyles styles;
	LibraryScreen(Screen parent,Module module){
		super(Component.literal(module==null?"Saved Configs":module.name));
		this.parent=parent;this.module=module;TOP=module==Modules.BLOCK_ESP?93:72;
        styles=module==Modules.BLOCK_ESP?MirageConfig.blockEsp:MirageConfig.entityEsp;
		selected=module==null?Set.of():module==Modules.BLOCK_ESP?MirageConfig.blocks:MirageConfig.entities;
	}
	@Override protected void init(){
		w=Math.min(module==null?390:368,width-10);step=module==null?41:20;
		rows=Math.clamp((height-TOP-49)/step,1,module==null?6:11);
		if(module==null)try{rows=Math.min(rows,Math.max(2,Profiles.names().size()));}catch(IOException ignored){}
		h=TOP+rows*step+41;x=(width-w)/2;y=(height-h)/2;
		String old=search==null?"":search.getValue();
		search=new EditBox(font,x+14,y+30,w-94,12,Component.literal("Search"));
		search.setMaxLength(module==null?32:100);search.setBordered(false);
		formatField(search);
		search.setHint(ui(module==null?"Config name":"Search names or IDs"));
		search.setValue(old);
		search.setResponder(q->{page=0;pending=notice="";filter();});
		addRenderableWidget(search);search.visible=folder==null;if(folder==null)setInitialFocus(search);
		reload();
	}
	private void reload(){
		all.clear();groups.clear();entries.clear();
		try{
			if(module==null){
				previews.clear();
				for(String n:Profiles.names()){
					previews.put(n,Profiles.draft(n));
					all.add(new Entry(n,Profiles.describe(n),"",Items.WRITABLE_BOOK));
				}
			}else{
				groups.put("All",Items.COMPASS);groups.put("Selected",Items.NETHER_STAR);
				boolean block=module==Modules.BLOCK_ESP;
				if(block){
					groups.put("Ores",Items.DIAMOND_ORE);groups.put("Storage",Items.CHEST);
					groups.put("Redstone",Items.REDSTONE);groups.put("Nature",Items.OAK_SAPLING);
					groups.put("Building",Items.BRICKS);groups.put("Tools",Items.CRAFTING_TABLE);
				}else{
					groups.put("Hostile",Items.ZOMBIE_HEAD);groups.put("Animals",Items.WHEAT);
					groups.put("Players",Items.PLAYER_HEAD);groups.put("Displays",Items.ITEM_FRAME);
					groups.put("Vehicles",Items.MINECART);groups.put("Projectiles",Items.ARROW);
				}
				groups.put("Other",Items.ENDER_EYE);
				for(var key:block?BuiltInRegistries.BLOCK.keySet():BuiltInRegistries.ENTITY_TYPE.keySet()){
					String id=key.toString(),path=key.getPath();
					String cat=block?blockGroup(path):entityGroup(key);
					var icon=block?BuiltInRegistries.BLOCK.getValue(key).asItem():BuiltInRegistries.ITEM.getValue(key);
					if(!block && icon==Items.AIR)icon=BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(key.getNamespace(),path+"_spawn_egg"));
					if(icon==Items.AIR)icon=groups.get(cat);
					String name=Arrays.stream(path.split("_")).filter(part->!part.isEmpty())
						.map(part->Character.toUpperCase(part.charAt(0))+part.substring(1)).collect(java.util.stream.Collectors.joining(" "));
					if(!key.getNamespace().equals("minecraft"))name+="  /  "+key.getNamespace();
					all.add(new Entry(id,name,cat,icon));
				}
				all.sort(Comparator.comparing(Entry::label));
				for(var entry:all)entries.put(entry.id,entry);
			}
		}catch(IOException ex){notice="Could not read configs";}
		if(module==null){
			rows=Math.min(Math.max(2,all.size()),Math.clamp((height-TOP-49)/step,1,6));
			h=TOP+rows*step+41;
			y=(height-h)/2;
			search.setY(y+30);
		}
		filter();
	}
	private static String blockGroup(String id){
		if(id.endsWith("_ore") || id.equals("ancient_debris") || id.contains("raw_"))return "Ores";
		if(id.matches(".*(chest|barrel|shulker_box|vault|hopper|dispenser|dropper|pot)$"))return "Storage";
		if(id.matches(".*(redstone|piston|lever|button|pressure_plate|repeater|comparator|observer|sensor|rail|tripwire|target|tnt).*"))return "Redstone";
		if(id.matches(".*(table|anvil|furnace|smoker|loom|grindstone|stand|stonecutter|beacon|spawner|crafter|enchanting_table)$"))return "Tools";
		if(id.matches(".*(sapling|leaves|grass|flower|log|dirt|moss|sand|water|lava|coral|bush|vine|roots|ice|snow|plant|mushroom).*"))return "Nature";
		if(id.matches(".*(stone|brick|planks|concrete|glass|slab|stairs|wall|fence|wood|wool|tile|block|door|terracotta|copper|quartz).*"))return "Building";
		return "Other";
	}
	private static String entityGroup(Identifier key){
		String id=key.getPath();
		if(id.equals("player"))return "Players";
		if(id.matches(".*(frame|armor_stand|display|painting|item|interaction|marker)$"))return "Displays";
		if(id.contains("boat") || id.contains("raft") || id.contains("minecart"))return "Vehicles";
		if(id.matches(".*(arrow|fireball|potion|wind_charge|trident|bullet|snowball|egg|ender_pearl|rocket|skull|experience_bottle)$"))return "Projectiles";
		return switch(BuiltInRegistries.ENTITY_TYPE.getValue(key).getCategory().name()){
			case "MONSTER" -> "Hostile";
			case "MISC" -> "Other";
			default -> "Animals";
		};
	}
	private void filter(){
		String q=search.getValue().strip().toLowerCase(Locale.ROOT).replace(' ','_');
		shown=all.stream().filter(r->module==null || group.equals("All") ||
				(group.equals("Selected")?selected.contains(r.id):group.equals(r.group)))
			.filter(r->{
				String hay=(module==null?r.id:r.id+" "+r.label).toLowerCase(Locale.ROOT);
				for(String term:q.split("_+"))if(!hay.contains(term))return false;
				return true;
			}).toList();
		page=Math.clamp(page,0,Math.max(0,(shown.size()-1)/rows));
	}
	private void text(GuiGraphicsExtractor g,String s,int dx,int dy,int color){
		g.text(font,ui(s),x+dx,y+dy,color,false);
	}
	private int mx,my;
	private boolean area(int a,int b,int width,int height,String id){
		var action=new Action(a,b,width,height,id);actions.add(action);return action.hit(mx,my);
	}
	private void button(GuiGraphicsExtractor g,int a,int b,int width,String label,String id,int color){
		boolean over=area(a,b,width,17,id);
		round(g,x+a,y+b,width,17,over?0xff454758:id.equals("save")?BIND_ACTIVE:0xff2b2d39);
		text(g,label,a+(width-font.width(ui(label)))/2,b+4,color);
	}
	@Override public void extractBackground(GuiGraphicsExtractor g,int a,int b,float d){}
	@Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
		refreshTheme();actions.clear();mx=mouseX-x;my=mouseY-y;
		g.fill(0,0,width,height,0x77070a12);
		round(g,x-1,y-1,w+2,h+2,PANEL_EDGE);round(g,x,y,w,h,0xfa14161d);
		g.fill(x,y,x+w,y+21,MirageConfig.anarchy?0xf0090b12:TITLE_TOP);
		g.fill(x+8,y+5,x+10,y+16,ACCENT);
		if(folder!=null){drawFiles(g);return;}
		text(g,title.getString(),16,6,TEXT_ON);
		if(module==null){
			button(g,8,48,74,"Import","import",TEXT_DIMON);
			text(g,"or drop a .mirage file",90,52,TEXT_LABEL);
			String count=all.size()+" saved";
			text(g,count,w-33-font.width(ui(count)),6,TEXT_LABEL);
		}
		button(g,w-24,2,21,"X","close",TEXT_ON);
		round(g,x+8,y+24,w-83,19,0xff262a35);
		if(module==null)button(g,w-69,25,61,pending.startsWith("save/")?"Replace":"Save","save",TEXT_ON);
		else if(group.equals("Selected") && !selected.isEmpty() && search.getValue().isBlank())
			button(g,w-69,25,61,pending.equals("clear")?"Confirm":"Clear All","clear",0xffffa4a4);
		else button(g,w-69,25,61,"Selected","group/Selected",TEXT_DIMON);
		int left=module==null?8:103;
		if(module!=null){
			String status=module.enabled?"Enabled":"Off";
			text(g,status,w-33-font.width(ui(status)),6,module.enabled?0xff8ceed0:TEXT_LABEL);
		}
		if(module!=null){
			button(g,8,49,99,styles.outline?"View: Outline":"View: Model","view",TEXT_DIMON);
            button(g,111,49,93,"Tracers: "+(styles.lines?"On":"Off"),"lines",styles.lines?TEXT_DIMON:TEXT_LABEL);
			if(w>=321 && !group.equals("Selected"))button(g,w-65,49,57,"Page +","pageAdd",TEXT_DIMON);
			if(module==Modules.BLOCK_ESP)drawRange(g);
            else if(w>=360)text(g,"RMB: style",212,54,TEXT_LABEL);
			int t=TOP;
			for(var tab:groups.entrySet()){
				int line=Math.min(20,rows*step/groups.size());
				boolean hover=area(6,t,92,line,"group/"+tab.getKey());
				boolean active=group.equals(tab.getKey());
				if(hover || active)round(g,x+6,y+t,92,line,active?ROW_ON:ROW_HOVER);
				if(line>=15)g.item(new ItemStack(tab.getValue()),x+9,y+t+(line-16)/2);
				text(g,tab.getKey(),line>=15?29:12,t+(line-8)/2,active?ACCENT:TEXT_LABEL);
				t+=line;
			}
			g.fill(x+100,y+TOP,x+101,y+h-41,PANEL_EDGE);
		}
		String hovered="";
		for(int i=0;i<rows && i+page*rows<shown.size();i++){
			Entry r=shown.get(i+page*rows);
			int t=TOP+i*step;
			boolean on=module==null?loaded.equals(r.id):selected.contains(r.id);
			boolean hover=area(left,t,w-left-7,step-1,(module==null?"load/":"row/")+r.id);
			round(g,x+left,y+t,w-left-7,step-1,on?ROW_ON:hover?0xff303441:0xff1d2029);
			if(on)g.fill(x+left,y+t+1,x+left+2,y+t+step-2,ACCENT);
			if(module!=null)g.item(new ItemStack(r.icon),x+left+5,y+t+(step-16)/2);
			if(module==null){
				var preview=previews.get(r.id);
				BookCover.banner(g,x+left+2,y+t+1,w-188,step-3,ProfileEditor.color(preview),ProfileEditor.pattern(preview));
				BookCover.draw(g,ProfileEditor.cover(preview),x+left+5,y+t+(step-16)/2);
				button(g,w-167,t+2,74,"Edit","edit/"+r.id,TEXT_ON);
				button(g,w-89,t+2,77,"Load","load/"+r.id,0xff8ceed0);
				button(g,w-167,t+21,74,"Export","export/"+r.id,TEXT_DIMON);
				text(g,font.plainSubstrByWidth(r.id,w-205),left+27,t+7,on?TEXT_DIMON:TEXT_ON);
				String meta=r.label;
				if(font.width(ui(meta))>w-205)meta=meta.split(" / ")[0];
				text(g,font.plainSubstrByWidth(meta,w-205),left+27,t+21,TEXT_LABEL);
				if(hover && hovered.isEmpty())hovered=r.label;

				button(g,w-89,t+21,77,pending.equals("delete/"+r.id)?"Confirm":"Delete","delete/"+r.id,0xffff96a0);
			}else{
				text(g,font.plainSubstrByWidth(r.label,w-left-84),left+26,t+6,on?ACCENT:TEXT_ON);
				var style=styles.get(r.id);
                boolean over=area(w-55,t+1,20,17,"style/"+r.id);
                round(g,x+w-53,y+t+2,16,15,over?TEXT_ON:PANEL_EDGE);
                g.fill(x+w-51,y+t+4,x+w-39,y+t+15,style.color());
                if(styles.outlined(style))g.fill(x+w-49,y+t+6,x+w-41,y+t+13,0xff1d2029);
                if(styles.traced(style))g.fill(x+w-53,y+t+17,x+w-37,y+t+18,style.color());
                if(over)hovered="Edit "+r.label+" / view, tracer and color";
                drawSwitch(g,x+w-31,y+t+6,on,module.id+":"+r.id);

			}
		}
		if(shown.isEmpty())text(g,module==null?"Enter a name and press Save":"No matches",left+9,TOP+9,TEXT_LABEL);
		int foot=h-38;
		if(shown.size()>rows){
		button(g,8,foot,41,"Prev","prev",page>0?TEXT_ON:TEXT_OFF);
		button(g,w-49,foot,41,"Next","next",(page+1)*rows<shown.size()?TEXT_ON:TEXT_OFF);
		String summary=(module==null?"Configs":group)+"   "+shown.size()+"     /     "+(page+1)+" of "+Math.max(1,(shown.size()+rows-1)/rows);
		text(g,summary,(w-font.width(ui(summary)))/2,foot+4,TEXT_LABEL);
		}else if(module==null){
			g.fill(x+9,y+foot+7,x+w-9,y+foot+8,PANEL_EDGE);
		}else text(g,group+"  /  "+shown.size(),9,foot+4,TEXT_LABEL);
		if(module!=null && notice.isEmpty() && hovered.isEmpty())selectionBar(g);
		else text(g,font.plainSubstrByWidth(!notice.isEmpty()?notice:!hovered.isEmpty()?hovered:
				"Click a banner to load its module switches",w-16),8,h-15,TEXT_LABEL);
		super.extractRenderState(g,mouseX,mouseY,delta);
	}
	private void selectionBar(GuiGraphicsExtractor g){
		int t=h-20;
		boolean hover=area(8,t,w-16,18,"group/Selected");
		round(g,x+8,y+t,w-16,18,hover?0xff353947:0xff20232d);
		if(selected.isEmpty()){
			text(g,"Nothing selected. Click a row to highlight it.",13,t+5,TEXT_LABEL);
			return;
		}
		String title="Selected ("+selected.size()+")";
		text(g,title,13,t+5,TEXT_DIMON);
		int next=21+font.width(ui(title)),remaining=selected.size();
		for(String id:selected){
			var entry=entries.get(id);
			String name=entry==null?id:entry.label;
			int space=w-next-34-(remaining>1?font.width(ui("+"+(remaining-1)))+6:0);
			if(space<12 || remaining<selected.size() && font.width(ui(name))>space)break;
			if(entry!=null)g.item(new ItemStack(entry.icon),x+next,y+t+1);
			String label=font.plainSubstrByWidth(name,space);
			text(g,label,next+19,t+5,TEXT_ON);
			next+=27+font.width(ui(label));remaining--;
		}
		if(remaining>0)text(g,"+"+remaining,w-14-font.width(ui("+"+remaining)),t+5,TEXT_LABEL);
	}
	private void openFolder(Path dir) throws IOException {
		try(var entries=Files.list(dir)){
			files=entries.filter(f->!f.getFileName().toString().startsWith("."))
				.filter(f->Files.isDirectory(f) || exporting==null && f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mirage"))
				.sorted(Comparator.comparing((Path f)->Files.isDirectory(f)).thenComparing(Path::toString,String.CASE_INSENSITIVE_ORDER)).toList();
		}
		folder=dir;page=0;search.visible=false;setFocused(null);notice=pending="";
	}
	private void imported(Path f) throws IOException {
		String name=Profiles.importFile(f);
		folder=null;search.visible=true;search.setValue("");reload();
		for(int i=0;i<all.size();i++)if(all.get(i).id.equals(name))page=i/rows;
		notice="Imported "+name+"  /  Click Load to apply";
	}
	@Override public void onFilesDrop(List<Path> paths){
		if(module!=null || paths.size()!=1)return;
		try{imported(paths.getFirst());}catch(IOException ex){notice=ex.getMessage();}
	}
	private void drawFiles(GuiGraphicsExtractor g){
		text(g,exporting==null?"Import config":"Export config",16,6,TEXT_ON);
		button(g,w-58,2,51,"Back","close",TEXT_ON);
		String dir=folder.toString();
		while(dir.length()>1 && font.width(ui(dir))>w-20)dir=dir.substring(1);
		text(g,dir,9,27,TEXT_LABEL);
		button(g,8,41,46,"Up","up",TEXT_ON);
		button(g,58,41,52,"Home","home",TEXT_ON);
		if(exporting!=null)button(g,w-104,41,96,"Save here","here",TEXT_DIMON);
		int count=Math.max(1,(h-103)/19);
		page=Math.clamp(page,0,Math.max(0,(files.size()-1)/count));
		for(int i=0;i<count && page*count+i<files.size();i++){
			int index=page*count+i,t=62+19*i;
			var f=files.get(index);
			boolean dirEntry=Files.isDirectory(f);
			boolean over=area(8,t,w-16,18,"file/"+index);
			round(g,x+8,y+t,w-16,18,over?ROW_HOVER:0xff1d2029);
			g.item(new ItemStack(dirEntry?Items.CHEST:Items.ENCHANTED_BOOK),x+11,y+t+1);
			text(g,font.plainSubstrByWidth(f.getFileName().toString(),w-45),33,t+5,dirEntry?TEXT_LABEL:TEXT_ON);
		}
		button(g,8,h-38,42,"Prev","prev",TEXT_ON);
		button(g,w-50,h-38,42,"Next","next",TEXT_ON);
		text(g,(page+1)+" / "+Math.max(1,(files.size()+count-1)/count),w/2-16,h-34,TEXT_LABEL);
		text(g,font.plainSubstrByWidth(!notice.isEmpty()?notice:exporting==null?"Choose a .mirage file":exporting+".mirage  /  Module switches only",w-16),8,h-15,TEXT_LABEL);
	}
	private boolean draggingRange;
	private int maxChunks(){return Math.max(1,minecraft.options.renderDistance().get());}
	private void drawRange(GuiGraphicsExtractor g){
		int max=maxChunks(),setting=MirageConfig.blockRange;
		int chunks=setting==0?max:Math.min(setting,max);
		text(g,"Radius  "+(chunks*16)+"b"+(setting==0?"  Auto":""),9,75,TEXT_ON);
		int start=x+122,end=x+w-76;
		int thumb=start+Math.round((end-start)*(setting==0?1f:(chunks-1)/(float)max));
		g.fill(start,y+78,end,y+81,PANEL_EDGE);
		g.fill(start,y+78,thumb,y+81,ACCENT);
		g.fill(thumb-3,y+74,thumb+3,y+85,TEXT_ON);
		if(w>=321)text(g,"RMB: style",w-64,75,TEXT_LABEL);
        area(118,70,w-190,19,"radius");
	}
	private void changeRange(double cursor){
		int max=maxChunks();
		int index=Math.clamp(Math.round((cursor-x-122)*max/Math.max(1,w-198)),0,max);
		MirageConfig.blockRange=index==max?0:index+1;
	}
	@Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy){
		if(!draggingRange)return super.mouseDragged(e,dx,dy);
		changeRange(e.x());return true;
	}
	@Override public boolean mouseReleased(MouseButtonEvent e){
		if(!draggingRange)return super.mouseReleased(e);
		draggingRange=false;persist();return true;
	}
	private boolean confirm(String key,String prompt){
		if(key.equals(pending)){pending="";return true;}
		pending=key;notice=prompt;return false;
	}
	private void act(String action){
		String id=action.substring(action.indexOf('/')+1);
		try{
			switch(action.split("/",2)[0]){
				case "close" -> onClose();
				case "edit" -> minecraft.gui.setScreen(new ProfileEditor(this,id));
				case "pageAdd" -> {
					for(var row:shown.subList(page*rows,Math.min(shown.size(),(page+1)*rows)))selected.add(row.id);
					persist();filter();
				}
				case "import","export" -> {
					exporting=action.equals("import")?null:id;
					var home=Path.of(System.getProperty("user.home"));
					openFolder(Files.isDirectory(home.resolve("Downloads"))?home.resolve("Downloads"):home);
				}
				case "up" -> {if(folder.getParent()!=null)openFolder(folder.getParent());}
				case "home" -> openFolder(Path.of(System.getProperty("user.home")));
				case "file" -> {
					var f=files.get(Integer.parseInt(id));
					if(Files.isDirectory(f))openFolder(f);
					else imported(f);
				}
				case "here" -> {
					Path dest=Profiles.exportFile(exporting,folder);
					onClose();notice="Exported "+dest.getFileName();
				}
				case "lines" -> {styles.lines=!styles.lines;SwitchFeedback.click();persist();}
                case "view" -> {styles.outline=!styles.outline;SwitchFeedback.click();persist();}
                case "style" -> minecraft.gui.setScreen(new EspEditor(this,styles,id,entries.get(id).label));
				case "save" -> {
					String n=search.getValue().strip();
					if(n.isEmpty()){notice="Type a name before saving";return;}
					boolean replace=all.stream().anyMatch(r->r.id.equalsIgnoreCase(n));
					if(replace && !confirm("save/"+n,"Click Replace to overwrite "+n))return;
					Profiles.save(n,replace);loaded=n;search.setValue("");notice="Saved "+n;reload();
				}
				case "load" -> {Profiles.load(id);loaded=id;pending="";notice="Loaded "+id;reload();}
				case "delete" -> {
					if(!confirm(action,"Click Confirm to delete "+id))return;
					Profiles.delete(id);search.setValue("");notice="Deleted "+id;reload();
				}
				case "clear" -> {
					if(!confirm("clear","Click Confirm to remove all selections"))return;
					selected.clear();persist();filter();
				}
				case "group" -> {group=id;page=0;pending=notice="";if(id.equals("Selected"))search.setValue("");filter();}
				case "row" -> {
					if(!selected.remove(id))selected.add(id);
					SwitchFeedback.toggle(module.id+":"+id,selected.contains(id));pending="";persist();filter();
				}
				default -> {page+=action.equals("next")?1:-1;if(folder==null)filter();pending=notice="";}
			}
		}catch(IOException | IllegalArgumentException ex){notice=ex.getMessage()==null?"Could not save changes":ex.getMessage();}
	}
	@Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
		if(module!=null && e.button()==InputConstants.MOUSE_BUTTON_RIGHT){
            for(var action:actions)if(action.id.startsWith("row/") && action.hit(e.x()-x,e.y()-y)){
                act("style/"+action.id.substring(4));return true;
            }
        }
        if(e.button()==InputConstants.MOUSE_BUTTON_LEFT)for(int i=actions.size()-1;i>=0;i--){
			var a=actions.get(i);
			if(a.hit(e.x()-x,e.y()-y)){
                setFocused(null);
				if(a.id.equals("radius")){draggingRange=true;changeRange(e.x());}
				else act(a.id);
				return true;
			}
		}
		return super.mouseClicked(e,twice);
	}
	@Override public boolean keyPressed(KeyEvent key){
        if(!search.isFocused() && !draggingRange && minecraft.player!=null && minecraft.options.keyChat.matches(key)){
            minecraft.gui.setScreen(new MenuChat(this));
            return true;
        }
		if(folder==null && module==null && (key.key()==InputConstants.KEY_RETURN || key.key()==InputConstants.KEY_NUMPADENTER)){
			act("save");return true;
		}
		return super.keyPressed(key);
	}
	private void persist(){String err=MirageConfig.save();notice=err==null?"":err;}
	@Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
		page-=Double.compare(vertical,0);if(folder==null)filter();pending=notice="";return true;
	}
	@Override public void onClose(){if(draggingRange){draggingRange=false;persist();}if(folder!=null){folder=null;page=0;search.visible=true;notice="";return;}minecraft.gui.setScreen(parent);}
	@Override public boolean isPauseScreen(){return false;}
}
