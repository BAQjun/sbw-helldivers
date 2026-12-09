package com.example.sbwhelldiver.client;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.util.Annotations;

public final class SbwVehicleCameraCompatPlugin implements IMixinConfigPlugin {
    private static final String SBW_MIXIN = "com.atsuishio.superbwarfare.mixins.GameRendererMixin";
    private static final String SBW_VEHICLE = "com/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity";
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String HANDLER_DESC =
            "(FJLcom/mojang/blaze3d/vertex/PoseStack;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V";

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (!mixinClassName.endsWith(".SbwVehicleCameraMixin")) return;

        // Forge SBW applies its vehicle transform without a separate PoseStack layer.
        // Guard only its vehicle branch, after Mixin has merged the renamed SBW handler.
        for (MethodNode method : targetClass.methods) {
            if (!method.name.endsWith("superbWarfare$renderWorld") || !method.desc.equals(HANDLER_DESC)) continue;
            var merged = Annotations.get(method.visibleAnnotations, MERGED);
            if (merged == null || !SBW_MIXIN.equals(Annotations.getValue(merged, "mixin"))) continue;

            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.INSTANCEOF
                        && type.desc.equals(SBW_VEHICLE)) {
                    method.instructions.set(type, new MethodInsnNode(Opcodes.INVOKESTATIC,
                            "com/example/sbwhelldiver/client/ShaderPackCompat", "allowsSbwVehicleCameraTransform",
                            "(Ljava/lang/Object;)Z", false));
                    return;
                }
            }
        }
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return true; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName,
                                   IMixinInfo mixinInfo) {}
}
