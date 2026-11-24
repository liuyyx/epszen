package shit.zen.epsilon.util;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.nio.FloatBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import shit.zen.ClientBase;
import shit.zen.render.BlurFbo;

/**
 * 1.20.1 port of Epsilon's {@code FXAAShader}.
 *
 * <p>The 26.2 original copies the main render target's colour attachment into a
 * {@code TextureTarget} and then renders a full-screen triangle back into the
 * main target through a {@code RenderPipeline} / {@code CommandEncoder} /
 * {@code RenderPass} with a std140 UBO. None of those APIs exist in 1.20.1; the
 * same effect is reproduced here with the OpenGL 3.2 primitives already used by
 * OpenZen (see {@link BlurFbo} and {@code BlurShader}): a framebuffer blit for
 * the copy, and a full-screen quad with a GLSL 150 translation of the original
 * {@code fxaa.fsh}.</p>
 */
public final class EpsilonFxaaRenderer {
    private static final BlurFbo INPUT = new BlurFbo();
    private static final EpsilonFxaaShader SHADER = new EpsilonFxaaShader();
    private static boolean initialized;
    private static boolean failed;

    private EpsilonFxaaRenderer() {
    }

    /** Applies FXAA to the colour attachment of Minecraft's main render target. */
    public static void renderMainTarget() {
        RenderTarget main = ClientBase.mc.getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0 || main.frameBufferId <= 0) {
            return;
        }
        // A GL context reset invalidates every object created by the old context.
        // Releasing them here (before any framebuffer is bound) lets the rest of
        // this method recreate the shader and the FBO lazily in the new context.
        if (hasStaleGlObjects()) {
            close();
        }
        ensureInitialized();
        if (failed || !SHADER.isValid()) {
            return;
        }

        int prevFbo = GL11.glGetInteger(36006); // GL_FRAMEBUFFER_BINDING
        int[] prevViewport = new int[4];
        GL11C.glGetIntegerv(2978, prevViewport); // GL_VIEWPORT
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);

        try {
            INPUT.resize(main.width, main.height);

            // Copy the main colour attachment first: sampling a texture that is
            // also attached to the draw framebuffer is an undefined feedback loop.
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, INPUT.getFboId());
            GL30.glBlitFramebuffer(
                    0, 0, main.width, main.height,
                    0, 0, main.width, main.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST
            );

            // Render the filtered copy back into the main colour attachment.
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.frameBufferId);
            GL11.glViewport(0, 0, main.width, main.height);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_CULL_FACE);
            SHADER.render(INPUT.getTextureId(), main.width, main.height);
        } finally {
            if (prevDepthTest) {
                GL11.glEnable(GL11.GL_DEPTH_TEST);
            } else {
                GL11.glDisable(GL11.GL_DEPTH_TEST);
            }
            if (prevBlend) {
                GL11.glEnable(GL11.GL_BLEND);
            } else {
                GL11.glDisable(GL11.GL_BLEND);
            }
            if (prevCull) {
                GL11.glEnable(GL11.GL_CULL_FACE);
            } else {
                GL11.glDisable(GL11.GL_CULL_FACE);
            }
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFbo);
            GL11.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
        }
    }

    /** Drops GL objects; the next render recreates the shader and the input FBO lazily. */
    private static void close() {
        INPUT.delete();
        SHADER.close();
        initialized = false;
        failed = false;
    }

    private static boolean hasStaleGlObjects() {
        if (INPUT.getFboId() != 0 && !GL30.glIsFramebuffer(INPUT.getFboId())) {
            return true;
        }
        return SHADER.isStale();
    }

    private static void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            SHADER.init();
        } catch (RuntimeException exception) {
            failed = true;
            ClientBase.logger.error("FXAA shader could not be initialized; Anti Alias will be skipped.", exception);
        }
    }

    /** Self-contained GLSL 150 full-screen pass; mirrors {@code BlurShader}'s setup. */
    private static final class EpsilonFxaaShader {
        private static final String VERTEX_SHADER = """
                #version 150
                in vec3 Position;
                in vec2 UV0;
                out vec2 texCoord;
                void main() {
                    gl_Position = vec4(Position, 1.0);
                    texCoord = UV0;
                }
                """;

        private static final String FRAGMENT_SHADER = """
                #version 150

                uniform sampler2D InputSampler;
                uniform vec4 ScreenSize;

                in vec2 texCoord;
                out vec4 fragColor;

                #ifndef FXAA_REDUCE_MIN
                    #define FXAA_REDUCE_MIN (1.0 / 128.0)
                #endif

                #ifndef FXAA_REDUCE_MUL
                    #define FXAA_REDUCE_MUL (1.0 / 8.0)
                #endif

                #ifndef FXAA_SPAN_MAX
                    #define FXAA_SPAN_MAX 8.0
                #endif

                float luma(vec3 color) {
                    return dot(color, vec3(0.299, 0.587, 0.114));
                }

                void main() {
                    vec2 inverseVP = ScreenSize.zw;

                    vec3 rgbNW = texture(InputSampler, texCoord + vec2(-1.0, -1.0) * inverseVP).rgb;
                    vec3 rgbNE = texture(InputSampler, texCoord + vec2(1.0, -1.0) * inverseVP).rgb;
                    vec3 rgbSW = texture(InputSampler, texCoord + vec2(-1.0, 1.0) * inverseVP).rgb;
                    vec3 rgbSE = texture(InputSampler, texCoord + vec2(1.0, 1.0) * inverseVP).rgb;
                    vec4 texColor = texture(InputSampler, texCoord);
                    vec3 rgbM = texColor.rgb;

                    float lumaNW = luma(rgbNW);
                    float lumaNE = luma(rgbNE);
                    float lumaSW = luma(rgbSW);
                    float lumaSE = luma(rgbSE);
                    float lumaM = luma(rgbM);

                    float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
                    float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));

                    vec2 dir;
                    dir.x = -((lumaNW + lumaNE) - (lumaSW + lumaSE));
                    dir.y = (lumaNW + lumaSW) - (lumaNE + lumaSE);

                    float dirReduce = max(
                        (lumaNW + lumaNE + lumaSW + lumaSE) * (0.25 * FXAA_REDUCE_MUL),
                        FXAA_REDUCE_MIN
                    );

                    float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
                    dir = clamp(dir * rcpDirMin, vec2(-FXAA_SPAN_MAX), vec2(FXAA_SPAN_MAX)) * inverseVP;

                    vec3 rgbA = 0.5 * (
                        texture(InputSampler, texCoord + dir * (1.0 / 3.0 - 0.5)).rgb +
                        texture(InputSampler, texCoord + dir * (2.0 / 3.0 - 0.5)).rgb
                    );

                    vec3 rgbB = rgbA * 0.5 + 0.25 * (
                        texture(InputSampler, texCoord + dir * -0.5).rgb +
                        texture(InputSampler, texCoord + dir * 0.5).rgb
                    );

                    float lumaB = luma(rgbB);
                    if (lumaB < lumaMin || lumaB > lumaMax) {
                        fragColor = vec4(rgbA, texColor.a);
                    } else {
                        fragColor = vec4(rgbB, texColor.a);
                    }
                }
                """;

        private static final float[] QUAD = {
                -1.0f, -1.0f, 0.0f, 0.0f, 0.0f,
                1.0f, -1.0f, 0.0f, 1.0f, 0.0f,
                1.0f, 1.0f, 0.0f, 1.0f, 1.0f,
                -1.0f, -1.0f, 0.0f, 0.0f, 0.0f,
                1.0f, 1.0f, 0.0f, 1.0f, 1.0f,
                -1.0f, 1.0f, 0.0f, 0.0f, 1.0f
        };

        private int programId;
        private int samplerUniform;
        private int screenSizeUniform;
        private int vboId;
        private int vaoId;

        private boolean isValid() {
            return this.programId != 0;
        }

        private boolean isStale() {
            return this.programId != 0 && !GL20.glIsProgram(this.programId);
        }

        private void close() {
            if (this.vboId != 0) {
                GL15.glDeleteBuffers(this.vboId);
                this.vboId = 0;
            }
            if (this.vaoId != 0) {
                GL30.glDeleteVertexArrays(this.vaoId);
                this.vaoId = 0;
            }
            if (this.programId != 0) {
                GL20.glDeleteProgram(this.programId);
                this.programId = 0;
            }
            this.samplerUniform = 0;
            this.screenSizeUniform = 0;
        }

        private void init() {
            if (this.programId != 0) {
                return;
            }
            int vertex = compileShader(GL20.GL_VERTEX_SHADER, VERTEX_SHADER);
            int fragment;
            try {
                fragment = compileShader(GL20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
            } catch (RuntimeException exception) {
                GL20.glDeleteShader(vertex);
                throw exception;
            }
            try {
                int program = GL20.glCreateProgram();
                GL20.glAttachShader(program, vertex);
                GL20.glAttachShader(program, fragment);
                GL20.glBindAttribLocation(program, 0, "Position");
                GL20.glBindAttribLocation(program, 1, "UV0");
                GL20.glLinkProgram(program);
                if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
                    String log = GL20C.glGetProgramInfoLog(program);
                    GL20.glDeleteProgram(program);
                    throw new IllegalStateException("FXAA program link failed: " + log);
                }
                this.programId = program;
                this.samplerUniform = GL20.glGetUniformLocation(program, "InputSampler");
                this.screenSizeUniform = GL20.glGetUniformLocation(program, "ScreenSize");
                createQuad();
            } finally {
                GL20.glDeleteShader(vertex);
                GL20.glDeleteShader(fragment);
            }
        }

        private void createQuad() {
            this.vaoId = GL30.glGenVertexArrays();
            this.vboId = GL15.glGenBuffers();
            int prevVao = GL11.glGetInteger(34229); // GL_VERTEX_ARRAY_BINDING
            int prevVbo = GL11.glGetInteger(34964); // GL_ARRAY_BUFFER_BINDING
            GL30.glBindVertexArray(this.vaoId);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, this.vboId);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                FloatBuffer buffer = stack.mallocFloat(QUAD.length);
                buffer.put(QUAD).flip();
                GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buffer, GL15.GL_STATIC_DRAW);
            }
            GL20.glEnableVertexAttribArray(0);
            GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 20, 0L);
            GL20.glEnableVertexAttribArray(1);
            GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, 20, 12L);
            GL30.glBindVertexArray(prevVao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo);
        }

        private void render(int textureId, int width, int height) {
            int prevProgram = GL11.glGetInteger(35725); // GL_CURRENT_PROGRAM
            int prevVao = GL11.glGetInteger(34229);
            int prevActiveTex = GL11.glGetInteger(34016); // GL_ACTIVE_TEXTURE
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int prevTex2d = GL11.glGetInteger(32873); // GL_TEXTURE_BINDING_2D
            GL20.glUseProgram(this.programId);
            GL20.glUniform1i(this.samplerUniform, 0);
            GL20.glUniform4f(this.screenSizeUniform, width, height, 1.0f / width, 1.0f / height);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
            GL30.glBindVertexArray(this.vaoId);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6);
            GL30.glBindVertexArray(prevVao);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex2d);
            GL13.glActiveTexture(prevActiveTex);
            GL20.glUseProgram(prevProgram);
        }

        private static int compileShader(int type, String source) {
            int shader = GL20.glCreateShader(type);
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
                String log = GL20C.glGetShaderInfoLog(shader);
                GL20.glDeleteShader(shader);
                throw new IllegalStateException("FXAA shader " + type + " compile failed: " + log);
            }
            return shader;
        }
    }
}
