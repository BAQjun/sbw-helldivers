package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.init.ModItems;
import com.atsuishio.superbwarfare.recipe.VehicleResetRecipe;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.BlockItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static com.example.sbwhelldiver.ModKt.MOD_ID;

@Mixin(value = VehicleResetRecipe.class, remap = false)
abstract class VehicleResetRecipeMixin {
    @Inject(method = "matches(Lnet/minecraft/world/inventory/CraftingContainer;Lnet/minecraft/world/level/Level;)Z",
            at = @At("HEAD"), cancellable = true)
    private void helldivers$rejectResetInput(CraftingContainer input, Level level, CallbackInfoReturnable<Boolean> callback) {
        if (helldivers$containsProtectedVehicle(input)) callback.setReturnValue(false);
    }

    @Inject(method = "assemble(Lnet/minecraft/world/inventory/CraftingContainer;Lnet/minecraft/core/RegistryAccess;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true)
    private void helldivers$rejectResetOutput(CraftingContainer input, RegistryAccess registries,
                                             CallbackInfoReturnable<ItemStack> callback) {
        if (helldivers$containsProtectedVehicle(input)) callback.setReturnValue(ItemStack.EMPTY);
    }

    @Unique
    private static boolean helldivers$containsProtectedVehicle(CraftingContainer input) {
        for (int slot = 0; slot < input.getContainerSize(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (!stack.is(ModItems.CONTAINER.get())) continue;
            CompoundTag tag = BlockItem.getBlockEntityData(stack);
            if (tag == null) continue;
            ResourceLocation entityId = ResourceLocation.tryParse(tag.getString("EntityType"));
            if (entityId != null && MOD_ID.equals(entityId.getNamespace())) return true;
        }
        return false;
    }
}
