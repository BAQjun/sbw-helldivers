package com.example.sbwhelldiver.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleMotionUtils;
import com.atsuishio.superbwarfare.tools.OBB;
import com.example.sbwhelldiver.entity.FrvEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = VehicleMotionUtils.class, remap = false)
abstract class FrvBlockCollisionMixin {
    @ModifyVariable(
            method = "resolveObbWorldCollision(Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;"
                    + "Lnet/minecraft/world/phys/Vec3;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private static List<OBB> helldivers$useFrvChassisAndWheels(List<OBB> boxes, VehicleEntity vehicle, Vec3 movement) {
        if (!(vehicle instanceof FrvEntity) || boxes.size() != 1) return boxes;

        OBB chassis = vehicle.getCollisionOBB();
        List<OBB> allBoxes = vehicle.getOBBs();
        if (chassis == null || allBoxes.isEmpty()) return boxes;

        OBB probe = boxes.get(0);
        if (probe == chassis) return allBoxes;

        // The step-up and step-down probes are translated copies of the chassis.
        // Apply the same translation to the wheels before running the shared solver.
        Vec3 offset = new Vec3(probe.center.x - chassis.center.x, probe.center.y - chassis.center.y,
                probe.center.z - chassis.center.z);
        List<OBB> moved = new ArrayList<>(allBoxes.size());
        for (OBB box : allBoxes) moved.add(box == chassis ? probe : box.move(offset));
        return moved;
    }
}
