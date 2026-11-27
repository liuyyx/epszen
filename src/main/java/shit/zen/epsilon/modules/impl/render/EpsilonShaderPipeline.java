package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources.ResourceOutput;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Offscreen outline chain for {@link EpsilonShaders}.
 * <p>The 26.2 source renders target geometry into an outline RenderTarget, runs one of five
 * fragment shaders (or a two-axis gaussian glow) over that target and blends the result back
 * onto the main target. MC 1.20.1 has no FramePass API, but it does have {@link TextureTarget}
 * and {@link ShaderInstance}, so the same chain is built here from:</p>
 * <ol>
 *   <li>a depth-enabled mask target (depth copied from the main target before drawing),</li>
 *   <li>a full-screen ShaderInstance pass per effect, with GLSL 150 ports of the source
 *       shaders held in memory (no resource-pack dependency),</li>
 *   <li>a final alpha-blended composite onto the main render target.</li>
 * </ol>
 * <p>Shaders are loaded through an in-memory {@link ResourceProvider}; this avoids adding
 * asset files while still using Mojang's uniform/blend/sampler plumbing. All targets are
 * allocated from the window size, resized on change and released in {@link #close()}.</p>
 */
public final class EpsilonShaderPipeline implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("EpsilonShaders");
    private static final String NAMESPACE = "epsilon_shaders";

    public static final int MODE_DEFAULT = 0;
    public static final int MODE_SMOKE = 1;
    public static final int MODE_GRADIENT = 2;
    public static final int MODE_SNOW = 3;
    public static final int MODE_FADE = 4;

    /** Plain data view of the source's ShaderSettings + shader UBOs. */
    public static final class Params {
        public int mode = MODE_DEFAULT;
        public int quality = 3;
        public int lineWidth = 2;
        public int octaves = 10;
        public boolean glow;
        public boolean glowGradient;
        public boolean useTargetColors;
        public float outlineAlpha;
        public float fillAlpha;
        public float gradientAlpha;
        public float time;
        public float gradientFactor;
        public float gradientScale;
        public float[] outline = new float[4];
        public float[] smokeOutline1 = new float[4];
        public float[] smokeOutline2 = new float[4];
        public float[] fill = new float[4];
        public float[] smokeFill1 = new float[4];
        public float[] smokeFill2 = new float[4];
        public float glowRadius = 4.0f;
        public float glowExposure = 2.2f;
        public float glowGradientSpeed = 2.0f;
        public float[] glowColor = new float[4];
        public float[] glowColor1 = new float[4];
        public float[] glowColor2 = new float[4];
    }

    private final Map<ResourceLocation, RenderType> maskTypes = new HashMap<>();
    private TextureTarget entityMask;
    private TextureTarget handsMask;
    private TextureTarget chestMask;
    private TextureTarget swap;
    private TextureTarget glowSwap;
    private ShaderInstance maskShader;
    private ShaderInstance copyShader;
    private ShaderInstance glowShader;
    private ShaderInstance glowMaskShader;
    private final ShaderInstance[] effects = new ShaderInstance[5];
    private int width;
    private int height;
    private boolean failed;

    /** Creates (or resizes) all targets at actual window dimensions. Returns false on init failure. */
    public boolean prepare(int windowWidth, int windowHeight) {
        if (failed) {
            return false;
        }
        int w = Math.max(1, windowWidth);
        int h = Math.max(1, windowHeight);
        if (entityMask != null && width == w && height == h) {
            return true;
        }
        try {
            if (maskShader == null) {
                createShaders();
            }
            if (entityMask == null) {
                entityMask = new TextureTarget(w, h, true, false);
                handsMask = new TextureTarget(w, h, true, false);
                chestMask = new TextureTarget(w, h, true, false);
                swap = new TextureTarget(w, h, false, false);
                glowSwap = new TextureTarget(w, h, false, false);
            } else {
                entityMask.resize(w, h, false);
                handsMask.resize(w, h, false);
                chestMask.resize(w, h, false);
                swap.resize(w, h, false);
                glowSwap.resize(w, h, false);
            }
            configure(entityMask, GL11.GL_LINEAR);
            configure(handsMask, GL11.GL_LINEAR);
            configure(chestMask, GL11.GL_LINEAR);
            configure(swap, GL11.GL_LINEAR);
            configure(glowSwap, GL11.GL_NEAREST);
            width = w;
            height = h;
            return true;
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Unable to initialise the Epsilon shader chain", error);
            failed = true;
            close();
            return false;
        }
    }

    private static void configure(RenderTarget target, int filter) {
        target.setFilterMode(filter);
        int previous = RenderSystem.getShaderTexture(0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, target.getColorTextureId());
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        RenderSystem.bindTexture(previous);
    }

    /** RenderType that writes an opaque, per-entity-tinted silhouette into a mask target. */
    public RenderType maskType(ResourceLocation texture) {
        return maskTypes.computeIfAbsent(texture, key -> RenderType.create(
                "epsilon_shaders_mask",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.TRIANGLES,
                256,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(() -> maskShader))
                        .setTextureState(new RenderStateShard.TextureStateShard(key, false, false))
                        .setTransparencyState(new RenderStateShard.TransparencyStateShard(
                                "epsilon_mask_no_blend", () -> {}, () -> {}))
                        .setDepthTestState(new RenderStateShard.DepthTestStateShard(
                                "epsilon_mask_lequal", GL11.GL_LEQUAL))
                        .setCullState(new RenderStateShard.CullStateShard(false))
                        .setWriteMaskState(new RenderStateShard.WriteMaskStateShard(true, true))
                        .createCompositeState(false)));
    }

    /** Clears a mask target and seeds its depth buffer from the already-rendered world. */
    public void beginCapture(RenderTarget target, RenderTarget main) {
        target.setClearColor(0.0f, 0.0f, 0.0f, 0.0f);
        target.bindWrite(false);
        RenderSystem.clearDepth(1.0);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, false);
        target.copyDepthFrom(main);
        target.bindWrite(false);
        RenderSystem.viewport(0, 0, target.width, target.height);
    }

    public RenderTarget entityMask() {
        return entityMask;
    }

    public RenderTarget chestMask() {
        return chestMask;
    }

    public RenderTarget handsMask() {
        return handsMask;
    }

    /**
     * Hands are drawn after the level's depth clear, so copying main depth here would
     * reject the very hand pixels already drawn into main this frame. The source clears
     * its hand target to depth 1.0 for the same reason; only the effect/composite stage
     * is shared with the entity and chest masks.
     */
    public void beginHandsCapture(RenderTarget target) {
        target.setClearColor(0.0f, 0.0f, 0.0f, 0.0f);
        target.bindWrite(false);
        RenderSystem.clearDepth(1.0);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, false);
        RenderSystem.viewport(0, 0, target.width, target.height);
    }

    /** Same effect chain, but with the independent Hands settings bag. */
    public void finishHandsCapture(RenderTarget main, Params params) {
        finishCapture(handsMask, main, params);
    }

    /** Restores the main target and runs effect + composite passes over the captured mask. */
    public void finishCapture(RenderTarget target, RenderTarget main, Params params) {
        main.bindWrite(true);
        RenderSystem.viewport(0, 0, main.width, main.height);
        if (params.glow) {
            fullscreen(copyShader, target, swap, shader -> {}, false, 0, 0);
            fullscreen(glowShader, swap, glowSwap,
                    shader -> setGlowUniforms(shader, params, 1.0f, 0.0f), false, 0, 0);
            fullscreen(glowShader, glowSwap, target,
                    shader -> setGlowUniforms(shader, params, 0.0f, 1.0f), false, 0, 0);
            fullscreen(glowMaskShader, swap, target, shader -> {}, true,
                    GL11.GL_ZERO, GL11.GL_ONE_MINUS_SRC_ALPHA);
            fullscreen(copyShader, target, main, shader -> {}, true,
                    GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        } else {
            ShaderInstance effect = effects[Math.max(0, Math.min(4, params.mode))];
            fullscreen(effect, target, swap,
                    shader -> setEffectUniforms(shader, params), false, 0, 0);
            fullscreen(copyShader, swap, main, shader -> {}, true,
                    GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }
    }

    private void fullscreen(ShaderInstance shader, RenderTarget input, RenderTarget output,
                            Consumer<ShaderInstance> uniforms, boolean blend, int srcFactor, int dstFactor) {
        shader.setSampler("Sampler0", (IntSupplier) input::getColorTextureId);
        uniforms.accept(shader);
        shader.apply();
        output.bindWrite(false);
        if (blend) {
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(srcFactor, dstFactor);
        } else {
            RenderSystem.disableBlend();
        }
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        RenderSystem.depthMask(false);
        RenderSystem.depthFunc(GL11.GL_ALWAYS);
        RenderSystem.disableCull();
        try {
            BufferBuilder builder = RenderSystem.renderThreadTesselator().getBuilder();
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            builder.vertex(-1.0, -1.0, 0.0).endVertex();
            builder.vertex(1.0, -1.0, 0.0).endVertex();
            builder.vertex(1.0, 1.0, 0.0).endVertex();
            builder.vertex(-1.0, 1.0, 0.0).endVertex();
            BufferUploader.draw(builder.end());
        } finally {
            RenderSystem.depthFunc(depthFunc);
            RenderSystem.depthMask(depthMask);
            if (cull) {
                RenderSystem.enableCull();
            }
            shader.clear();
            output.unbindWrite();
        }
    }

    private void setEffectUniforms(ShaderInstance shader, Params p) {
        set2(shader, "TargetSize", width, height);
        set2(shader, "TexelSize", 1.0f / width, 1.0f / height);
        set1(shader, "Quality", p.quality);
        set1(shader, "LineWidth", p.lineWidth);
        set1(shader, "OutlineAlpha", p.outlineAlpha);
        set1(shader, "FillAlpha", p.fillAlpha);
        set1(shader, "GradientAlpha", p.gradientAlpha);
        set1(shader, "Time", p.time);
        set1(shader, "GradientFactor", p.gradientFactor);
        set1(shader, "GradientScale", p.gradientScale);
        set1(shader, "Octaves", p.octaves);
        set2(shader, "Resolution", width, height);
        set1(shader, "UseTargetColors", p.useTargetColors ? 1.0f : 0.0f);
        set4(shader, "Outline", p.outline);
        set4(shader, "SmokeOutline1", p.smokeOutline1);
        set4(shader, "SmokeOutline2", p.smokeOutline2);
        set4(shader, "Fill", p.fill);
        set4(shader, "SmokeFill1", p.smokeFill1);
        set4(shader, "SmokeFill2", p.smokeFill2);
    }

    private void setGlowUniforms(ShaderInstance shader, Params p, float directionX, float directionY) {
        set2(shader, "InSize", width, height);
        set2(shader, "Resolution", width, height);
        set4(shader, "Color", p.glowColor);
        set4(shader, "Color1", p.glowColor1);
        set4(shader, "Color2", p.glowColor2);
        set4(shader, "GlowParams", p.glowRadius, p.glowExposure,
                p.glowGradient ? p.glowGradientSpeed : 0.0f, p.glowGradient ? 1.0f : 0.0f);
        set4(shader, "TimeDirection", p.time, directionX, directionY,
                p.useTargetColors ? 1.0f : 0.0f);
    }

    private static void set1(ShaderInstance shader, String name, float value) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(value);
        }
    }

    private static void set2(ShaderInstance shader, String name, float x, float y) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(x, y);
        }
    }

    private static void set4(ShaderInstance shader, String name, float... values) {
        if (shader.getUniform(name) != null) {
            shader.getUniform(name).set(values[0], values[1], values[2], values[3]);
        }
    }

    @Override
    public void close() {
        if (entityMask != null) {
            entityMask.destroyBuffers();
            entityMask = null;
        }
        if (handsMask != null) {
            handsMask.destroyBuffers();
            handsMask = null;
        }
        if (chestMask != null) {
            chestMask.destroyBuffers();
            chestMask = null;
        }
        if (swap != null) {
            swap.destroyBuffers();
            swap = null;
        }
        if (glowSwap != null) {
            glowSwap.destroyBuffers();
            glowSwap = null;
        }
        if (maskShader != null) {
            maskShader.close();
            maskShader = null;
        }
        if (copyShader != null) {
            copyShader.close();
            copyShader = null;
        }
        if (glowShader != null) {
            glowShader.close();
            glowShader = null;
        }
        if (glowMaskShader != null) {
            glowMaskShader.close();
            glowMaskShader = null;
        }
        for (int i = 0; i < effects.length; i++) {
            if (effects[i] != null) {
                effects[i].close();
                effects[i] = null;
            }
        }
        maskTypes.clear();
        width = 0;
        height = 0;
    }

    // -------------------------------------------------------------------------------------
    // Shader construction (in-memory resources; no asset files required)
    // -------------------------------------------------------------------------------------

    private void createShaders() throws IOException {
        maskShader = shader("epsilon_mask", DefaultVertexFormat.NEW_ENTITY,
                MASK_VERTEX, MASK_FRAGMENT,
                "[\"Position\",\"UV0\",\"Normal\"]",
                join(uMat4("ModelViewMat"), uMat4("ProjMat"), u4Default("ColorModulator")));
        copyShader = shader("epsilon_copy", DefaultVertexFormat.POSITION,
                POST_VERTEX, COPY_FRAGMENT, "[\"Position\"]", join(uMat4("ProjMat")));
        glowMaskShader = shader("epsilon_glow_mask", DefaultVertexFormat.POSITION,
                POST_VERTEX, COPY_FRAGMENT, "[\"Position\"]", join(uMat4("ProjMat")));
        glowShader = shader("epsilon_glow", DefaultVertexFormat.POSITION,
                POST_VERTEX, GLOW_FRAGMENT, "[\"Position\"]", join(
                        uMat4("ProjMat"), u2("InSize"), u2("Resolution"),
                        u4("Color"), u4("Color1"), u4("Color2"),
                        u4("GlowParams"), u4("TimeDirection")));
        String effectUniforms = join(
                uMat4("ProjMat"), u2("TargetSize"), u2("TexelSize"),
                u1("Quality"), u1("LineWidth"), u1("OutlineAlpha"), u1("FillAlpha"),
                u1("GradientAlpha"), u1("Time"), u1("GradientFactor"), u1("GradientScale"),
                u1("Octaves"), u2("Resolution"), u1("UseTargetColors"),
                u4("Outline"), u4("SmokeOutline1"), u4("SmokeOutline2"),
                u4("Fill"), u4("SmokeFill1"), u4("SmokeFill2"));
        effects[MODE_DEFAULT] = shader("epsilon_effect_default", DefaultVertexFormat.POSITION,
                POST_VERTEX, EFFECT_HEADER + DEFAULT_MAIN, "[\"Position\"]", effectUniforms);
        effects[MODE_SMOKE] = shader("epsilon_effect_smoke", DefaultVertexFormat.POSITION,
                POST_VERTEX, EFFECT_HEADER + FBM_ROT + SMOKE_MAIN, "[\"Position\"]", effectUniforms);
        effects[MODE_GRADIENT] = shader("epsilon_effect_gradient", DefaultVertexFormat.POSITION,
                POST_VERTEX, EFFECT_HEADER + FBM_PLAIN + GRADIENT_MAIN, "[\"Position\"]", effectUniforms);
        effects[MODE_SNOW] = shader("epsilon_effect_snow", DefaultVertexFormat.POSITION,
                POST_VERTEX, SNOW_FRAGMENT, "[\"Position\"]", effectUniforms);
        effects[MODE_FADE] = shader("epsilon_effect_fade", DefaultVertexFormat.POSITION,
                POST_VERTEX, EFFECT_HEADER + FADE_MAIN, "[\"Position\"]", effectUniforms);
    }

    private static ShaderInstance shader(String name, VertexFormat format,
                                         String vertexSource, String fragmentSource,
                                         String attributes, String uniforms) throws IOException {
        String json = "{\"vertex\":\"" + NAMESPACE + ":" + name + "\","
                + "\"fragment\":\"" + NAMESPACE + ":" + name + "\","
                + "\"attributes\":" + attributes + ","
                + "\"samplers\":[{\"name\":\"Sampler0\"}],"
                + "\"uniforms\":[" + uniforms + "]}";
        Map<ResourceLocation, Resource> resources = new HashMap<>();
        resources.put(new ResourceLocation(NAMESPACE, "shaders/core/" + name + ".json"), memory(json));
        resources.put(new ResourceLocation(NAMESPACE, "shaders/core/" + name + ".vsh"), memory(vertexSource));
        resources.put(new ResourceLocation(NAMESPACE, "shaders/core/" + name + ".fsh"), memory(fragmentSource));
        return new ShaderInstance(ResourceProvider.fromMap(resources),
                new ResourceLocation(NAMESPACE, name), format);
    }

    private static final PackResources MEMORY_PACK = new PackResources() {
        @Override
        public IoSupplier<InputStream> getRootResource(String... paths) {
            return null;
        }

        @Override
        public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
            return null;
        }

        @Override
        public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        }

        @Override
        public Set<String> getNamespaces(PackType type) {
            return Set.of();
        }

        @Override
        public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) {
            return null;
        }

        @Override
        public String packId() {
            return NAMESPACE;
        }

        @Override
        public void close() {
        }
    };

    private static Resource memory(String source) {
        byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
        return new Resource(MEMORY_PACK, () -> new ByteArrayInputStream(bytes));
    }

    private static String join(String... parts) {
        return String.join(",", parts);
    }

    private static String u1(String name) {
        return "{\"name\":\"" + name + "\",\"type\":\"float\",\"count\":1,\"values\":[0.0]}";
    }

    private static String u2(String name) {
        return "{\"name\":\"" + name + "\",\"type\":\"float\",\"count\":2,\"values\":[0.0,0.0]}";
    }

    private static String u4(String name) {
        return "{\"name\":\"" + name + "\",\"type\":\"float\",\"count\":4,\"values\":[0.0,0.0,0.0,0.0]}";
    }

    private static String u4Default(String name) {
        return "{\"name\":\"" + name + "\",\"type\":\"float\",\"count\":4,\"values\":[1.0,1.0,1.0,1.0]}";
    }

    private static String uMat4(String name) {
        return "{\"name\":\"" + name + "\",\"type\":\"matrix4x4\",\"count\":16,\"values\":["
                + "1.0,0.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0,0.0,1.0]}";
    }

    // -------------------------------------------------------------------------------------
    // GLSL 150 ports of the source shaders. Plain uniforms replace the 26.2 std140 blocks.
    // -------------------------------------------------------------------------------------

    private static final String POST_VERTEX = """
            #version 150
            in vec3 Position;
            out vec2 texCoord;
            uniform mat4 ProjMat;
            void main() {
                gl_Position = ProjMat * vec4(Position, 1.0);
                texCoord = Position.xy * 0.5 + 0.5;
            }
            """;

    private static final String MASK_VERTEX = """
            #version 150
            in vec3 Position;
            in vec2 UV0;
            in vec3 Normal;
            uniform mat4 ModelViewMat;
            uniform mat4 ProjMat;
            out vec2 texCoord0;
            void main() {
                gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
                texCoord0 = UV0;
            }
            """;

    private static final String MASK_FRAGMENT = """
            #version 150
            uniform sampler2D Sampler0;
            uniform vec4 ColorModulator;
            in vec2 texCoord0;
            out vec4 fragColor;
            void main() {
                vec4 texel = texture(Sampler0, texCoord0);
                if (texel.a < 0.1) discard;
                fragColor = vec4(ColorModulator.rgb, 1.0);
            }
            """;

    private static final String COPY_FRAGMENT = """
            #version 150
            uniform sampler2D Sampler0;
            in vec2 texCoord;
            out vec4 fragColor;
            void main() {
                fragColor = texture(Sampler0, texCoord);
            }
            """;

    private static final String EFFECT_HEADER = """
            #version 150
            uniform sampler2D Sampler0;
            uniform vec2 TargetSize;
            uniform vec2 TexelSize;
            uniform float Quality;
            uniform float LineWidth;
            uniform float OutlineAlpha;
            uniform float FillAlpha;
            uniform float GradientAlpha;
            uniform float Time;
            uniform float GradientFactor;
            uniform float GradientScale;
            uniform float Octaves;
            uniform vec2 Resolution;
            uniform float UseTargetColors;
            uniform vec4 Outline;
            uniform vec4 SmokeOutline1;
            uniform vec4 SmokeOutline2;
            uniform vec4 Fill;
            uniform vec4 SmokeFill1;
            uniform vec4 SmokeFill2;
            in vec2 texCoord;
            out vec4 fragColor;
            float alphaMask(float alpha) { return step(1.0e-6, alpha); }
            float modeMask(float value, float target) { return 1.0 - step(1.0e-4, abs(value - target)); }
            float outlineFalloff(vec2 offset, float lineWidth, float alpha) {
                float alphaScale = alpha * 255.0;
                float faded = max(0.0, (lineWidth - length(offset)) / max(alphaScale, 1.0e-6));
                return mix(1.0, faded, step(1.0e-6, alphaScale));
            }
            """;

    private static final String FBM_ROT = """
            float random(vec2 st) {
                float seed = st.x * 12.9898 + st.y * 78.233;
                return fract(sin(seed) * 43758.5453123);
            }
            float noise(vec2 st) {
                vec2 i = floor(st);
                vec2 f = fract(st);
                float a = random(i);
                float b = random(i + vec2(1.0, 0.0));
                float c = random(i + vec2(0.0, 1.0));
                float d = random(i + vec2(1.0, 1.0));
                vec2 u = f * f * (3.0 - 2.0 * f);
                return mix(a, b, u.x) + (c - a) * u.y * (1.0 - u.x) + (d - b) * u.x * u.y;
            }
            float fbm(vec2 st) {
                float v = 0.0;
                float a = 0.5;
                vec2 shift = vec2(100.0);
                mat2 rot = mat2(cos(0.5), sin(0.5), -sin(0.5), cos(0.5));
                for (int i = 0; i < int(Octaves); ++i) {
                    v += a * noise(st);
                    st = rot * st * 2.0 + shift;
                    a *= 0.5;
                }
                return v;
            }
            """;

    private static final String FBM_PLAIN = """
            float random(vec2 pos) {
                float seed = pos.x * 12.9898 + pos.y * 78.233;
                return fract(sin(seed) * 43758.5453123);
            }
            float noise(vec2 pos) {
                vec2 i = floor(pos);
                vec2 f = fract(pos);
                float a = random(i);
                float b = random(i + vec2(1.0, 0.0));
                float c = random(i + vec2(0.0, 1.0));
                float d = random(i + vec2(1.0, 1.0));
                vec2 u = f * f * (3.0 - 2.0 * f);
                return mix(a, b, u.x) + (c - a) * u.y * (1.0 - u.x) + (d - b) * u.x * u.y;
            }
            float fbm(vec2 pos) {
                float v = 0.0;
                float a = 0.5;
                for (int i = 0; i < int(Octaves); ++i) {
                    v += a * noise(pos);
                    a *= 0.5;
                }
                return v;
            }
            """;

    private static final String DEFAULT_MAIN = """
            void main() {
                vec4 centerCol = texture(Sampler0, texCoord);
                int quality = int(Quality);
                int lineWidth = int(LineWidth);
                float alpha0 = OutlineAlpha;
                vec2 oneTexel = TexelSize;
                float softMode = modeMask(alpha0, -1.0);
                if (centerCol.a != 0.0) {
                    fragColor = Fill;
                } else {
                    float alphaOutline = 0.0;
                    float outlineHit = 0.0;
                    vec4 targetColor = vec4(0.0);
                    for (int x = -quality; x < quality; x++) {
                        for (int y = -quality; y < quality; y++) {
                            vec2 offset = vec2(float(x) + 0.5, float(y) + 0.5);
                            vec4 sampleColor = texture(Sampler0, texCoord + offset * oneTexel);
                            float sampleHit = alphaMask(sampleColor.a);
                            outlineHit += sampleHit;
                            if (sampleColor.a > targetColor.a) targetColor = sampleColor;
                            float sourceAlpha = mix(Outline.a, sampleColor.a, UseTargetColors);
                            alphaOutline += sampleHit * softMode * outlineFalloff(offset, float(lineWidth), sourceAlpha);
                        }
                    }
                    float hitMask = alphaMask(outlineHit);
                    float hardMode = 1.0 - softMode;
                    vec3 sourceColor = targetColor.rgb;
                    float sourceAlpha = targetColor.a;
                    vec3 finalColor = mix(Outline.rgb, sourceColor, UseTargetColors);
                    float finalAlpha = alphaOutline + hardMode * mix(alpha0, sourceAlpha, UseTargetColors) * hitMask;
                    fragColor = vec4(mix(vec3(-1.0), finalColor, hitMask), finalAlpha);
                }
            }
            """;

    private static final String SMOKE_MAIN = """
            vec3 getSmokeOutline() {
                vec2 st = gl_FragCoord.xy / Resolution.xy * 3.0;
                vec2 q = vec2(fbm(st), fbm(st + vec2(1.0)));
                vec2 r = vec2(fbm(st + q + vec2(1.7, 9.2) + 0.15 * Time),
                              fbm(st + q + vec2(8.3, 2.8) + 0.126 * Time));
                float f = fbm(st + r);
                vec3 color = Outline.rgb;
                color = mix(color, SmokeOutline1.rgb, clamp(length(q), 0.0, 1.0));
                color = mix(color, SmokeOutline2.rgb, clamp(length(r.x), 0.0, 1.0));
                return (f * f * f + 0.6 * f * f + 0.5 * f) * color;
            }
            vec3 getSmokeFill() {
                vec2 st = gl_FragCoord.xy / Resolution.xy * 3.0;
                vec2 q = vec2(fbm(st), fbm(st + vec2(1.0)));
                vec2 r = vec2(fbm(st + q + vec2(1.7, 9.2) + 0.15 * Time),
                              fbm(st + q + vec2(8.3, 2.8) + 0.126 * Time));
                float f = fbm(st + r);
                vec3 color = Fill.rgb;
                color = mix(color, SmokeFill1.rgb, clamp(length(q), 0.0, 1.0));
                color = mix(color, SmokeFill2.rgb, clamp(length(r.x), 0.0, 1.0));
                return (f * f * f + 0.6 * f * f + 0.5 * f) * color;
            }
            void main() {
                vec4 centerCol = texture(Sampler0, texCoord);
                int quality = int(Quality);
                int lineWidth = int(LineWidth);
                float alpha0 = OutlineAlpha;
                float alpha1 = FillAlpha;
                vec2 oneTexel = TexelSize;
                float softMode = modeMask(alpha0, -1.0);
                if (centerCol.a != 0.0) {
                    fragColor = vec4(getSmokeFill(), alpha1);
                } else {
                    float alphaOutline = 0.0;
                    float outlineHit = 0.0;
                    vec4 targetColor = vec4(0.0);
                    for (int x = -quality; x < quality; x++) {
                        for (int y = -quality; y < quality; y++) {
                            vec2 offset = vec2(float(x) + 0.5, float(y) + 0.5);
                            vec4 sampleColor = texture(Sampler0, texCoord + offset * oneTexel);
                            float sampleHit = alphaMask(sampleColor.a);
                            outlineHit += sampleHit;
                            if (sampleColor.a > targetColor.a) targetColor = sampleColor;
                            float sourceAlpha = mix(Outline.a, sampleColor.a, UseTargetColors);
                            alphaOutline += sampleHit * softMode * outlineFalloff(offset, float(lineWidth), sourceAlpha);
                        }
                    }
                    float hitMask = alphaMask(outlineHit);
                    float hardMode = 1.0 - softMode;
                    vec3 sourceColor = targetColor.rgb;
                    float customColor = UseTargetColors * step(1.0e-3, distance(sourceColor, Outline.rgb));
                    float finalAlpha = alphaOutline + hardMode * mix(alpha0, sourceColor.a, customColor) * hitMask;
                    if (outlineHit != 0.0) {
                        fragColor = vec4(mix(getSmokeOutline(), sourceColor, customColor), finalAlpha);
                    } else {
                        fragColor = vec4(vec3(-1.0), 0.0);
                    }
                }
            }
            """;

    private static final String GRADIENT_MAIN = """
            vec3 getGradient() {
                vec2 p = (2.0 * gl_FragCoord.xy - Resolution.xy)
                        * (GradientScale / min(Resolution.x, Resolution.y));
                float time2 = 3.0 * Time / 2.0;
                vec2 q = vec2(fbm(p), fbm(p + vec2(1.0)));
                return vec3(noise(p + vec2(1.0)),
                            noise(p + GradientFactor * q + vec2(1.7, 9.2) + 0.15 * time2),
                            noise(p + GradientFactor * q + vec2(8.3, 2.8) + 0.126 * time2));
            }
            void main() {
                vec4 centerCol = texture(Sampler0, texCoord);
                int quality = int(Quality);
                int lineWidth = int(LineWidth);
                float alpha0 = OutlineAlpha;
                float alpha1 = FillAlpha;
                float alpha2 = GradientAlpha;
                vec2 oneTexel = TexelSize;
                float softMode = modeMask(alpha0, -1.0);
                if (centerCol.a != 0.0) {
                    fragColor = vec4(getGradient(), alpha2);
                } else {
                    float alphaOutline = 0.0;
                    float outlineHit = 0.0;
                    vec4 targetColor = vec4(0.0);
                    for (int x = -quality; x < quality; x++) {
                        for (int y = -quality; y < quality; y++) {
                            vec2 offset = vec2(float(x) + 0.5, float(y) + 0.5);
                            vec4 sampleColor = texture(Sampler0, texCoord + offset * oneTexel);
                            float sampleHit = alphaMask(sampleColor.a);
                            outlineHit += sampleHit;
                            if (sampleColor.a > targetColor.a) targetColor = sampleColor;
                            float sourceAlpha = mix(alpha1, sampleColor.a, UseTargetColors);
                            alphaOutline += sampleHit * softMode * outlineFalloff(offset, float(lineWidth), sourceAlpha);
                        }
                    }
                    float hitMask = alphaMask(outlineHit);
                    float hardMode = 1.0 - softMode;
                    vec3 sourceColor = targetColor.rgb;
                    float customColor = UseTargetColors * step(1.0e-3, distance(sourceColor, Outline.rgb));
                    float finalAlpha = alphaOutline + hardMode * mix(alpha0, sourceColor.a, customColor) * hitMask;
                    if (outlineHit != 0.0) {
                        fragColor = vec4(mix(getGradient(), sourceColor, customColor), finalAlpha);
                    } else {
                        fragColor = vec4(vec3(-1.0), 0.0);
                    }
                }
            }
            """;

    private static final String SNOW_FRAGMENT = """
            #version 150
            uniform sampler2D Sampler0;
            uniform vec2 TargetSize;
            uniform vec2 TexelSize;
            uniform float Quality;
            uniform float LineWidth;
            uniform float OutlineAlpha;
            uniform float FillAlpha;
            uniform float GradientAlpha;
            uniform float Time;
            uniform float GradientFactor;
            uniform float GradientScale;
            uniform float Octaves;
            uniform vec2 Resolution;
            uniform float UseTargetColors;
            uniform vec4 Outline;
            uniform vec4 SmokeOutline1;
            uniform vec4 SmokeOutline2;
            uniform vec4 Fill;
            uniform vec4 SmokeFill1;
            uniform vec4 SmokeFill2;
            in vec2 texCoord;
            out vec4 fragColor;
            float snow(vec2 uv, float scale) {
                float w = smoothstep(1.0, 0.0, -uv.y * (scale / 10.0));
                uv += Time / scale;
                uv.y += Time * 2.0 / scale;
                uv.x += sin(uv.y + Time * 0.5) / scale;
                uv *= scale;
                vec2 s = floor(uv);
                vec2 f = fract(uv);
                vec2 p = 0.5 + 0.35 * sin(11.0 * fract(sin((s + scale) * mat2(7.0, 3.0, 6.0, 5.0)) * 5.0)) - f;
                float k = length(p);
                k = smoothstep(0.0, k, sin(f.x + f.y) * 0.01);
                return k * w * smoothstep(0.08, 0.1, w);
            }
            float alphaMask(float alpha) { return step(1.0e-6, alpha); }
            float glowFalloff(vec2 offset, float maxSample, float divider) {
                float faded = max(0.0, (maxSample - length(offset)) / max(divider, 1.0e-6));
                return mix(1.0, faded, step(1.0e-6, divider));
            }
            float glowShader() {
                float divider = 158.0;
                float maxSample = 10.0;
                float quality = Quality;
                vec2 texelSize = vec2(1.0 / Resolution.x * quality, 1.0 / Resolution.y * quality);
                float alpha = 0.0;
                for (float x = -quality; x < quality; x++) {
                    for (float y = -quality; y < quality; y++) {
                        vec2 offset = vec2(x + 0.5, y + 0.5);
                        vec4 currentColor = texture(Sampler0, texCoord + vec2(texelSize.x * offset.x, texelSize.y * offset.y));
                        alpha += alphaMask(currentColor.a) * glowFalloff(offset, maxSample, divider);
                    }
                }
                return alpha;
            }
            void main() {
                vec4 centerCol = texture(Sampler0, texCoord);
                vec2 uv = (gl_FragCoord.xy * 2.0 - Resolution.xy) / min(Resolution.x, Resolution.y);
                float c = smoothstep(1.0, 0.3, clamp(uv.y * 0.3 + 0.8, 0.0, 0.75));
                c += snow(uv, 10.0);
                c += snow(uv, 8.0);
                c += snow(uv, 6.0);
                c += snow(uv, 5.0);
                float alpha = centerCol.a != 0.0 ? Fill.a : glowShader();
                fragColor = vec4(vec3(c) * Fill.rgb, alpha);
            }
            """;

    private static final String FADE_MAIN = """
            vec3 wave(vec2 pos) {
                return mix(Fill.rgb, SmokeFill1.rgb,
                        sin((distance(vec2(0.0), pos) - Time * 60.0) / 60.0) * 0.5 + 0.5);
            }
            void main() {
                vec4 centerCol = texture(Sampler0, texCoord);
                int quality = int(Quality);
                int lineWidth = int(LineWidth);
                float alpha0 = OutlineAlpha;
                float fillAlpha = FillAlpha;
                vec2 oneTexel = TexelSize;
                float softMode = modeMask(alpha0, -1.0);
                if (centerCol.a != 0.0) {
                    fragColor = vec4(wave(gl_FragCoord.xy), fillAlpha);
                } else {
                    float alphaOutline = 0.0;
                    float outlineHit = 0.0;
                    vec4 targetColor = vec4(0.0);
                    for (int x = -quality; x < quality; x++) {
                        for (int y = -quality; y < quality; y++) {
                            vec2 offset = vec2(float(x) + 0.5, float(y) + 0.5);
                            vec4 sampleColor = texture(Sampler0, texCoord + offset * oneTexel);
                            float sampleHit = alphaMask(sampleColor.a);
                            outlineHit += sampleHit;
                            if (sampleColor.a > targetColor.a) targetColor = sampleColor;
                            float sourceAlpha = mix(Outline.a, sampleColor.a, UseTargetColors);
                            alphaOutline += sampleHit * softMode * outlineFalloff(offset, float(lineWidth), sourceAlpha);
                        }
                    }
                    float hitMask = alphaMask(outlineHit);
                    float hardMode = 1.0 - softMode;
                    vec3 sourceColor = targetColor.rgb;
                    float customColor = UseTargetColors * step(1.0e-3, distance(sourceColor, Outline.rgb));
                    vec3 finalColor = mix(Outline.rgb, sourceColor, customColor);
                    float finalAlpha = alphaOutline + hardMode * mix(alpha0, sourceColor.a, customColor) * hitMask;
                    fragColor = vec4(mix(vec3(-1.0), finalColor, hitMask), finalAlpha);
                }
            }
            """;

    private static final String GLOW_FRAGMENT = """
            #version 150
            uniform sampler2D Sampler0;
            uniform vec2 InSize;
            uniform vec2 Resolution;
            uniform vec4 Color;
            uniform vec4 Color1;
            uniform vec4 Color2;
            uniform vec4 GlowParams;
            uniform vec4 TimeDirection;
            in vec2 texCoord;
            out vec4 fragColor;
            void main() {
                float radius = max(1.0, GlowParams.x);
                float exposure = max(0.0, GlowParams.y);
                float gradientSpeed = GlowParams.z;
                bool gradient = GlowParams.w > 0.5;
                float time = TimeDirection.x;
                vec2 direction = TimeDirection.yz;
                bool useTargetColors = TimeDirection.w > 0.5;
                vec2 oneTexel = 1.0 / max(InSize, vec2(1.0));
                float sigma = max(radius * 0.5, 0.5);
                vec3 colorSum = vec3(0.0);
                float alphaSum = 0.0;
                float totalWeight = 0.0;
                float centerWeight = 1.0 / (2.50662827463 * sigma);
                vec4 center = texture(Sampler0, texCoord);
                colorSum += center.rgb * center.a * centerWeight;
                alphaSum += center.a * centerWeight;
                totalWeight += centerWeight;
                for (float i = 1.0; i <= radius; i += 1.0) {
                    float weight = (1.0 / (2.50662827463 * sigma)) * exp(-(i * i) / (2.0 * sigma * sigma));
                    vec2 offset = direction * i * oneTexel;
                    vec4 positive = texture(Sampler0, texCoord + offset);
                    vec4 negative = texture(Sampler0, texCoord - offset);
                    colorSum += positive.rgb * positive.a * weight;
                    colorSum += negative.rgb * negative.a * weight;
                    alphaSum += positive.a * weight;
                    alphaSum += negative.a * weight;
                    totalWeight += weight * 2.0;
                }
                float blurredAlpha = alphaSum / max(totalWeight, 1.0e-6);
                if (blurredAlpha <= 0.0) {
                    fragColor = vec4(0.0);
                    return;
                }
                vec3 sourceColor = colorSum / max(alphaSum, 1.0e-6);
                vec3 finalColor = Color.rgb;
                bool horizontalPass = abs(direction.x) > 0.5;
                if (useTargetColors && horizontalPass) {
                    finalColor = sourceColor;
                } else if (gradient) {
                    float position = 1.0 - gl_FragCoord.y / max(Resolution.y, 1.0);
                    float factor = sin(position * 6.28318530 + time * gradientSpeed * 0.5) * 0.5 + 0.5;
                    vec3 gradientColor = mix(Color1.rgb, Color2.rgb, factor);
                    float customColor = useTargetColors ? step(1.0e-3, distance(sourceColor, Color.rgb)) : 0.0;
                    finalColor = mix(gradientColor, sourceColor, customColor);
                } else if (useTargetColors) {
                    finalColor = sourceColor;
                }
                fragColor = vec4(finalColor, clamp(blurredAlpha * exposure, 0.0, 1.0));
            }
            """;
}
