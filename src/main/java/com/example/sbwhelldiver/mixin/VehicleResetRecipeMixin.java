package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.init.ModItems;
import com.atsuishio.superbwarfare.recipe.VehicleResetRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.CraftingInput;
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
    @Inject(method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/world/level/Level;)Z",
            at = @At("HEAD"), cancellable = true)
    private void helldivers$rejectResetInput(CraftingInput input, Level level, CallbackInfoReturnable<Boolean> callback) {
        if (helldivers$containsProtectedVehicle(input)) callback.setReturnValue(false);
    }

    @Inject(method = "assemble(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true)
    private void helldivers$rejectResetOutput(CraftingInput input, HolderLookup.Provider registries,
                                             CallbackInfoReturnable<ItemStack> callback) {
        if (helldivers$containsProtectedVehicle(input)) callback.setReturnValue(ItemStack.EMPTY);
    }

    @Unique
    private static boolean helldivers$containsProtectedVehicle(CraftingInput input) {
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (!stack.is(ModItems.CONTAINER.get())) continue;
            CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
            CompoundTag tag = data == null ? null : data.copyTag();
            if (tag == null) continue;
            ResourceLocation entityId = ResourceLocation.tryParse(tag.getString("EntityType"));
            if (entityId != null && MOD_ID.equals(entityId.getNamespace())) return true;
        }
        return false;
    }
}
