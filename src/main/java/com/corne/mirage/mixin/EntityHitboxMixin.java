package com.corne.mirage.mixin;

import com.corne.mirage.feature.Combat;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Expand the selection box only for the local player's crosshair ray. */
@Mixin(ProjectileUtil.class)
public abstract class EntityHitboxMixin {
	@WrapOperation(method="getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;"
			+"Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)"
			+"Lnet/minecraft/world/phys/EntityHitResult;", at=@At(value="INVOKE",
			target="Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
	private static AABB mirage$hitbox(Entity target,Operation<AABB> original,@Local(argsOnly=true) Entity viewer){
		AABB box=original.call(target);
		return viewer==Minecraft.getInstance().player?Combat.pickBox(target,box):box;
	}
}
