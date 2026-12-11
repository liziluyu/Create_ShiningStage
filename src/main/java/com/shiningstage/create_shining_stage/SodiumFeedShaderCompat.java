package com.shiningstage.create_shining_stage;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;

/** Feed-only bridge into Sodium's renderer without adding Sodium to the compile/runtime dependencies. */
public final class SodiumFeedShaderCompat {
    private static final ThreadLocal<Boolean> REENTERING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<ShaderPatch> PATCH = new ThreadLocal<>();
    private static final Map<Object, Map<Object, Map<ShaderFlags, ShaderVariant>>> VARIANTS =
        new WeakHashMap<>();

    private SodiumFeedShaderCompat() {
    }

    public static Object compileFeedProgram(Object renderer, Object options) {
        if (REENTERING.get()) return null;
        WorldRenderingSettings settings = WorldRenderingSettings.INSTANCE;
        Object vertexType = invoke(options, "vertexType");
        boolean irisVertexEncoding = vertexType.getClass().getName()
            .equals("net.irisshaders.iris.vertices.sodium.terrain.XHFPModelVertexType");
        Object pass = invoke(options, "pass");
        boolean fixedAlphaCutoff = irisVertexEncoding && Boolean.TRUE.equals(invoke(pass, "supportsFragmentDiscard"));
        ShaderFlags flags = new ShaderFlags(settings.shouldUseSeparateAo(),
            settings.shouldDisableDirectionalShading(), irisVertexEncoding, fixedAlphaCutoff);
        if (!flags.separateAo && !flags.directionalShading && !flags.irisVertexEncoding) return null;

        ShaderVariant variant = variant(renderer, options, flags);
        Map<?, ?> programs = programs(renderer);
        Object cached = programs.get(variant.options);
        if (cached != null) return cached;

        ShaderPatch previous = PATCH.get();
        REENTERING.set(true);
        PATCH.set(new ShaderPatch(flags));
        try {
            Method compile = findMethod(renderer.getClass(), "compileProgram", options.getClass());
            compile.setAccessible(true);
            return compile.invoke(renderer, variant.options);
        } catch (ReflectiveOperationException exception) {
            Throwable cause = exception instanceof java.lang.reflect.InvocationTargetException invocation
                ? invocation.getCause() : exception;
            throw new IllegalStateException("Unable to compile Sodium's feed-compatible chunk shader", cause);
        } finally {
            REENTERING.remove();
            if (previous == null) PATCH.remove();
            else PATCH.set(previous);
        }
    }

    public static String patchShaderSource(String path, String source) {
        ShaderPatch patch = PATCH.get();
        if (patch == null || !path.startsWith("blocks/block_layer_opaque.")) return source;

        String patched = source;
        if (path.endsWith(".vsh")) {
            patched = patched.replace("out vec4 v_Color;", "out vec4 v_Color;\nout vec3 v_CssWorldPos;");
            if (patch.flags.irisVertexEncoding) {
                patched = patched.replace("    _vert_init();",
                    "    _vert_init();\n"
                    + "    _vert_tex_light_coord = clamp(_vert_tex_light_coord * 256.0,\n"
                    + "        vec2(8.0), vec2(248.0)) / 256.0;");
            }
            patched = patched.replace("vec3 position = _vert_position + translation;",
                "vec3 position = _vert_position + translation;\n    v_CssWorldPos = position;");
            if (patch.flags.separateAo) {
                patched = patched.replace("v_Color = _vert_color * texture(u_LightTex, _vert_tex_light_coord);",
                    "vec4 feedColor = _vert_color;\n"
                    + "    feedColor.rgb *= feedColor.a;\n"
                    + "    feedColor.a = 1.0;\n"
                    + "    v_Color = feedColor * texture(u_LightTex, _vert_tex_light_coord);");
            }
        } else if (path.endsWith(".fsh")) {
            patched = patched.replace("in vec4 v_Color; // The interpolated vertex color",
                "in vec4 v_Color; // The interpolated vertex color\nin vec3 v_CssWorldPos;");
            if (patch.flags.directionalShading) {
                patched = patched.replace("color *= v_Color; // Apply per-vertex color modulator",
                    "color *= v_Color; // Apply per-vertex color modulator\n"
                    + "    vec3 faceNormal = normalize(cross(dFdx(v_CssWorldPos), dFdy(v_CssWorldPos)));\n"
                    + "    if (!gl_FrontFacing) faceNormal = -faceNormal;\n"
                    + "    float faceShade = faceNormal.x * faceNormal.x * 0.6\n"
                    + "        + faceNormal.z * faceNormal.z * 0.8\n"
                    + "        + faceNormal.y * faceNormal.y * (faceNormal.y > 0.0 ? 1.0 : 0.5);\n"
                    + "    color.rgb *= faceShade;");
            }
            if (patch.flags.fixedAlphaCutoff) {
                patched = patched.replace("if (color.a < _material_alpha_cutoff(v_Material))",
                    "if (color.a < 0.1)");
            }
        }
        return patched;
    }

    private static ShaderVariant variant(Object renderer, Object options, ShaderFlags flags) {
        synchronized (VARIANTS) {
            Map<Object, Map<ShaderFlags, ShaderVariant>> byOptions =
                VARIANTS.computeIfAbsent(renderer, ignored -> new HashMap<>());
            Map<ShaderFlags, ShaderVariant> byFlags = byOptions.computeIfAbsent(options, ignored -> new HashMap<>());
            return byFlags.computeIfAbsent(flags, ignored -> makeVariant(options));
        }
    }

    private static ShaderVariant makeVariant(Object options) {
        try {
            Object pass = invoke(options, "pass");
            Field renderTypeField = field(pass.getClass(), "renderType");
            Field translucentField = field(pass.getClass(), "isTranslucent");
            Field discardField = field(pass.getClass(), "fragmentDiscard");
            Object renderType = renderTypeField.get(pass);
            Class<?> renderTypeClass = Class.forName("net.minecraft.client.renderer.RenderType");
            Constructor<?> passConstructor = pass.getClass().getDeclaredConstructor(renderTypeClass,
                boolean.class, boolean.class);
            passConstructor.setAccessible(true);
            Object clonedPass = passConstructor.newInstance(renderType, translucentField.getBoolean(pass),
                discardField.getBoolean(pass));

            Object fog = invoke(options, "fog");
            Object vertexType = invoke(options, "vertexType");
            Class<?>[] componentTypes = java.util.Arrays.stream(options.getClass().getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getType).toArray(Class<?>[]::new);
            Constructor<?> optionsConstructor = options.getClass().getDeclaredConstructor(componentTypes);
            optionsConstructor.setAccessible(true);
            return new ShaderVariant(clonedPass, optionsConstructor.newInstance(fog, clonedPass, vertexType));
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to isolate Sodium's feed shader cache entry", exception);
        }
    }

    private static Map<?, ?> programs(Object renderer) {
        try {
            return (Map<?, ?>) field(renderer.getClass(), "programs").get(renderer);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to access Sodium's shader program cache", exception);
        }
    }

    private static Object invoke(Object instance, String name) {
        try {
            Method method = instance.getClass().getMethod(name);
            return method.invoke(instance);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to read Sodium shader options " + name, exception);
        }
    }

    private static Method findMethod(Class<?> type, String name, Class<?> argument) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredMethod(name, argument);
            } catch (NoSuchMethodException ignored) {
                // Search the superclass where Sodium declares the cache and compiler.
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Search the superclass where Sodium declares the field.
            }
        }
        throw new NoSuchFieldException(name);
    }

    private record ShaderFlags(boolean separateAo, boolean directionalShading,
                               boolean irisVertexEncoding, boolean fixedAlphaCutoff) {
    }

    private record ShaderPatch(ShaderFlags flags) {
    }

    private record ShaderVariant(Object pass, Object options) {
    }
}
