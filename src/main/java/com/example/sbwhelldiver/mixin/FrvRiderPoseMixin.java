package com.example.sbwhelldiver.mixin;

import com.example.sbwhelldiver.entity.FrvEntity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PlayerModel.class, priority = 900)
public abstract class FrvRiderPoseMixin {
    @Unique private PartPose helldivers$cabinHead;
    @Unique private PartPose helldivers$cabinBody;
    @Unique private PartPose helldivers$cabinLeftArm;
    @Unique private PartPose helldivers$cabinRightArm;
    @Unique private PartPose helldivers$cabinLeftLeg;
    @Unique private PartPose helldivers$cabinRightLeg;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void helldivers$restoreCabinPose(LivingEntity entity, float swing, float amount, float age,
                                              float yaw, float pitch, CallbackInfo ci) {
        if (helldivers$cabinBody == null) return;
        PlayerModel<?> model = (PlayerModel<?>) (Object) this;
        model.head.loadPose(helldivers$cabinHead);
        model.body.loadPose(helldivers$cabinBody);
        model.leftArm.loadPose(helldivers$cabinLeftArm);
        model.rightArm.loadPose(helldivers$cabinRightArm);
        model.leftLeg.loadPose(helldivers$cabinLeftLeg);
        model.rightLeg.loadPose(helldivers$cabinRightLeg);
        helldivers$cabinBody = null;
    }

    @Unique
    private void helldivers$saveCabinPose(PlayerModel<?> model) {
        helldivers$cabinHead = model.head.storePose();
        helldivers$cabinBody = model.body.storePose();
        helldivers$cabinLeftArm = model.leftArm.storePose();
        helldivers$cabinRightArm = model.rightArm.storePose();
        helldivers$cabinLeftLeg = model.leftLeg.storePose();
        helldivers$cabinRightLeg = model.rightLeg.storePose();
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void helldivers$poseFrvRider(LivingEntity entity, float swing, float amount, float age,
                                         float yaw, float pitch, CallbackInfo ci) {
        if (!(entity.getVehicle() instanceof FrvEntity vehicle)) {
            return;
        }

        PlayerModel<?> model = (PlayerModel<?>) (Object) this;
        float partial = Mth.clamp(age - entity.tickCount, 0f, 1f);
        helldivers$saveCabinPose(model);
        if (vehicle.isGunner(entity)) {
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

            float lean = vehicle.passengerWindowLean(entity, partial);
            if (lean > 0f) {
                float side = vehicle.windowSide(entity);
                float bodyYaw = Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
                float relativeYaw = (vehicle.getYaw(partial) - bodyYaw) * Mth.DEG_TO_RAD;
                helldivers$windowPose(model, lean, Mth.cos(relativeYaw) * side,
                    -Mth.sin(relativeYaw) * side, yaw * Mth.DEG_TO_RAD, pitch * Mth.DEG_TO_RAD,
                    entity.getMainArm() == HumanoidArm.RIGHT);
            }
        }
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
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

