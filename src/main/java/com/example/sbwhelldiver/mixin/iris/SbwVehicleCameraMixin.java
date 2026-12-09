package com.example.sbwhelldiver.mixin.iris;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Applies the Forge SBW camera patch after the upstream renderer mixin has merged. */
@Mixin(GameRenderer.class)
public abstract class SbwVehicleCameraMixin {}
