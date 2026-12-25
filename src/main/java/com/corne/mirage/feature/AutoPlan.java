package com.corne.mirage.feature;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class AutoPlan {
    private AutoPlan(){}
    public static int detonationSlot(boolean requireTotem,boolean offhandTotem,int totem,int plain){
        if(!requireTotem)return plain;
        return totem>=0?totem:offhandTotem?plain:-1;
    }
    public static boolean shields(BlockPos anchor,BlockPos cover,Vec3 feet,AABB player){
        var box=new AABB(cover);
        return !box.intersects(player) && box.clip(Vec3.atCenterOf(anchor),feet.add(0,.35,0)).isPresent();
    }
    public static double crystalDamage(double distance,double seen,net.minecraft.world.Difficulty difficulty,
            double armor,double toughness,int protection,int resistance){
        return blastDamage(6,distance,seen,difficulty,armor,toughness,protection,resistance);
    }

    // Vanilla MinecartTNT uses 4 + random * 1.5 * min(arrow speed, 5).
    // Predict the midpoint of the unknown server roll, not a guaranteed bound.
    public static double cartPower(double speed){return 4+.75*Math.min(5,speed);}
    public record CartScore(double enemy,double self){
        public boolean beats(CartScore other){
            if(other==null)return true;
            if((enemy>0)!=(other.enemy>0))return enemy>0;
            double advantage=enemy-self, previous=other.enemy-other.self;
            if(Math.abs(advantage-previous)>1e-6)return advantage>previous;
            return self<other.self;
        }
    }
    public static boolean deadly(double damage,double health,double absorption){
        return damage>=health+absorption;
    }
    public static double blastDamage(double power,double distance,double seen,net.minecraft.world.Difficulty difficulty,
            double armor,double toughness,int protection,int resistance){
        if(distance>2*power)return 0;
        double impact=(1-distance/(2*power))*seen;
        double raw=7*power*(impact*impact+impact)+1;
        double damage=switch(difficulty){
            case PEACEFUL -> 0;
            case EASY -> Math.min(raw,raw*.5+1);
            case NORMAL -> raw;
            case HARD -> raw*1.5;
        };
        double effective=Math.min(20,Math.max(armor*.2,armor-damage/(2+toughness*.25)));
        return damage*(1-effective/25)*(1-Math.min(20,protection)/25d)*Math.max(0,1-.2*resistance);
    }
    public static float travel(long ms,int duration){
        if(duration<=0 || ms>=duration)return 1;
        if(ms<=0)return 0;
        double t=(double)ms/duration;
        return (float)(t*t*t*(10+t*(-15+6*t)));
    }
    // Remote player velocity can lag knockback. Use the last observed horizontal step
    // for the turn only, ignoring large corrections and keeping the floor at foot level.
    static int ping(net.minecraft.client.player.LocalPlayer player){
        var info=player.connection.getPlayerInfo(player.getUUID());
        return info==null?0:Math.clamp(info.getLatency(),0,500);
    }
    // A cart spawn needs a round trip and some headroom for server scheduling.
    public static int cartSpawnWait(int pingMs){return 8+2*latencyTicks(pingMs);}
    public static boolean pendingCrystal(BlockPos pending,BlockPos base,int now,int until){
        return pending!=null && now<=until && pending.equals(base.above());
    }
    public static int latencyTicks(int ms){return (Math.clamp(ms,0,500)+49)/50;}
    public static int drainScan(int ms){return Math.max(1,4-(Math.clamp(ms,0,500)+24)/25);}
    public static int drainTurn(int ms){return Math.max(40,105-Math.clamp(ms,0,500));}
    public static Vec3 leadMotion(Vec3 step,int ms,int turnTicks,double limit){
        // Use the observed horizontal step. Ignore teleports and bound stale motion.
        double speed=Math.sqrt(step.horizontalDistanceSqr());
        if(speed<.001 || speed>1)return Vec3.ZERO;
        double ticks=Math.min(3,Math.clamp(ms,0,500)/50.0+turnTicks);
        return new Vec3(step.x,0,step.z).scale(Math.min(ticks,limit/speed));
    }
    // Include the block below airborne feet, but not adjacent water outside the footprint.
    public static boolean wetFeet(AABB bounds,java.util.function.Predicate<BlockPos> water){
        var min=BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ);
        var max=BlockPos.containing(Math.nextDown(bounds.maxX),bounds.minY,Math.nextDown(bounds.maxZ));
        for(var pos:BlockPos.betweenClosed(min.below(),max)){
            if(water.test(pos))return true;
        }
        return false;
    }
    public static boolean webCell(AABB bounds,BlockPos pos){
        return bounds.intersects(new AABB(pos));
    }
    public static boolean clearCorner(Vec3 eye,Vec3 point,AABB target){
        var box=target.inflate(.01);
        return !box.contains(eye) && !box.contains(point) && box.clip(eye,point).isEmpty();
    }
    // BowItem.releaseUsing rejects power below 0.1. Use vanilla's charge curve.
    public static boolean needsDraw(boolean enabled,int ticks){
        return enabled && net.minecraft.world.item.BowItem.getPowerForTime(ticks)<0.1D;
    }

    // Reserve a tick each for the rail and cart. Leave slack for tick jitter.
    // A server-spawned arrow is already in flight when it appears locally.
    // Release and subsequent placements travel the same outbound path. Count
    // the missing flight ticks once, bounded by one round trip, never twice.
    public static int cartLag(int pingMs,int sinceRelease,int localAge){
        int unseen=Math.max(0,sinceRelease-localAge);
        return Math.min(unseen,latencyTicks(pingMs));
    }
    public static boolean cartFits(int left,boolean existing,int lag){
        // Keep the normal spare tick unless network delay has consumed it.
        // Never combine rail and cart placement into a single tick.
        return left>=(existing?1:2)+(lag>0?0:1);
    }
    public static int cartTravel(int flightTicks){return Math.clamp((flightTicks-2)*50-12,0,125);}
    public static int cartTravel(int flightTicks,Vec3 movement){
        // Keep the longer turn at rest. Sprinting leaves less time before the rail leaves reach.
        double speed=Math.sqrt(movement.horizontalDistanceSqr());
        return Math.min(cartTravel(flightTicks),Math.clamp((int)Math.round(125-300*speed),38,125));
    }
    // Send the cart at least one full tick before the tick containing impact.
    // The rail takes its own tick unless it is already present.
    public static int cartTurnBudget(int flightTicks,boolean existing){
        return Math.max(0,(flightTicks-(existing?2:3))*50-12);
    }
    public static boolean cartReach(Vec3 eye,Vec3 movement,Vec3 target,double reach,int turnMs,boolean existing){
        int ticks=(turnMs+49)/50;
        Vec3 atRail=eye.add(movement.scale(ticks));
        return atRail.distanceToSqr(target)<=reach*reach
                && (existing || atRail.add(movement).distanceToSqr(target)<=reach*reach);
    }
    public static boolean intersectsCart(Vec3 from,Vec3 to,BlockPos rail){
        var base=Vec3.atBottomCenterOf(rail);
        var bounds=new AABB(base.x-.49,base.y+.0625,base.z-.49,
                base.x+.49,base.y+.7625,base.z+.49);
        return bounds.contains(from) || bounds.clip(from,to).isPresent();
    }
    public static Vec3 arrowStep(Vec3 velocity){
        return velocity.scale(.99).add(0,-.05,0);
    }
    // Estimate a normal jump only. Recheck the real position once grounded.
    public static Vec3 landing(AABB body,Vec3 motion,java.util.function.Predicate<AABB> clear){
        Vec3 start=body.getCenter();
        for(int i=0;i<24;i++){
            AABB across=body.move(motion.x,0,motion.z);
            if(!clear.test(across))return null;
            body=across.move(0,motion.y,0);
            if(!clear.test(body)){
                if(motion.y>=0)return null;
                double low=motion.y,high=0;
                for(int j=0;j<10;j++){
                    double mid=(low+high)*.5;
                    if(clear.test(across.move(0,mid,0)))high=mid;else low=mid;
                }
                return across.getCenter().add(0,high,0).subtract(start);
            }
            motion=new Vec3(motion.x*.91,(motion.y-.08)*.98,motion.z*.91);
        }
        return null;
    }
    public static boolean burnsBeforeImpact(Vec3 from,Vec3 target,AABB cart,BlockPos fire){
        var contact=cart.clip(from,target);
        return contact.isPresent() && crossesFire(from,contact.get(),fire);
    }
    public static boolean crossesFire(Vec3 from,Vec3 to,BlockPos fire){
        return new AABB(fire).deflate(.04).clip(from,to).isPresent();
    }
    // Visit potential fire blocks in order from the cart back towards the shooter.
    public static List<BlockPos> fireCells(Vec3 from,Vec3 to,BlockPos cart){
        var cells=new ArrayList<BlockPos>();
        for(int i=1;i<40;i++){
            var pos=BlockPos.containing(to.lerp(from,i/40d));
            if(!pos.equals(cart) && !cells.contains(pos) && crossesFire(from,to,pos))cells.add(pos);
        }
        return cells;
    }
}
