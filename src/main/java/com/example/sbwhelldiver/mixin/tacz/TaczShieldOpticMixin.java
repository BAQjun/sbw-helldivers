package com.example.sbwhelldiver.mixin.tacz;

import com.example.sbwhelldiver.client.BallisticShieldVisual;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.EnumMap;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.model.BedrockGunModel", remap = false)
public abstract class TaczShieldOpticMixin {
    @WrapOperation(
        method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V",
        at = @At(value = "INVOKE", target = "Ljava/util/EnumMap;put(Ljava/lang/Enum;Ljava/lang/Object;)Ljava/lang/Object;"),
        require = 0
    )
    private Object helldivers$useShieldSight(EnumMap<?, ?> attachments, Enum<?> type, Object item,
                                            Operation<Object> original, PoseStack pose, ItemStack gun, ItemDisplayContext context) {
        // TaCZ uses this map for both native and accelerated optic rendering, including P90's built-in sight.
        if (type == AttachmentType.SCOPE && context.firstPerson() && BallisticShieldVisual.shieldSight()) {
            return original.call(attachments, type, ItemStack.EMPTY);
        }
        return original.call(attachments, type, item);
    }
}
