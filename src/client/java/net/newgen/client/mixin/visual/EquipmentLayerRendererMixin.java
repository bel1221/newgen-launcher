package net.newgen.client.mixin.visual;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.newgen.client.mods.visual.HitColorMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hit Colour on armour and elytra. Vanilla draws worn equipment (HumanoidArmorLayer, WingsLayer, horse/wolf armour all
 * go through here) with OverlayTexture.NO_OVERLAY and a render type whose shader has the NO_OVERLAY define, so the hurt
 * tint never reaches it. While the wearer is hurt (and the option is on), the base layers use the entity cutout render
 * type (same texture, cutout, no cull, the same view-offset layering as armour; its shader reads the overlay) with the
 * wearer's own overlay. Trims and the enchantment glint keep their own render types, untinted.
 * Render thread only, so one static for "this call's overlay" is enough.
 */
@Mixin(EquipmentLayerRenderer.class)
public class EquipmentLayerRendererMixin {
	@Unique
	private static int newgen$overlay = OverlayTexture.NO_OVERLAY;

	@Inject(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V", at = @At("HEAD"))
	private void newgen$hurtOverlay(EquipmentClientInfo.LayerType type, ResourceKey<EquipmentAsset> asset, Model<?> model, Object state,
			ItemStack stack, PoseStack pose, SubmitNodeCollector collector, int light, Identifier texture, int outline, int order, CallbackInfo ci) {
		newgen$overlay = HitColorMod.I.equipmentOverlay(state);
	}

	@WrapOperation(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCull(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
	private RenderType newgen$hurtRenderType(Identifier texture, Operation<RenderType> original) {
		return newgen$overlay != OverlayTexture.NO_OVERLAY ? RenderTypes.entityCutoutNoCullZOffset(texture) : original.call(texture);
	}

	// ordinal 0 is the base layers' submitModel (1 is the glint, 2 the trim); argument 5 is the overlay.
	@ModifyArg(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V", index = 5, at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V"))
	private int newgen$overlayArg(int overlay) {
		return newgen$overlay != OverlayTexture.NO_OVERLAY ? newgen$overlay : overlay;
	}
}
