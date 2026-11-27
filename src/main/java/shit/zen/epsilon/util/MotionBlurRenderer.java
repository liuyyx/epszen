package shit.zen.epsilon.util;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.nio.FloatBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import shit.zen.ClientBase;
import shit.zen.utils.render.RenderHelper;

/**
 * 1.20.1 implementation of Epsilon's velocity-reconstruction motion blur.
 *
 * <p>The earlier claim that 1.20.1 exposes only a depth renderbuffer was wrong: Forge's
 * {@code RenderTarget.createBuffers} allocates {@code depthBufferId} with
 * {@code TextureUtil.generateTextureId()} and attaches it to GL_DEPTH_ATTACHMENT, and
 * {@code getDepthTextureId()} publishes it. {@code setDepthTextureId(int)} does not exist
 * in this version, but no external texture is needed. {@link #copyScene()} copies the main
 * target's colour and depth into an offscreen {@link TextureTarget} with its own depth
 * texture, which the shader samples as {@code sampler2D}. That reproduces the 26.2
 * per-pixel reprojection and its 3x3 depth dilation without a read/write feedback loop on
 * the main framebuffer.</p>
 *
 * <p>{@code ScreenData.w} stays 0 because desktop OpenGL uses [-1, 1] clip-space Z.</p>
 */
public final class MotionBlurRenderer {

    public static final MotionBlurRenderer INSTANCE = new MotionBlurRenderer();

    private static final int MAX_SAMPLES = 256;
    private static final double MAX_FRAME_TIME_SECONDS = 0.25;
    private static final double MAX_CAMERA_DELTA_SQUARED = 1024.0;

    private static final String VERTEX_SOURCE = """
            #version 150
            in vec3 Position;
            in vec2 UV0;
            out vec2 texCoord;
            void main() {
                gl_Position = vec4(Position, 1.0);
                texCoord = UV0;
            }
            """;

    private static final String FRAGMENT_SOURCE = """
            #version 150
            uniform sampler2D InputSampler;
            uniform sampler2D DepthSampler;
            uniform mat4 ViewInverse;
            uniform mat4 ProjectionInverse;
            uniform mat4 PreviousView;
            uniform mat4 PreviousProjection;
            uniform vec4 CameraDelta;
            uniform vec4 ScreenData;
            uniform ivec4 BlurSettings;

            in vec2 texCoord;
            out vec4 fragColor;

            const int MAX_SAMPLES = 256;

            vec2 reproject(vec3 screenPosition) {
                float ndcDepth = ScreenData.w > 0.5 ? screenPosition.z : screenPosition.z * 2.0 - 1.0;
                vec3 ndc = vec3(screenPosition.xy * 2.0 - 1.0, ndcDepth);
                vec4 viewPosition = ProjectionInverse * vec4(ndc, 1.0);
                viewPosition /= viewPosition.w;
                vec3 previousRelativePosition = (ViewInverse * vec4(viewPosition.xyz, 1.0)).xyz + CameraDelta.xyz;
                vec4 previousClip = PreviousProjection * PreviousView * vec4(previousRelativePosition, 1.0);
                if (abs(previousClip.w) < 1.0e-6) return screenPosition.xy;
                return previousClip.xy / previousClip.w * 0.5 + 0.5;
            }

            vec2 clampLength(vec2 velocity) {
                float lengthSquared = dot(velocity, velocity);
                return lengthSquared > 0.16 ? velocity * (0.4 * inversesqrt(lengthSquared)) : velocity;
            }

            float noise(vec2 position) {
                return fract(52.9829189 * fract(0.06711056 * position.x + 0.00583715 * position.y));
            }

            void main() {
                vec4 source = texture(InputSampler, texCoord);
                ivec2 depthSize = textureSize(DepthSampler, 0);
                ivec2 texel = clamp(ivec2(gl_FragCoord.xy), ivec2(0), depthSize - 1);
                float depth = texelFetch(DepthSampler, texel, 0).x;
                if (BlurSettings.z == 1) {
                    for (int x = -1; x <= 1; ++x) {
                        for (int y = -1; y <= 1; ++y) {
                            ivec2 sampleTexel = clamp(texel + ivec2(x, y), ivec2(0), depthSize - 1);
                            depth = max(depth, texelFetch(DepthSampler, sampleTexel, 0).x);
                        }
                    }
                } else {
                    depth = 0.0;
                }

                vec2 velocity = clampLength(texCoord - reproject(vec3(texCoord, depth)));
                float speed = length(velocity);
                if (speed < 1.0e-6) {
                    fragColor = source;
                    return;
                }

                int sampleLimit = clamp(BlurSettings.x, 4, MAX_SAMPLES);
                int dynamicSamples = clamp(int(ceil(speed * float(sampleLimit))), 4, sampleLimit);
                vec2 sampleStep = ScreenData.z * velocity / float(dynamicSamples);
                float centerOffset = BlurSettings.y == 0 ? 0.0 : -float(dynamicSamples) * 0.5;
                vec2 seed = texCoord * ScreenData.xy;
                vec3 colorSquares = vec3(0.0);

                for (int i = 0; i < MAX_SAMPLES; ++i) {
                    if (i >= dynamicSamples) break;
                    float sampleIndex = float(i);
                    float jitter = noise(seed + vec2(sampleIndex, sampleIndex * 1.4));
                    vec2 samplePosition = texCoord + (sampleIndex + centerOffset + jitter) * sampleStep;
                    vec3 sampleColor = texture(InputSampler, samplePosition).rgb;
                    colorSquares += sampleColor * sampleColor;
                }

                fragColor = vec4(sqrt(colorSquares / float(dynamicSamples)), source.a);
            }
            """;

    private final Matrix4f previousView = new Matrix4f();
    private final Matrix4f previousProjection = new Matrix4f();
    private Vec3 previousCameraPosition = Vec3.ZERO;
    private long previousFrameNanos;
    private int previousWidth;
    private int previousHeight;
    private boolean hasHistory;

    private int programId;
    private int vaoId;
    private int vboId;
    private int uViewInverse;
    private int uProjectionInverse;
    private int uPreviousView;
    private int uPreviousProjection;
    private int uCameraDelta;
    private int uScreenData;
    private int uBlurSettings;
    private int uInputSampler;
    private int uDepthSampler;
    private TextureTarget input;
    private boolean failed;

    private MotionBlurRenderer() {
    }

    public void render(Matrix4f view, Matrix4f projection, Vec3 cameraPosition,
                       float strength, int samples, int algorithm, boolean depthBlur,
                       boolean refreshRateScaling, boolean render) {
        if (failed) {
            return;
        }

        long now = System.nanoTime();
        double frameTime = previousFrameNanos == 0L ? 0.0 : (now - previousFrameNanos) / 1_000_000_000.0;
        Vec3 cameraDelta = cameraPosition.subtract(previousCameraPosition);
        RenderTarget target = Minecraft.getInstance().getMainRenderTarget();
        boolean targetValid = target != null && target.width > 0 && target.height > 0
                && target.getColorTextureId() > 0 && target.getDepthTextureId() > 0;
        boolean historyValid = hasHistory
                && targetValid
                && target.width == previousWidth
                && target.height == previousHeight
                && frameTime > 0.0
                && frameTime <= MAX_FRAME_TIME_SECONDS
                && cameraDelta.lengthSqr() <= MAX_CAMERA_DELTA_SQUARED;

        if (historyValid && render && strength > 0.0f) {
            renderEffect(target, view, projection, cameraDelta, strength, samples,
                    algorithm, depthBlur, refreshRateScaling, frameTime);
        }

        previousView.set(view);
        previousProjection.set(projection);
        previousCameraPosition = cameraPosition;
        previousFrameNanos = now;
        if (targetValid) {
            previousWidth = target.width;
            previousHeight = target.height;
            hasHistory = true;
        } else {
            hasHistory = false;
        }
    }

    private void renderEffect(RenderTarget target, Matrix4f view, Matrix4f projection,
                              Vec3 cameraDelta, float strength, int samples, int algorithm,
                              boolean depthBlur, boolean refreshRateScaling, double frameTime) {
        // Capture GL state before anything can fail so the finally block can always restore it.
        int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int prevTexture0;
        int prevTexture1;
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        try {
            prevTexture0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._activeTexture(GL13.GL_TEXTURE1);
            prevTexture1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        } finally {
            GlStateManager._activeTexture(prevActiveTexture);
        }
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int[] prevViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevViewport);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean prevDepthMask = GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK) != 0;

        try {
            ensureProgram();
            ensureInput(target.width, target.height);
            copyScene();

            float frameScale = 1.0f;
            if (refreshRateScaling) {
                int refreshRate = Minecraft.getInstance().getWindow().getRefreshRate();
                if (refreshRate > 0) {
                    frameScale = Math.max(1.0f, (float) (1.0 / frameTime) / refreshRate);
                }
            }
            float scaledStrength = strength * frameScale;
            int scaledSamples = Mth.clamp(Math.round(samples * frameScale), 4, MAX_SAMPLES);

            GL20.glUseProgram(programId);
            uploadMatrix(uViewInverse, new Matrix4f(view).invert());
            uploadMatrix(uProjectionInverse, new Matrix4f(projection).invert());
            uploadMatrix(uPreviousView, previousView);
            uploadMatrix(uPreviousProjection, previousProjection);
            GL20.glUniform4f(uCameraDelta, (float) cameraDelta.x, (float) cameraDelta.y, (float) cameraDelta.z, 0.0f);
            // Desktop OpenGL uses [-1, 1] clip-space Z, so ScreenData.w stays 0.
            GL20.glUniform4f(uScreenData, target.width, target.height, scaledStrength, 0.0f);
            GL20.glUniform4i(uBlurSettings, scaledSamples, algorithm, depthBlur ? 1 : 0, 0);
            GL20.glUniform1i(uInputSampler, 0);
            GL20.glUniform1i(uDepthSampler, 1);

            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(input.getColorTextureId());
            GlStateManager._activeTexture(GL13.GL_TEXTURE1);
            GlStateManager._bindTexture(input.getDepthTextureId());

            GlStateManager._disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.viewport(0, 0, target.width, target.height);

            GL30.glBindVertexArray(vaoId);
            GL11.glDrawArrays(GL11.GL_TRIANGLE_STRIP, 0, 4);
        } catch (RuntimeException exception) {
            failed = true;
            ClientBase.logger.error("Epsilon motion blur render failed; disabling", exception);
        } finally {
            // copyScene() may have left the offscreen FBO bound if the blit failed.
            target.bindWrite(false);
            RenderSystem.viewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
            GL30.glBindVertexArray(prevVao);
            RenderSystem.depthMask(prevDepthMask);
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            if (prevDepthTest) {
                RenderSystem.enableDepthTest();
            }
            if (prevBlend) {
                GlStateManager._enableBlend();
            } else {
                GlStateManager._disableBlend();
            }
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GlStateManager._bindTexture(prevTexture0);
            GlStateManager._activeTexture(GL13.GL_TEXTURE1);
            GlStateManager._bindTexture(prevTexture1);
            GlStateManager._activeTexture(prevActiveTexture);
            GL20.glUseProgram(prevProgram);
        }
    }

    /**
     * Copies the composed scene colour and depth into an offscreen target. Sampling depth
     * from a separate FBO avoids a feedback loop while the blurred pass renders into main.
     */
    private void copyScene() {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        input.bindWrite(false);
        RenderSystem.viewport(0, 0, input.width, input.height);
        RenderHelper.blitRenderTarget(main, new PoseStack(), input.width, input.height);
        input.copyDepthFrom(main);
        main.bindWrite(false);
    }

    private static void uploadMatrix(int location, Matrix4f matrix) {
        if (location < 0) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer buffer = stack.mallocFloat(16);
            matrix.get(buffer);
            buffer.flip();
            GL20C.glUniformMatrix4fv(location, false, buffer);
        }
    }

    private void ensureProgram() {
        if (programId != 0) {
            return;
        }
        int vertex = compileShader(GL20.GL_VERTEX_SHADER, VERTEX_SOURCE);
        int fragment = compileShader(GL20.GL_FRAGMENT_SHADER, FRAGMENT_SOURCE);
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertex);
        GL20.glAttachShader(program, fragment);
        GL20.glBindAttribLocation(program, 0, "Position");
        GL20.glBindAttribLocation(program, 1, "UV0");
        GL20.glLinkProgram(program);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
            String log = GL20C.glGetProgramInfoLog(program);
            GL20.glDeleteProgram(program);
            throw new IllegalStateException("Motion blur shader link failed: " + log);
        }
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);

        programId = program;
        uViewInverse = GL20.glGetUniformLocation(programId, "ViewInverse");
        uProjectionInverse = GL20.glGetUniformLocation(programId, "ProjectionInverse");
        uPreviousView = GL20.glGetUniformLocation(programId, "PreviousView");
        uPreviousProjection = GL20.glGetUniformLocation(programId, "PreviousProjection");
        uCameraDelta = GL20.glGetUniformLocation(programId, "CameraDelta");
        uScreenData = GL20.glGetUniformLocation(programId, "ScreenData");
        uBlurSettings = GL20.glGetUniformLocation(programId, "BlurSettings");
        uInputSampler = GL20.glGetUniformLocation(programId, "InputSampler");
        uDepthSampler = GL20.glGetUniformLocation(programId, "DepthSampler");

        vaoId = GL30.glGenVertexArrays();
        vboId = GL15.glGenBuffers();
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int prevVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        GL30.glBindVertexArray(vaoId);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer buffer = stack.mallocFloat(20);
            buffer.put(-1.0f).put(-1.0f).put(0.0f).put(0.0f).put(0.0f);
            buffer.put(1.0f).put(-1.0f).put(0.0f).put(1.0f).put(0.0f);
            buffer.put(-1.0f).put(1.0f).put(0.0f).put(0.0f).put(1.0f);
            buffer.put(1.0f).put(1.0f).put(0.0f).put(1.0f).put(1.0f);
            buffer.flip();
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buffer, GL15.GL_STATIC_DRAW);
        }
        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 20, 0L);
        GL20.glEnableVertexAttribArray(1);
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, 20, 12L);
        GL30.glBindVertexArray(prevVao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo);
    }

    private void ensureInput(int width, int height) {
        if (input == null) {
            // Match the main depth/stencil format so glBlitFramebuffer depth copies are valid.
            input = new TextureTarget(width, height, true,
                    Minecraft.getInstance().getMainRenderTarget().isStencilEnabled());
            input.setClearColor(0.0f, 0.0f, 0.0f, 0.0f);
        } else if (input.width != width || input.height != height) {
            input.resize(width, height, Minecraft.ON_OSX);
        }
        int depthTexture = input.getDepthTextureId();
        if (depthTexture <= 0) {
            throw new IllegalStateException("Motion blur depth texture unavailable");
        }
        int prevTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager._bindTexture(input.getColorTextureId());
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._bindTexture(depthTexture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
        GlStateManager._bindTexture(prevTexture);
    }

    private static int compileShader(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20C.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException("Motion blur shader compile failed: " + log);
        }
        return shader;
    }

    /** Clears frame history; called on world join/leave and on module toggle. */
    public void resetHistory() {
        hasHistory = false;
        previousFrameNanos = 0L;
        failed = false;
    }

    public void close() {
        if (input != null) {
            input.destroyBuffers();
            input = null;
        }
        if (vboId != 0) {
            GL15.glDeleteBuffers(vboId);
            vboId = 0;
        }
        if (vaoId != 0) {
            GL30.glDeleteVertexArrays(vaoId);
            vaoId = 0;
        }
        if (programId != 0) {
            GL20.glDeleteProgram(programId);
            programId = 0;
        }
        failed = false;
        resetHistory();
    }
}
