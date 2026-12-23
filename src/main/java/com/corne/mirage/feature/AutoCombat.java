package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.MirageConfig.AutoSpeed;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** One local action per tick. Follow-up actions require matching world state and a live module. */
public final class AutoCombat {
    private static AutoCombat current;
    private static final InteractionHand HAND=InteractionHand.MAIN_HAND;
    private final Minecraft mc;
    private final LocalPlayer p;
    private final Level world;
    private boolean internal;
    private int webUntil, drainUntil, bowUntil, crystalUntil;
    private Player opponent;
    private int hurt, hitUntil;
    private Projectile arrow;
    private BlockPos rail, anchor, crystal, setup, fire;
    private BlockPos tracking;
    private int railUntil, anchorUntil, setupUntil, breakUntil, nextStep;
    private boolean charged, covered, cartPlaced, lit, loading, loadAttempted;
    private int original=-1, borrowed=-1;
    private float oldYaw,oldPitch,aimYaw,aimPitch;
    private boolean aimed;
    private static volatile Pan pan;
    private record Pan(LocalPlayer owner,long start,float yaw,float pitch,float dy,float dx,int travel, long release){}
    private Vec3 pending;
    private String phase="";
    private boolean armed,webConfirmed;

    // The target must still be valid on the tick we arrive. A changed target
    // starts a new move. Only cart placement commits the final camera angle.
    private boolean prepare(String step,Vec3 point,int travel,boolean stay){
        var d=point.subtract(p.getEyePosition());
        float y=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        float x=(float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z)));
        long now=System.nanoTime();
        var view=pan;
        // Knockback can change the best corner every tick. Finish the same turn
        // against the revalidated point rather than restarting the timer each time.
        boolean retarget=!step.equals("web") && pending!=null && pending.distanceToSqr(point)>.04;
        if(!phase.equals(step) || pending==null || retarget || view==null || view.owner!=p){
            float fromY=p.getYRot(),fromX=p.getXRot();
            if(view!=null && view.owner==p){
                float weight=weight(view,now);
                fromY+=net.minecraft.util.Mth.wrapDegrees(view.yaw+view.dy-fromY)*weight;
                fromX+=(view.pitch+view.dx-fromX)*weight;
            }
            float dy=net.minecraft.util.Mth.wrapDegrees(y-fromY),dx=x-fromX;
            travel=switch(step){
                case "web" -> AutoSpeed.WEB.duration(travel);
                case "drain" -> AutoSpeed.DRAIN.duration(travel);
                case "cover","detonate" -> AutoSpeed.ANCHOR.duration(travel);
                case "cart" -> travel; // already scaled for reach prediction
                default -> AutoSpeed.XBOW.duration(travel);
            };
            if(Math.hypot(dy,dx)<2)travel=0;
            view=new Pan(p,now,fromY,fromX,dy,dx,travel,0);
            pan=view;phase=step;pending=point;
            if(stay){
                // Cart never has a return leg, even when the predicted shot expires.
                p.setYRot(y);p.setXRot(x);aimed=false;
            }
        }
        if(now-view.start<view.travel*1_000_000L){
            nextStep=p.tickCount+1;
            return false;
        }
        phase="";pending=null;
        if(stay){
            pan=null;
            p.setYRot(y);p.setXRot(x);
            aimed=false;
        }else{
            pan=new Pan(p,now,y,x,0,0,0,now+60_000_000L);
        }
        return true;
    }
    private static float weight(Pan view,long now){
        if(view.release!=0)return 1-AutoPlan.travel((now-view.release)/1_000_000L,120);
        return AutoPlan.travel((now-view.start)/1_000_000L,view.travel);
    }
    public static void camera(Minecraft mc,java.util.function.BiConsumer<Float,Float> rotate){
        var view=pan;
        if(view==null)return;
        long now=System.nanoTime();
        var player=mc.player;
        if(now-view.start>600_000_000L || view.release!=0 && now-view.release>=120_000_000L
                || player!=view.owner || mc.getCameraEntity()!=player || mc.gui.screen()!=null
                || mc.options.getCameraType()!=net.minecraft.client.CameraType.FIRST_PERSON || Freecam.active()
                || player.isPassenger() || player.isSleeping()){
            if(pan==view)pan=null;
            return;
        }
        float t=weight(view,now);
        if(view.release==0)rotate.accept(view.yaw+view.dy*t,view.pitch+view.dx*t);
        else rotate.accept(player.getYRot()+net.minecraft.util.Mth.wrapDegrees(view.yaw-player.getYRot())*t,
                          player.getXRot()+(view.pitch-player.getXRot())*t);
    }

    private AutoCombat(Minecraft game){
        mc=game; p=game.player; world=game.level;
    }

    private static AutoCombat get(){
        var game=Minecraft.getInstance();
        if(current!=null && (current.p!=game.player || current.world!=game.level))current=null;
        if(game.player==null || game.level==null || game.gameMode==null || !game.player.isAlive()
                || game.player.isSpectator() || game.gui.screen()!=null || !game.isWindowActive() || Freecam.active()
                || game.player.containerMenu!=game.player.inventoryMenu || !game.player.inventoryMenu.getCarried().isEmpty()){
            cancel();
            return null;
        }
        if(current==null)current=new AutoCombat(game);
        return current;
    }

    public static void cancel(){
        pan=null;
        if(current!=null)current.restore();
        current=null;
    }

    public static void hit(Player source,Entity target){
        if(!Mirage.active(Modules.AUTO_HITWEB) || !(target instanceof Player other) || other==source)return;
        var a=get();
        if(a==null || a.internal || a.p!=source || source.tickCount<a.webUntil || a.opponent==other && source.tickCount<=a.hitUntil)return;
        a.stopWeb();
        a.webConfirmed=false; a.opponent=other; a.hurt=other.hurtTime; a.hitUntil=source.tickCount+7;
    }

    public static void release(Player player){
        if(!Mirage.active(Modules.AUTO_CART) || !player.getUseItem().is(Items.BOW))return;
        var a=get();
        if(a!=null && a.p==player && !a.internal){
            a.bowUntil=player.tickCount+10;
            a.arrow=null;
            a.rail=null;a.stopCartView();
        }
    }

    // Called after a successful manual use, including the last item in a stack.
    public static void placed(LocalPlayer source, Item item, BlockPos pos){
        if(item==null)return;
        var a=get();
        if(a==null || a.p!=source || a.internal)return;
        int now=source.tickCount;
        if(item==Items.RESPAWN_ANCHOR && Mirage.active(Modules.AUTO_ANCHOR)
                && a.world.dimension()!=Level.NETHER && a.state(pos).is(Blocks.RESPAWN_ANCHOR)){
            a.anchor=pos; a.anchorUntil=now+AutoSpeed.ANCHOR.timeout(48); a.nextStep=now+AutoSpeed.ANCHOR.duration(MirageConfig.anchorDelay); a.charged=a.covered=a.armed=false;
            a.setup=null;
        }else if(item==Items.RAIL && Mirage.active(Modules.AUTO_XBOW) && a.state(pos).is(Blocks.RAIL)){
            a.setup=pos; a.setupUntil=now+AutoSpeed.XBOW.timeout(100); a.loadAttempted=a.loading=false; a.nextStep=now+AutoSpeed.XBOW.duration(1); a.fire=null; a.lit=a.cartPlaced=false;
            a.anchor=null;
        }else if(item==Items.END_CRYSTAL && Mirage.active(Modules.AUTO_CRYSTAL)){
            a.crystal=pos; a.breakUntil=now+10;
        }
    }

    public static void tick(){
        PlacedWater.refresh(Minecraft.getInstance().level);
        if(!Mirage.active(Modules.AUTO_ANCHOR) && !Mirage.active(Modules.AUTO_CRYSTAL)
                && !Mirage.active(Modules.AUTO_XBOW) && !Mirage.active(Modules.AUTO_CART)
                && !Mirage.active(Modules.AUTO_HITWEB) && !Mirage.active(Modules.AUTO_DRAIN)){
            cancel(); return;
        }
        var a=get();
        if(a==null)return;
        if(a.loading && a.p.isUsingItem()){
            if(keepCharging(a.p))return;
            a.loading=false;
            if(a.p.getUseItem().is(Items.CROSSBOW))a.mc.gameMode.releaseUsingItem(a.p);
            return;
        }
        if(!a.p.isUsingItem()){
            a.loading=false;
            a.step();
        }
    }

    private void step(){
        int now=p.tickCount;
        if(borrowed!=-1 && p.getInventory().getSelectedSlot()!=borrowed){
            cancel();return;
        }
        if(!Mirage.active(Modules.AUTO_ANCHOR) || now>anchorUntil)anchor=null;
        if(!Mirage.active(Modules.AUTO_XBOW) || now>setupUntil)setup=null;
        if(anchor!=null || setup!=null){
            if(now<nextStep)return;
            nextStep=now+(anchor!=null?AutoSpeed.ANCHOR.duration(MirageConfig.anchorDelay):AutoSpeed.XBOW.duration(MirageConfig.xbowDelay));
            if(anchor!=null)anchorStep();else xbowStep();
            return;
        }
        // Finish the second placement before restoring the bow.
        if(rail!=null && Mirage.active(Modules.AUTO_CART) && cartStep())return;
        if(borrowed!=-1 || aimed){restore();return;}
        if(Mirage.active(Modules.AUTO_CART)){
            if(cartStep())return;
        }else {rail=null; tracking=null; arrow=null; bowUntil=0;}
        if(Mirage.active(Modules.AUTO_CRYSTAL)){
            if(crystalStep())return;
        }else crystal=null;
        if(opponent!=null && !Mirage.active(Modules.AUTO_HITWEB))stopWeb();
        if(opponent!=null && webStep())return;
        if(Mirage.active(Modules.AUTO_DRAIN) && now>=drainUntil && slot(Items.BUCKET)>=0)drain();
    }

    private BlockState state(BlockPos pos){return world.getBlockState(pos);}
    private static String type(Entity e){return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();}
    private int slot(Item item){
        for(int i=0;i<9;i++)if(p.getInventory().getItem(i).is(item))return i;
        return -1;
    }
    private boolean select(int index){
        if(index<0)return false;
        var inv=p.getInventory();
        if(original<0)original=inv.getSelectedSlot();
        borrowed=index;
        inv.setSelectedSlot(index);
        return true;
    }
    private void restore(){
        if(borrowed>=0 && p.getInventory().getSelectedSlot()==borrowed)p.getInventory().setSelectedSlot(original);
        if(aimed && Math.abs(p.getYRot()-aimYaw)<.1 && Math.abs(p.getXRot()-aimPitch)<.1){
            p.setYRot(oldYaw); p.setXRot(oldPitch);
        }
        original=borrowed=-1; aimed=false;
    }
    private void aim(Vec3 point){
        var d=point.subtract(p.getEyePosition());
        oldYaw=p.getYRot();oldPitch=p.getXRot();aimed=true;
        aimYaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        aimPitch=(float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z)));
        p.setYRot(aimYaw);p.setXRot(aimPitch);
    }
    private BlockHitResult clip(Vec3 from,Vec3 to,ClipContext.Fluid fluid){
        return world.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,fluid,p));
    }
    private boolean reachable(Vec3 point){
        double r=p.blockInteractionRange();
        return p.getEyePosition().distanceToSqr(point)<=r*r;
    }
    private void swing(){
        var animation = p.getMainHandItem().getAttackAnimation();
        p.swing(InteractionHand.MAIN_HAND, animation, false);
    }
    private boolean use(int index,BlockHitResult hit){
        if(hit==null || !reachable(hit.getLocation()) || !select(index))return false;
        internal=true;
        try{
            if(!mc.gameMode.useItemOn(p,HAND,hit).consumesAction())return false;
            swing();
            return true;
        }finally{internal=false;}
    }
    private BlockHitResult support(BlockPos pos){
        if(!state(pos).canBeReplaced() || !world.getWorldBorder().isWithinBounds(pos))return null;
        for(var dir:Direction.values()){
            BlockPos base=pos.relative(dir);
            if(!state(base).isFaceSturdy(world,base,dir.getOpposite()) || state(base).is(Blocks.RESPAWN_ANCHOR))continue;
            var point=Vec3.atCenterOf(pos).add(dir.getStepX()*.501,dir.getStepY()*.501,dir.getStepZ()*.501);
            var ray=clip(p.getEyePosition(),point,ClipContext.Fluid.NONE);
            if(ray.getType()==HitResult.Type.BLOCK && ray.getBlockPos().equals(base) && ray.getDirection()==dir.getOpposite()
                    && reachable(ray.getLocation()))return ray;
        }
        return null;
    }
    private BlockHitResult face(BlockPos pos){
        Vec3 eye=p.getEyePosition();
        var hit=clip(eye,Vec3.atCenterOf(pos),ClipContext.Fluid.NONE);
        return hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)?hit:null;
    }

    private boolean webbed(Player target,double extra){
        var box=target.getBoundingBox().inflate(extra);
        for(var pos:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX,box.maxY,box.maxZ)))if(state(pos).is(Blocks.COBWEB))return true;
        return false;
    }
    private boolean opponent(Player other){
        return other!=p && other.isAlive() && !other.isRemoved() && !other.isSpectator()
                && !p.isAlliedTo(other) && p.distanceToSqr(other)<36;
    }
    private void stopWeb(){
        opponent=null;
        if(phase.equals("web")){phase="";pending=null;pan=null;}
    }
    private BlockHitResult webSurface(AABB cells,AABB actual){
        var center=cells.getCenter();
        var primary=BlockPos.containing(center.x,cells.minY,center.z);
        var hit=corner(primary,actual);
        if(hit!=null)return hit;
        // A straddled edge can still catch the target if the centre is out of reach.
        for(var pos:BlockPos.betweenClosed(BlockPos.containing(cells.minX,cells.minY,cells.minZ),
                BlockPos.containing(cells.maxX,cells.minY,cells.maxZ))){
            if(pos.equals(primary) || !AutoPlan.webCell(cells,pos))continue;
            hit=corner(pos.immutable(),actual);
            if(hit!=null)return hit;
        }
        return null;
    }
    private boolean webStep(){
        var other=opponent;
        if(p.tickCount>hitUntil || !opponent(other)){stopWeb();return false;}
        if(!webConfirmed && other.hurtTime<=hurt){hurt=other.hurtTime;return false;}
        webConfirmed=true;
        int web=slot(Items.COBWEB);
        if(web<0 || webbed(other,1.0)){stopWeb();return false;}
        var actual=other.getBoundingBox();
        if(!phase.equals("web")){
            var lead=AutoPlan.webLead(actual,other.position().subtract(other.getPosition(0f)));
            var first=webSurface(lead,actual);
            if(first==null)first=webSurface(actual,actual);
            if(first==null){stopWeb();return false;}
            if(!prepare("web",first.getLocation(),40,false))return true;
        }
        var surface=webSurface(actual,actual);
        if(surface==null){stopWeb();return false;}
        if(phase.equals("web") && !prepare("web",surface.getLocation(),40,false))return true;
        stopWeb();
        if(!use(web,surface))return false;
        webUntil=p.tickCount+AutoSpeed.WEB.duration(MirageConfig.webCooldown);
        return true;
    }
    private BlockHitResult corner(BlockPos pos,AABB bounds){
        var floor=pos.below();
        if(!state(pos).canBeReplaced() || !state(floor).isFaceSturdy(world,floor,Direction.UP))return null;
        var eye=p.getEyePosition();
        BlockHitResult best=null;
        for(double x:new double[]{.08,.92})for(double z:new double[]{.08,.92}){
            var point=new Vec3(pos.getX()+x,pos.getY()-.001,pos.getZ()+z);
            var ray=clip(eye,point,ClipContext.Fluid.NONE);
            if(ray.getType()!=HitResult.Type.BLOCK || !ray.getBlockPos().equals(floor) ||
                    ray.getDirection()!=Direction.UP || !reachable(ray.getLocation()) ||
                    !AutoPlan.clearCorner(eye,ray.getLocation(),bounds))continue;
            if(best==null || eye.distanceToSqr(ray.getLocation())<eye.distanceToSqr(best.getLocation()))best=ray;
        }
        return best;
    }
    private void drain(){
        for(var other:world.players()){
            if(!opponent(other) || !webbed(other,0))continue;
            for(var pos:BlockPos.betweenClosed(other.blockPosition().offset(-1,-1,-1),other.blockPosition().offset(1,2,1))){
                if(PlacedWater.owns(world,pos) || !state(pos).is(Blocks.WATER) || !state(pos).getFluidState().isSource() || !reachable(Vec3.atCenterOf(pos)))continue;
                var hit=clip(p.getEyePosition(),Vec3.atCenterOf(pos),ClipContext.Fluid.SOURCE_ONLY);
                if(hit.getType()!=HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos))continue;
                if(slot(Items.BUCKET)<0 || !prepare("drain",Vec3.atCenterOf(pos),105,false))return;
                if(!select(slot(Items.BUCKET)))return;
                aim(Vec3.atCenterOf(pos));
                mc.gameMode.useItem(p,HAND);
                drainUntil=p.tickCount+AutoSpeed.DRAIN.duration(MirageConfig.drainCooldown);
                return;
            }
        }
        if(phase.equals("drain")){phase="";pending=null;pan=null;}
        drainUntil=p.tickCount+4;
    }
    private boolean focusing(){return pan!=null && pan.owner==p;}
    public static boolean occupied(LocalPlayer player){
        var a=current;
        return a!=null && a.p==player && (a.anchor!=null || a.setup!=null || a.rail!=null
                || a.tracking!=null || a.borrowed>=0 || a.opponent!=null
                || a.bowUntil>0 && player.tickCount<=a.bowUntil || a.focusing());
    }
    public static boolean busy(LocalPlayer player){
        var a=current;
        return a!=null && a.p==player && !a.internal && (a.anchor!=null && Mirage.active(Modules.AUTO_ANCHOR)
                || a.setup!=null && Mirage.active(Modules.AUTO_XBOW));
    }

    public static boolean allowCrystal(LocalPlayer player,BlockPos base){
        if(!Mirage.active(Modules.AUTO_CRYSTAL))return true;
        return survives(player,Vec3.atBottomCenterOf(base.above()));
    }

    private static boolean survives(LocalPlayer player,Vec3 blast){
        if(!player.getAbilities().invulnerable){
            boolean totem=player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
            for(int i=0;i<36 && !totem;i++)totem=player.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING);
            if(!totem)return false;
        }
        if(player.getAbilities().invulnerable)return true;
        var level=player.level();
        int protection=0;
        for(var slot:new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD,
                net.minecraft.world.entity.EquipmentSlot.CHEST,net.minecraft.world.entity.EquipmentSlot.LEGS,
                net.minecraft.world.entity.EquipmentSlot.FEET}){
            var enchantments=player.getItemBySlot(slot).getEnchantments();
            for(var key:enchantments.keySet()){
                if(key.is(net.minecraft.world.item.enchantment.Enchantments.PROTECTION))protection+=enchantments.getLevel(key);
                if(key.is(net.minecraft.world.item.enchantment.Enchantments.BLAST_PROTECTION))protection+=2*enchantments.getLevel(key);
            }
        }
        var effect=player.getEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
        double damage=AutoPlan.crystalDamage(player.position().distanceTo(blast),
                net.minecraft.world.level.ServerExplosion.getSeenPercent(blast,player),level.getDifficulty(),
                player.getArmorValue(),player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS),
                protection,effect==null?0:effect.getAmplifier()+1);
        return damage+MirageConfig.crystalMargin<player.getHealth()+player.getAbsorptionAmount();
    }

    private boolean crystalStep(){
        int now=p.tickCount;
        if(!mc.options.keyUse.isDown() && !com.corne.mirage.Practice.holding("autocrystal")){crystal=null;return false;}
        if(crystal!=null && now<=breakUntil){
            for(var entity:world.getEntities(p,new AABB(crystal))){
                if(!type(entity).equals("end_crystal") || !entity.isAlive() || !entity.blockPosition().equals(crystal))continue;
                if(!survives(p,entity.position()))return true;
                if(!p.isWithinEntityInteractionRange(entity,0) || !p.hasLineOfSight(entity))return true;
                internal=true;
                try{mc.gameMode.attack(p,entity);swing();}
                finally{internal=false;}
                crystal=null;crystalUntil=now+AutoSpeed.CRYSTAL.duration(MirageConfig.crystalDelay);
                return true;
            }
            return true;
        }
        crystal=null;
        if(now<crystalUntil || !p.getMainHandItem().is(Items.END_CRYSTAL)
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK)return false;
        var base=hit.getBlockPos();
        if(!(state(base).is(Blocks.OBSIDIAN) || state(base).is(Blocks.BEDROCK)) || !state(base.above()).isAir())return false;
        if(!world.getEntities(p,new AABB(base.above()).expandTowards(0,1,0)).isEmpty())return false;
        crystalUntil=now+AutoSpeed.CRYSTAL.duration(3);
        if(use(p.getInventory().getSelectedSlot(),hit)){
            crystal=base.above();breakUntil=now+10;
        }
        return true;
    }

    private BlockPos cover;
    private boolean shields(BlockPos pos){
        return AutoPlan.shields(anchor,pos,p.position(),p.getBoundingBox());
    }
    private BlockHitResult anchorFace(){
        Vec3 eye=p.getEyePosition();
        for(double y:new double[]{.98,.5}){
            var ray=clip(eye,Vec3.atBottomCenterOf(anchor).add(0,y,0),ClipContext.Fluid.NONE);
            if(ray.getType()==HitResult.Type.BLOCK && ray.getBlockPos().equals(anchor))return ray;
        }
        return null;
    }
    private double angleCost(Vec3 point){
        return 1-p.getLookAngle().dot(point.subtract(p.getEyePosition()).normalize());
    }
    private BlockHitResult coverHit(BlockPos pos){
        var best=support(pos);
        if(best==null || !state(pos.below()).isFaceSturdy(world,pos.below(),Direction.UP))return best;
        var eye=p.getEyePosition();
        for(double x:new double[]{.08,.5,.92})for(double z:new double[]{.08,.5,.92}){
            var ray=clip(eye,new Vec3(pos.getX()+x,pos.getY()-.001,pos.getZ()+z),ClipContext.Fluid.NONE);
            if(ray.getType()==HitResult.Type.BLOCK && ray.getBlockPos().equals(pos.below()) &&
                    ray.getDirection()==Direction.UP && reachable(ray.getLocation()) &&
                    angleCost(ray.getLocation())<angleCost(best.getLocation()))best=ray;
        }
        return best;
    }
    private void anchorStep(){
        var block=state(anchor);
        if(!block.is(Blocks.RESPAWN_ANCHOR) || world.dimension()==Level.NETHER || p.isShiftKeyDown()
                || MirageConfig.anchorTotem && slot(Items.TOTEM_OF_UNDYING)<0){
            anchor=null;return;
        }
        if(block.getValue(RespawnAnchorBlock.CHARGE)==0){
            if(!charged){
                // Recast after placement so charging uses the current view, without moving the camera.
                Vec3 eye=p.getEyePosition();
                var hit=clip(eye,eye.add(p.getLookAngle().scale(p.blockInteractionRange())),ClipContext.Fluid.NONE);
                charged=hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(anchor)
                        && use(slot(Items.GLOWSTONE),hit);
                if(!charged)anchor=null;
            }
            return;
        }
        if(!charged || block.getValue(RespawnAnchorBlock.CHARGE)!=1){anchor=null;return;}
        var hit=anchorFace();
        if(hit==null){anchor=null;return;}
        if(MirageConfig.anchorSafe){
            if(!covered){
                cover=null;
                double best=Double.POSITIVE_INFINITY;
                for(var dir:Direction.Plane.HORIZONTAL){
                    var pos=anchor.relative(dir);
                    if(!shields(pos))continue;
                    if(state(pos).is(Blocks.GLOWSTONE)){cover=pos;break;}
                    var candidate=coverHit(pos);
                    if(candidate==null)continue;
                    double angle=angleCost(candidate.getLocation());
                    if(angle<best){cover=pos;best=angle;}
                }
                if(cover==null){anchor=null;return;}
                if(!state(cover).is(Blocks.GLOWSTONE)){
                    var place=coverHit(cover);
                    if(place==null){anchor=null;return;}
                    if(!prepare("cover",place.getLocation(),95,false))return;
                    covered=use(slot(Items.GLOWSTONE),place);
                    if(!covered)anchor=null;
                    return;
                }
                covered=true;
            }
            if(!state(cover).is(Blocks.GLOWSTONE) || !shields(cover)){anchor=null;return;}
        }
        int detonate=slot(Items.TOTEM_OF_UNDYING);
        if(!MirageConfig.anchorTotem){
            detonate=-1;
            for(int i=0;i<9;i++)if(!p.getInventory().getItem(i).is(Items.GLOWSTONE)){detonate=i;break;}
        }
        if(!armed){
            armed=select(detonate);
            if(!armed)anchor=null;
            return;
        }
        if(detonate!=borrowed){anchor=null;return;}
        if(!prepare("detonate",hit.getLocation(),95,false))return;
        if(p.getOffhandItem().is(Items.GLOWSTONE) || !use(detonate,hit)){anchor=null;return;}
        int back=slot(Items.RESPAWN_ANCHOR);
        original=MirageConfig.anchorReturn?(back>=0?back:original):borrowed;
        anchor=null;
    }

    private boolean placeCart(BlockPos pos){
        if(!state(pos).is(Blocks.RAIL))return false;
        var point=Vec3.atBottomCenterOf(pos).add(0,.0625,0);
        if(clip(p.getEyePosition(),point,ClipContext.Fluid.NONE).getType()!=HitResult.Type.MISS)return false;
        return use(slot(Items.TNT_MINECART),new BlockHitResult(point,Direction.UP,pos,false));
    }
    private boolean cartStep(){
        int now=p.tickCount;
        if(rail!=null){
            if(now>railUntil || arrow==null || !arrow.isAlive()){rail=null;arrow=null;return false;}
            if(!state(rail).is(Blocks.RAIL))return true;
            if(!placeCart(rail))return true;
            rail=null;arrow=null;
            return true;
        }
        if(arrow==null && bowUntil>0 && now<=bowUntil){
            for(var entity:world.getEntities(p,p.getBoundingBox().inflate(12))){
                if(entity instanceof Projectile shot && shot.getOwner()==p && shot.tickCount<=now-(bowUntil-10)+1
                        && (type(shot).equals("arrow") || type(shot).equals("spectral_arrow"))
                        && shot.getDeltaMovement().lengthSqr()>.001){
                    arrow=shot;bowUntil=0;break;
                }
            }
        }
        if(arrow==null){stopCartView();return false;}
        if(!arrow.isAlive() || arrow.tickCount>160 || arrow.isInWater() || arrow.getDeltaMovement().lengthSqr()<.001
                || slot(Items.TNT_MINECART)<0){arrow=null;stopCartView();return false;}
        Vec3 point=arrow.position(),velocity=arrow.getDeltaMovement();
        Vec3 movement=p.getDeltaMovement();
        if(p.onGround())movement=new Vec3(movement.x,0,movement.z);
        // Recompute the short flight window from the observed arrow every tick.
        for(int i=1;i<=MirageConfig.cartLead;i++){
            var end=point.add(velocity);
            var hit=clip(point,end,ClipContext.Fluid.ANY);
            boolean blocked=hit.getType()==HitResult.Type.BLOCK;
            Vec3 stop=blocked?hit.getLocation():end;
            // A level arrow can cross a cart before its floor impact is within reach.
            // Test the swept segment up to the first obstacle, including existing rails.
            if(i>=2 && point.distanceToSqr(stop)<36){
                for(var cursor:BlockPos.betweenClosed(BlockPos.containing(point),BlockPos.containing(stop))){
                    var pos=cursor.immutable();
                    if(!AutoPlan.intersectsCart(point,stop,pos))continue;
                    Vec3 target=Vec3.atBottomCenterOf(pos).add(0,.0625,0);
                    boolean existing=state(pos).is(Blocks.RAIL);
                    int travel=AutoSpeed.CART.duration(AutoPlan.cartTravel(i,movement));
                    var turn=pan;
                    boolean turning=pos.equals(tracking) && phase.equals("cart") && turn!=null;
                    int remaining=turning?Math.max(0,turn.travel-(int)((System.nanoTime()-turn.start)/1_000_000L)):travel;
                    if((remaining+49)/50+(existing?0:1)>=i)continue;
                    if(!AutoPlan.cartReach(p.getEyePosition(),movement,target,p.blockInteractionRange(),remaining,existing)
                            || p.getBoundingBox().move(movement.scale((remaining+49)/50)).intersects(new AABB(pos)))continue;
                    var floor=pos.below();
                    if(!existing && (!state(pos).isAir() || slot(Items.RAIL)<0 ||
                            !state(floor).isFaceSturdy(world,floor,Direction.UP)))continue;
                    var top=clip(p.getEyePosition(),target.add(0,-.075,0),ClipContext.Fluid.NONE);
                    if(!top.getBlockPos().equals(floor) || top.getDirection()!=Direction.UP ||
                            top.getType()!=HitResult.Type.BLOCK)continue;
                    if(!pos.equals(tracking) && i<3)continue;
                    tracking=pos;
                    if(!prepare("cart",target,travel,true))return true;
                    tracking=null;
                    // Motion only anticipates the turn. Placement still requires actual reach and clearance.
                    if(!reachable(target) || p.getBoundingBox().intersects(new AABB(pos)))continue;
                    if(existing){
                        if(placeCart(pos)){arrow=null;return true;}
                        return false;
                    }
                    if(use(slot(Items.RAIL),top)){rail=pos;railUntil=now+Math.min(i-1,4);}
                    else arrow=null;
                    return true;
                }
            }
            if(blocked)break;
            point=end;velocity=AutoPlan.arrowStep(velocity);
        }
        stopCartView();
        return false;
    }
    private void stopCartView(){
        tracking=null;
        if(phase.equals("cart")){
            pan=null;pending=null;phase="";
        }
    }

    public static boolean keepCharging(Player player){
        var a=current;
        return a!=null && a.loading && player==a.p && a.setup!=null && player.tickCount<a.setupUntil
                && a.mc.gui.screen()==null && a.mc.isWindowActive() && Mirage.active(Modules.AUTO_XBOW)
                && player.getInventory().getSelectedSlot()==a.borrowed && player.getUsedItemHand()==HAND
                && player.getUseItem().is(Items.CROSSBOW)
                && player.getTicksUsingItem()<CrossbowItem.getChargeDuration(player.getUseItem(),player);
    }
    private int xbow(){
        for(int i=0;i<9;i++){
            var stack=p.getInventory().getItem(i);
            if(stack.is(Items.CROSSBOW) && CrossbowItem.isCharged(stack)
                    && !stack.get(DataComponents.CHARGED_PROJECTILES).contains(Items.FIREWORK_ROCKET))return i;
        }
        return -1;
    }
    private BlockPos fireSite(Vec3 from,Vec3 to){
        for(var pos:AutoPlan.fireCells(from,to,setup)){
            if(!reachable(Vec3.atCenterOf(pos)) || !state(pos).isAir() || new AABB(pos).intersects(p.getBoundingBox()))continue;
            if(state(pos.below()).isFaceSturdy(world,pos.below(),Direction.UP) && face(pos.below())!=null)return pos;
        }
        return null;
    }
    private void xbowStep(){
        if(!state(setup).is(Blocks.RAIL) || !lit && slot(Items.FLINT_AND_STEEL)<0
                || !cartPlaced && slot(Items.TNT_MINECART)<0){setup=null;return;}
        if(xbow()<0){
            if(loadAttempted || cartPlaced){setup=null;return;}
            loadAttempted=true;
            int index=slot(Items.CROSSBOW);
            if(index<0 || CrossbowItem.isCharged(p.getInventory().getItem(index))
                    || p.getProjectile(p.getInventory().getItem(index)).is(Items.FIREWORK_ROCKET)){
                setup=null;return;
            }
            select(index);
            mc.gameMode.useItem(p,HAND);
            loading=p.isUsingItem() && p.getUseItem().is(Items.CROSSBOW);
            if(!loading)setup=null;
            return;
        }
        var from=p.getEyePosition().add(0,-.1,0);
        Vec3 target=Vec3.atBottomCenterOf(setup).add(0,.45,0);
        if(!p.onGround()){
            var offset=AutoPlan.landing(p.getBoundingBox(),p.getDeltaMovement(),box->world.noCollision(p,box));
            if(offset==null){nextStep=p.tickCount+1;return;}
            from=from.add(offset);
            nextStep=p.tickCount+1;
            if(cartPlaced)return;
        }
        if(!cartPlaced){
            fire=fireSite(from,target);
            if(fire==null && !p.onGround())return;
            // A just-placed rail is commonly still under the cursor.
            if(fire!=null && !(mc.hitResult instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK
                    && hit.getBlockPos().equals(setup))
                    && !prepare("xbowCart",Vec3.atBottomCenterOf(setup).add(0,.0625,0),40,false))return;
            if(fire==null || !placeCart(setup)){setup=null;return;}
            cartPlaced=true;
            return;
        }
        Entity cart=null;
        for(var e:world.getEntities(p,new AABB(setup)))if(type(e).equals("tnt_minecart") && e.isAlive()){cart=e;break;}
        if(cart==null)return;
        target=cart.getBoundingBox().getCenter();
        if(!lit)fire=fireSite(from,target);
        var aimPoint=target.add(0,.115,0);
        if(fire==null || !AutoPlan.burnsBeforeImpact(from,target.add(0,.015,0),cart.getBoundingBox(),fire)
                || !reachable(target) || clip(from,target.add(0,.015,0),ClipContext.Fluid.NONE).getType()!=HitResult.Type.MISS){
            setup=null;return;
        }
        if(!lit){
            var top=clip(p.getEyePosition(),Vec3.atBottomCenterOf(fire).add(0,-.01,0),ClipContext.Fluid.NONE);
            if(top.getType()!=HitResult.Type.BLOCK || !top.getBlockPos().equals(fire.below()) || top.getDirection()!=Direction.UP
                    ){setup=null;return;}
            if(!prepare("light",top.getLocation(),40,false))return;
            if(!use(slot(Items.FLINT_AND_STEEL),top)){setup=null;return;}
            lit=true;
            // Start the return to the cart during the ignition wait. Revalidate before firing.
            prepare("shoot",aimPoint,40,false);
            nextStep=p.tickCount+AutoSpeed.XBOW.duration(MirageConfig.xbowDelay);
            return;
        }
        if(!state(fire).is(Blocks.FIRE) && !state(fire).is(Blocks.SOUL_FIRE)){setup=null;return;}
        if(!prepare("shoot",aimPoint,40,false))return;
        aim(aimPoint);
        select(xbow());
        mc.gameMode.useItem(p,HAND);
        setup=null;
    }
}
