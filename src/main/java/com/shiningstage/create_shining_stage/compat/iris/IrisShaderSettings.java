package com.shiningstage.create_shining_stage.compat.iris;

import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;

/** Queried only by the Iris-gated Sodium shader mixins. */
public final class IrisShaderSettings {
    private IrisShaderSettings() {}

    public static boolean usesExtendedVertexFormat(Object vertexType) {
        return vertexType.getClass().getName()
            .equals("net.irisshaders.iris.vertices.sodium.terrain.XHFPModelVertexType");
    }

    public static boolean shouldUseSeparateAo() {
        return WorldRenderingSettings.INSTANCE.shouldUseSeparateAo();
    }

    public static boolean shouldDisableDirectionalShading() {
        return WorldRenderingSettings.INSTANCE.shouldDisableDirectionalShading();
    }
}
