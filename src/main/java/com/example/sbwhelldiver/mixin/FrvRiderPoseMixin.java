package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.entity.FrvEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LivingEntityRenderer.class, priority = 900)
public abstract class FrvRiderPoseMixin {
    @WrapOperation(
        method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V")
    )
    private void helldivers$poseFrvRider(EntityModel<?> entityModel, Entity entity, float swing, float amount,
                                        float age, float yaw, float pitch, Operation<Void> original,
                                        @Share("frvRiderPose") LocalRef<Runnable> restorePose) {
        original.call(entityModel, entity, swing, amount, age, yaw, pitch);
        if (!(entityModel instanceof PlayerModel<?> model) || !(entity instanceof LivingEntity rider)
            || !(rider.getVehicle() instanceof FrvEntity vehicle)) {
            return;
        }

        // TaCZ also uses this player model when drawing the first-person arms.
        restorePose.set(helldivers$capturePose(model.head, model.body, model.leftArm, model.rightArm,
            model.leftLeg, model.rightLeg, model.hat, model.jacket, model.leftSleeve, model.rightSleeve,
            model.leftPants, model.rightPants));
        float partial = Mth.clamp(age - rider.tickCount, 0f, 1f);
        if (vehicle.isGunner(rider)) {
            float elevation = (float) Math.toRadians(vehicle.gunAngles(partial).y);
            float reload = vehicle.gunReloadTime(partial);
            float reachCover = phase(reload, .24f, .63f, 1.14f, 1.65f)
                + phase(reload, 3.18f, 3.56f, 4.15f, 4.58f);
            float swapBox = phase(reload, 1.24f, 1.79f, 2.13f, 2.48f)
                + phase(reload, 2.50f, 2.78f, 3f, 3.38f);
            float rack = phase(reload, 4.24f, 4.44f, 4.58f, 4.93f);
            model.leftArm.setRotation(-1.26f + elevation - .48f * reachCover + .73f * swapBox - .18f * rack,
                .14f - .26f * reachCover + .14f * swapBox, -.18f - .32f * swapBox - .19f * rack);
            model.rightArm.setRotation(-1.26f + elevation - .58f * reachCover - .28f * rack,
                -.14f + .29f * reachCover + .24f * rack, .18f);
            model.leftLeg.setRotation(-.08f, .08f, .09f);
            model.rightLeg.setRotation(-.08f, -.08f, -.09f);
        } else {
            tuckArm(model.leftArm, 1);
            tuckArm(model.rightArm, -1);
            placeLeg(model.leftLeg, 1);
            placeLeg(model.rightLeg, -1);

            float lean = vehicle.passengerWindowLean(rider, partial);
            if (lean > 0f) {
                float side = vehicle.windowSide(rider);
                float bodyYaw = Mth.rotLerp(partial, rider.yBodyRotO, rider.yBodyRot);
                float relativeYaw = (vehicle.getYaw(partial) - bodyYaw) * Mth.DEG_TO_RAD;
                helldivers$windowPose(model, lean, Mth.cos(relativeYaw) * side,
                    -Mth.sin(relativeYaw) * side, yaw * Mth.DEG_TO_RAD, pitch * Mth.DEG_TO_RAD,
                    rider.getMainArm() == HumanoidArm.RIGHT);
            }
        }
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
    }

    @Inject(
        method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At("TAIL")
    )
    private void helldivers$restoreRiderPose(LivingEntity entity, float yaw, float partialTick,
                                            PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci,
                                            @Share("frvRiderPose") LocalRef<Runnable> restorePose) {
        Runnable restore = restorePose.get();
        if (restore != null) restore.run();
    }

    @Unique
    private static Runnable helldivers$capturePose(ModelPart... parts) {
        var poses = new PartPose[parts.length];
        var scales = new float[parts.length * 3];
        for (int i = 0; i < parts.length; i++) {
            ModelPart part = parts[i];
            poses[i] = part.storePose();
            scales[i * 3] = part.xScale;
            scales[i * 3 + 1] = part.yScale;
            scales[i * 3 + 2] = part.zScale;
        }
        return () -> {
            for (int i = 0; i < parts.length; i++) {
                ModelPart part = parts[i];
                part.loadPose(poses[i]);
                part.xScale = scales[i * 3];
                part.yScale = scales[i * 3 + 1];
                part.zScale = scales[i * 3 + 2];
            }
        };
    }

    @Unique
    private static void helldivers$windowPose(PlayerModel<?> model, float lean, float outwardX,
                                               float outwardZ, float headYaw, float headPitch, boolean rightHanded) {
        float leanAngle = 51f * Mth.DEG_TO_RAD * lean;
        float torsoYaw = Mth.clamp(headYaw * .45f, -.52f, .52f) * lean;
        var torso = new Quaternionf().rotationAxis(leanAngle, -outwardZ, 0f, outwardX).rotateY(torsoYaw);

        helldivers$rotateAroundHip(model.body, torso);
        helldivers$rotateAroundHip(model.head, torso);
        helldivers$rotateAroundHip(model.leftArm, torso);
        helldivers$rotateAroundHip(model.rightArm, torso);
        var angles = torso.getEulerAnglesZYX(new Vector3f());
        model.body.setRotation(angles.x, angles.y, angles.z);

        // Keep the head level and let each shoulder carry its side of the two-handed grip.
        helldivers$aimArm(model.rightArm, lean, headYaw, headPitch, rightHanded, -1);
        helldivers$aimArm(model.leftArm, lean, headYaw, headPitch, !rightHanded, 1);
        model.leftLeg.zRot -= .12f * lean * outwardX;
        model.rightLeg.zRot -= .12f * lean * outwardX;
    }

    @Unique
    private static void helldivers$rotateAroundHip(ModelPart part, Quaternionf torso) {
        float hip = 11.64f;
        var p = torso.transform(new Vector3f(part.x, part.y - hip, part.z));
        part.setPos(p.x, p.y + hip, p.z);
    }

    @Unique
    private static void helldivers$aimArm(ModelPart arm, float lean, float yaw, float pitch,
                                           boolean triggerHand, int side) {
        float forward = -Mth.HALF_PI + pitch + (triggerHand ? .10f : .26f);
        float inward = yaw + side * (triggerHand ? -.14f : -.42f);
        arm.setRotation(Mth.lerp(lean, arm.xRot, forward), Mth.lerp(lean, arm.yRot, inward),
            Mth.lerp(lean, arm.zRot, side * -.10f));
    }

    private static float phase(float time, float start, float peak, float hold, float end) {
        float blend = Mth.clamp(Math.min((time - start) / (peak - start), (end - time) / (end - hold)), 0f, 1f);
        return blend * blend * (3f - 2f * blend);
    }

    private static void tuckArm(ModelPart arm, int side) {
        arm.x = side * 4.4f;
        arm.setRotation(-.851f, side * .340f, side * .285f);
    }

    private static void placeLeg(ModelPart leg, int side) {
        leg.y = 11.64f;
        leg.setRotation(-1.711f, side * .199f, side * -.0085f);
    }
}

