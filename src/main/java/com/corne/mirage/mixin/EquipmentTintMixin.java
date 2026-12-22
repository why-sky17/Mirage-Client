package com.corne.mirage.mixin;

import com.corne.mirage.render.Chams;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EquipmentLayerRenderer.class)
public abstract class EquipmentTintMixin {
	@ModifyExpressionValue(method="renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;"
			+"Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;"
			+"Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;"
			+"Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V",at=@At(value="INVOKE",
			target="Lnet/minecraft/client/renderer/entity/layers/EquipmentLayerRenderer;getColorForLayer(Lnet/minecraft/client/resources/model/EquipmentClientInfo$Layer;I)I"))
	private int mirage$equipmentTint(int original,@Local(argsOnly=true,ordinal=0) Object state){
		if(original==0 || !(state instanceof Chams.ColorState model) || model.mirage$color()==-1)return original;
		return ARGB.multiply(original,model.mirage$color());
	}
}
