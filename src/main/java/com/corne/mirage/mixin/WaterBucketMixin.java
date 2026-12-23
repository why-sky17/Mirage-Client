package com.corne.mirage.mixin;

import com.corne.mirage.feature.PlacedWater;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BucketItem.class)
public abstract class WaterBucketMixin {
    @Shadow @Final private Fluid content;

    @Inject(method="emptyContents",at=@At("RETURN"))
    private void mirage$placedWater(LivingEntity user,Level level,BlockPos pos,BlockHitResult hit,
                                    CallbackInfoReturnable<Boolean> result){
        if(user instanceof LocalPlayer && content==Fluids.WATER && result.getReturnValueZ())
            PlacedWater.record(level,pos);
    }
}
