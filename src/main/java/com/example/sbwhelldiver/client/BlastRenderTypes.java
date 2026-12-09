package com.example.sbwhelldiver.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

final class BlastRenderTypes extends RenderType {
    static final RenderType GROUND_LIGHT = create("sbw_blast_ground_light", DefaultVertexFormat.POSITION_COLOR,
        VertexFormat.Mode.QUADS, 65536, false, false, CompositeState.builder()
            .setShaderState(POSITION_COLOR_SHADER)
            .setTransparencyState(LIGHTNING_TRANSPARENCY)
            .setDepthTestState(LEQUAL_DEPTH_TEST)
            .setCullState(NO_CULL)
            .setWriteMaskState(COLOR_WRITE)
            .createCompositeState(false));

    private BlastRenderTypes() {
        super("unused", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 256, false, false,
            () -> {}, () -> {});
    }
}
