package com.example.sbwhelldiver.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;

final class MachineRenderTypes extends RenderType {
    private static final Function<ResourceLocation, RenderType> DISPLAY = Util.memoize(texture ->
        cutout("sbw_tactical_terminal_display", texture, false));
    private static final Function<ResourceLocation, RenderType> BLOCK_ENTITY = Util.memoize(texture ->
        cutout("sbw_sample_machine", texture, true));

    private MachineRenderTypes() {
        super("unused", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, false, () -> {}, () -> {});
    }

    private static RenderType cutout(String name, ResourceLocation texture, boolean outline) {
        // Affects-crumbling stays false so mining cannot replay a dense mesh through the decal consumer.
        return create(name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, outline ? 1536 : 256, false, false,
            CompositeState.builder()
                .setShaderState(RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER)
                .setTextureState(new TextureStateShard(texture, false, false))
                .setCullState(NO_CULL)
                .setLightmapState(LIGHTMAP)
                .setOverlayState(OVERLAY)
                .createCompositeState(outline));
    }

    static RenderType display(ResourceLocation texture) {
        return DISPLAY.apply(texture);
    }

    static RenderType blockEntity(ResourceLocation texture) {
        return BLOCK_ENTITY.apply(texture);
    }
}
