package com.corne.mirage.render;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;

/** Local to the second pass. Keep one sample per world tick even when rendered many times. */
public final class PlayerMotion {
	private long last=Long.MIN_VALUE;
	private double x,z;
	private float head,neck,previousHead,previousNeck,speed,previousSpeed,phase;

	// An occluded player can retain a stale torso opposite the current look direction.
	// Ease the neck to neutral before the +/-180 seam and let the body follow the gaze.
	private static float neckTarget(float yaw,float torso){
		float delta=Mth.wrapDegrees(yaw-torso);
		float weight=Mth.clamp((115f-Math.abs(delta))/30f,0f,1f);
		return Mth.clamp(delta,-85f,85f)*weight;
	}
	private boolean fallback;
	private float sourcePhase;

	public void apply(LivingEntityRenderState s,long tick,float partial,double px,double pz,float yaw,float torso){
		apply(s,tick,partial,px,pz,yaw,torso,s.walkAnimationPos,s.walkAnimationSpeed);
	}

	// Compare tick endpoints, never interpolated frames of the same frozen animation.
	public void apply(LivingEntityRenderState s,long tick,float partial,double px,double pz,float yaw,float torso,
			float walkEnd,float walkSpeed){
		double distance=Math.hypot(px-x,pz-z);
		if(last==Long.MIN_VALUE || tick<last || tick-last>2 || distance>3){
			last=tick; x=px; z=pz;
			head=previousHead=yaw;
			neck=previousNeck=neckTarget(yaw,torso);
			phase=sourcePhase=walkEnd;
			speed=previousSpeed=walkSpeed;
			fallback=false;
		} else if(tick!=last){
			previousHead=head;previousNeck=neck;
			head+=Mth.clamp(Mth.wrapDegrees(yaw-head),-40f,40f);
			neck+=Mth.clamp(neckTarget(yaw,torso)-neck,-24f,24f);
			previousSpeed=speed;
			speed+=.4f*(Math.min(1f,(float)distance*4)-speed);
			boolean advancing=Math.abs(walkEnd-sourcePhase)>.001f;
			if(!advancing || distance>.01 && walkSpeed<.01f)fallback=true;
			if(advancing && walkSpeed>.04f)fallback=false;
			sourcePhase=walkEnd;
			if(fallback)phase+=speed;
			else phase=walkEnd;
			x=px;z=pz;last=tick;
		}
		// Interpolate the bounded relative pose directly. Never wrap a per-frame difference.
		s.yRot=Mth.lerp(partial,previousNeck,neck);
		s.bodyRot=Mth.lerp(partial,previousHead,head)-s.yRot;
		if(fallback){
			s.walkAnimationSpeed=Mth.lerp(partial,previousSpeed,speed);
			s.walkAnimationPos=phase-speed*(1-partial);
			s.wornHeadAnimationPos=s.walkAnimationPos;
		}
	}
}
