package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.BallisticShieldVisual;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.model.BedrockAttachmentModel", remap = false)
public abstract class TaczShieldOpticMixin {
    @ModifyExpressionValue(
        method = {
            "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;II)V",
            "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFLnet/minecraft/client/renderer/MultiBufferSource;)V"
        },
        at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemDisplayContext;firstPerson()Z"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemDisplayContext;m_269069_()Z")
        },
        require = 0
    )
    private boolean helldivers$useShieldSight(boolean renderFirstPersonLens, ItemStack attachment) {
        // Use TaCZ's geometry pass for the scope body and ocular ring, at the original attachment transform.
        if (renderFirstPersonLens && attachment != null && attachment.getItem() instanceof IAttachment optic
            && optic.getType(attachment) == AttachmentType.SCOPE && BallisticShieldVisual.shieldSight()) {
            return false;
        }
        return renderFirstPersonLens;
    }
}
