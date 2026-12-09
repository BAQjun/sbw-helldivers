package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.example.sbwhelldiver.entity.FrvEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Function;

@Mixin(PlayerList.class)
public abstract class FrvLoginSeatMixin {
    @WrapOperation(
        method = "placeNewPlayer",
        at = @At(value = "INVOKE",
                 target = "Lnet/minecraft/server/level/ServerPlayer;startRiding(Lnet/minecraft/world/entity/Entity;Z)Z")
    )
    private boolean helldivers$restoreFrvSeat(ServerPlayer player, Entity vehicle, boolean force,
                                             Operation<Boolean> original) {
        if (!(vehicle instanceof FrvEntity frv)
                || !player.getPersistentData().contains(VehicleEntity.TAG_SEAT_INDEX, Tag.TAG_INT)) {
            return original.call(player, vehicle, force);
        }

        int seat = frv.getTagSeatIndex(player);
        if (seat < 0 || seat >= frv.getMaxPassengers() || frv.getNthEntity(seat) != null) {
            return original.call(player, vehicle, force);
        }

        // SBW would otherwise choose the first empty seat and replace the saved index.
        Function<Entity, Integer> previous = frv.getEntityIndexOverride();
        frv.setEntityIndexOverride(passenger -> {
            if (passenger == player) {
                return seat;
            }
            return previous == null ? -1 : previous.apply(passenger);
        });
        try {
            return original.call(player, vehicle, force);
        } finally {
            frv.setEntityIndexOverride(previous);
        }
    }
}
