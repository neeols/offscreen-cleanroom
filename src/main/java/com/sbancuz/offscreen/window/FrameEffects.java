package com.sbancuz.offscreen.window;

import com.sbancuz.offscreen.api.client.FrameImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.*;

/** Optional content tint pass, allocated only when requested. */
public final class FrameEffects implements AutoCloseable {
    /** Allocates bookkeeping only; shader resources remain lazy until an effect is drawn. */
    public FrameEffects() {}
    /** Owned shader program. */
    private int program;
    /** Fragment input, independent of the target color attachment. */
    private final FrameImage input = new FrameImage();
    /** Vertex shader uses explicit clip coordinates rather than borrowing addon matrices. */
    private static final String VERTEX = "#version 120\nvarying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=vec4(gl_Vertex.xy*2.0-1.0,0.0,1.0);}";
    /** RGB multiplication preserves source alpha and the custom caption's contrasting controls. */
    private static final String FRAGMENT = """
            #version 120
            uniform sampler2D image; uniform vec3 tint; uniform float caption;
            varying vec2 uv;
            void main(){
                vec4 color=texture2D(image,uv);
                if(uv.y<1.0-caption)color.rgb*=tint;
                gl_FragColor=color;
            }
            """;
    /**
     * Compiles a shader and rejects failures before installing a partial program.
     *
     * @param type shader stage
     * @param source GLSL source
     * @return owned shader id
     */
    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException(log);
        }
        return shader;
    }

    /** Lazily links the fixed library pass; addon shader resources are owned through rendering attachments instead. */
    private void prepare() {
        if (program != 0)
            return;
        int vertex = compile(GL20.GL_VERTEX_SHADER, VERTEX), fragment = 0, next = 0;
        try {
            fragment = compile(GL20.GL_FRAGMENT_SHADER, FRAGMENT);
            next = GL20.glCreateProgram();
            GL20.glAttachShader(next, vertex);
            GL20.glAttachShader(next, fragment);
            GL20.glLinkProgram(next);
            if (GL20.glGetProgrami(next, GL20.GL_LINK_STATUS) == 0)
                throw new IllegalStateException(GL20.glGetProgramInfoLog(next));
            program = next;
            next = 0;
        } finally {
            GL20.glDeleteShader(vertex);
            if (fragment != 0)
                GL20.glDeleteShader(fragment);
            if (next != 0)
                GL20.glDeleteProgram(next);
        }
    }

    /**
     * Applies the effect to a complete window framebuffer, restoring all borrowed GL/cache state.
     *
     * @param framebuffer destination/source target
     * @param width pixel width
     * @param height pixel height
     * @param red red tint
     * @param green green tint
     * @param blue blue tint
     * @param caption fraction reserved by a custom caption
     */
    public void apply(int framebuffer, int width, int height, float red, float green, float blue, float caption) {
        input.copyFrom(framebuffer, width, height);
        try (RenderGuard guard = new RenderGuard()) {
            prepare();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GL11.glViewport(0, 0, width, height);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GlStateManager.disableDepth();
            GlStateManager.disableBlend();
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            GlStateManager.bindTexture(input.texture());
            GL20.glUseProgram(program);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "image"), 0);
            GL20.glUniform3f(GL20.glGetUniformLocation(program, "tint"), red, green, blue);
            GL20.glUniform1f(GL20.glGetUniformLocation(program, "caption"), caption);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(0, 0);
            GL11.glVertex2f(0, 0);
            GL11.glTexCoord2f(1, 0);
            GL11.glVertex2f(1, 0);
            GL11.glTexCoord2f(1, 1);
            GL11.glVertex2f(1, 1);
            GL11.glTexCoord2f(0, 1);
            GL11.glVertex2f(0, 1);
            GL11.glEnd();
        }
    }

    /** Releases optional GPU resources once their native owner is finished. */
    @Override
    public void close() {
        try {
            input.close();
        } finally {
            if (program != 0) {
                GL20.glDeleteProgram(program);
                program = 0;
            }
        }
    }
}
