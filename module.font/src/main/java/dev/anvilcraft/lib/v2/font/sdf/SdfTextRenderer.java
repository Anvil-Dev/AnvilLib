package dev.anvilcraft.lib.v2.font.sdf;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.anvilcraft.lib.v2.font.ALFPipelines;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.state.SdfTextRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.client.GlStateBackup;
import org.joml.Matrix4f;

import java.awt.Font;
import java.util.List;
import javax.annotation.Nullable;

/**
 * 通过 SDF 文本渲染管线绘制字符串的渲染器。
 *
 * <p>使用 CPU 生成并上传至 GPU 纹理的 SDF 字形图集，由自定义片元着色器采样实现平滑抗锯齿渲染。
 */
public final class SdfTextRenderer {
    public SdfTextRenderer() {
    }

    /**
     * 仅等待字体度量就绪，不阻塞等待字形光栅化或纹理上传；配置字体及其常见样式会在客户端初始化阶段预先准备。
     */
    private static SdfGlyphAtlas getAtlas(FontSpec font) {
        return SdfGlyphAtlas.forFont(font).join();
    }

    /**
     * 使用 AWT 字体绘制字符串。
     *
     * @deprecated 请改用 {@link SdfTextRenderer#drawString(FontSpec, GuiGraphics, String, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    public void drawString(
        GuiGraphics graphics,
        @Nullable Font font,
        @Nullable String text,
        int x,
        int y,
        int color,
        boolean dropShadow
    ) {
        this.drawString(FontSpec.fromNullableAwt(font), graphics, text, x, y, color, dropShadow);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制字符串。
     */
    public void drawString(
        FontSpec font,
        GuiGraphics graphics,
        @Nullable String text,
        int x,
        int y,
        int color,
        boolean dropShadow
    ) {
        if (text == null || text.isEmpty()) {
            return;
        }
        this.drawFormatted(font, graphics, FormattedCharSequence.forward(text, Style.EMPTY), x, y, color, dropShadow);
    }

    private static float scaleFor(SdfGlyphAtlas atlas) {
        return Minecraft.getInstance().font.lineHeight / (float) atlas.metrics().height();
    }

    private static FontSpec styledFont(FontSpec base, boolean bold, boolean italic) {
        return SdfTextMetrics.styledSpec(base, Style.EMPTY.withBold(bold).withItalic(italic));
    }

    private static int obfuscateCodepoint(int index, long t) {
        int r = (int) (((long) index * 7L + t) % 95L);
        return 32 + r;
    }

    /**
     * 使用 AWT 字体绘制文本组件。
     *
     * @deprecated 请改用 {@link SdfTextRenderer#drawComponent(FontSpec, GuiGraphics, Component, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    public void drawComponent(
        GuiGraphics graphics,
        @Nullable Font font,
        Component text,
        int x,
        int y,
        int color,
        boolean dropShadow
    ) {
        this.drawComponent(FontSpec.fromNullableAwt(font), graphics, text, x, y, color, dropShadow);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制文本组件。
     */
    public void drawComponent(
        FontSpec font,
        GuiGraphics graphics,
        Component text,
        int x,
        int y,
        int color,
        boolean dropShadow
    ) {
        this.drawFormatted(font, graphics, text.getVisualOrderText(), x, y, color, dropShadow);
    }

    /**
     * 使用 AWT 字体绘制格式化字符序列。
     *
     * @deprecated 请改用 {@link SdfTextRenderer#drawFormatted(FontSpec, GuiGraphics, FormattedCharSequence, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    public void drawFormatted(
        GuiGraphics graphics,
        @Nullable Font font,
        FormattedCharSequence text,
        int x,
        int y,
        int color,
        boolean dropShadow
    ) {
        this.drawFormatted(FontSpec.fromNullableAwt(font), graphics, text, x, y, color, dropShadow);
    }

    /**
     * 使用指定字体规格在 {@code (x, y)} 处绘制格式化字符序列。
     */
    public void drawFormatted(
        FontSpec font,
        GuiGraphics graphics,
        FormattedCharSequence text,
        int x,
        int y,
        int color,
        boolean dropShadow
    ) {
        long obfuscationTick = System.currentTimeMillis() / 300L;
        if (dropShadow) {
            this.drawFormattedPass(graphics, font, text, x + 1, y + 1, color, true, obfuscationTick);
            // Decorations use the GUI buffer, so complete the whole shadow before the foreground.
            graphics.flush();
        }
        this.drawFormattedPass(graphics, font, text, x, y, color, false, obfuscationTick);
    }

    private void drawFormattedPass(
        GuiGraphics graphics, FontSpec font, FormattedCharSequence text,
        float x, int y, int color, boolean shadow, long obfuscationTick
    ) {
        float[] pen = {
            x,
            x
        };
        StringBuilder buf = new StringBuilder();
        int[] segColor = {color};
        boolean[] segBold = {false};
        boolean[] segItalic = {false};
        boolean[] segUnderline = {false};
        boolean[] segStrikethrough = {false};

        text.accept((index, style, codepoint) -> {
            if (style.isObfuscated()) {
                codepoint = obfuscateCodepoint(index, obfuscationTick);
            }

            int c = colorFromStyle(style, color);
            if (shadow) {
                c = shadowColor(c);
            }
            boolean b = style.isBold();
            boolean i = style.isItalic();
            boolean u = style.isUnderlined();
            boolean s = style.isStrikethrough();

            if ((c != segColor[0] || b != segBold[0] || i != segItalic[0]
                || u != segUnderline[0] || s != segStrikethrough[0]) && !buf.isEmpty()) {
                FontSpec segFont = styledFont(font, segBold[0], segItalic[0]);
                int next = b == segBold[0] && i == segItalic[0] ? codepoint : -1;
                pen[0] = this.flushFormattedSegment(graphics, segFont, buf.toString(), pen[0], y, segColor[0], next);
                drawDecorations(graphics, pen[1], pen[0], y, segColor[0], segUnderline[0], segStrikethrough[0]);
                buf.setLength(0);
                pen[1] = pen[0];
            }

            buf.appendCodePoint(codepoint);
            segColor[0] = c;
            segBold[0] = b;
            segItalic[0] = i;
            segUnderline[0] = u;
            segStrikethrough[0] = s;
            return true;
        });

        if (!buf.isEmpty()) {
            FontSpec segFont = styledFont(font, segBold[0], segItalic[0]);
            pen[0] = this.flushFormattedSegment(graphics, segFont, buf.toString(), pen[0], y, segColor[0], -1);
            drawDecorations(graphics, pen[1], pen[0], y, segColor[0], segUnderline[0], segStrikethrough[0]);
        }
    }

    private float flushFormattedSegment(
        GuiGraphics graphics, FontSpec font, String text, float x, int y, int color, int next
    ) {
        SdfGlyphAtlas atlas = getAtlas(font);
        float scale = scaleFor(atlas);
        SdfTextLayout layout = SdfTextLayout.fromAtlas(atlas, text, 0, 0, scale);
        for (SdfTextLayout.PageQuads pq : layout.pages()) {
            drawAtlas(graphics, atlas, pq, color, x, y);
        }
        return x + layout.width() + atlas.kerning(text.codePointBefore(text.length()), next) * scale;
    }

    /**
     * 相对于基线绘制下划线和删除线。
     */
    private static void drawDecorations(
        GuiGraphics graphics,
        float start,
        float end,
        int y,
        int color,
        boolean underline,
        boolean strikethrough
    ) {
        if (!underline && !strikethrough) {
            return;
        }
        int x0 = Math.round(start);
        int x1 = Math.round(end);
        if (x1 <= x0) {
            return;
        }
        int lh = Minecraft.getInstance().font.lineHeight;
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.scale(1.0F, 0.5F, 1.0F);
        if (strikethrough) {
            int sy = (y + lh / 2) * 2;
            graphics.fill(x0, sy, x1, sy + 1, color);
        }
        if (underline) {
            int sy = (y + lh - 2) * 2;
            graphics.fill(x0, sy, x1, sy + 1, color);
        }
        pose.popPose();
    }

    /**
     * 使用 AWT 字体在给定宽度内自动换行绘制文本。
     *
     * @deprecated 请改用 {@link SdfTextRenderer#drawWrapped(FontSpec, GuiGraphics, FormattedText, int, int, int, int, boolean)}。
     */
    @Deprecated(forRemoval = true)
    public void drawWrapped(
        GuiGraphics graphics,
        @Nullable Font font,
        FormattedText text,
        int x,
        int y,
        int width,
        int color,
        boolean dropShadow
    ) {
        this.drawWrapped(FontSpec.fromNullableAwt(font), graphics, text, x, y, width, color, dropShadow);
    }

    /**
     * 使用指定字体规格在给定宽度内自动换行绘制文本。
     */
    public void drawWrapped(
        FontSpec font,
        GuiGraphics graphics,
        FormattedText text,
        int x,
        int y,
        int width,
        int color,
        boolean dropShadow
    ) {
        int lineHeight = Minecraft.getInstance().font.lineHeight;
        SdfTextMetrics metrics = SdfTextMetrics.forFont(font, lineHeight);
        List<FormattedCharSequence> lines = Language.getInstance().getVisualOrder(metrics.split(text, width));
        for (int i = 0; i < lines.size(); i++) {
            this.drawFormatted(font, graphics, lines.get(i), x, y + i * lineHeight, color, dropShadow);
        }
    }

    /**
     * 使用 AWT 字体居中绘制文本组件。
     *
     * @deprecated 请改用 {@link SdfTextRenderer#drawCentered(FontSpec, GuiGraphics, Component, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    public void drawCentered(GuiGraphics graphics, @Nullable Font font, Component text, int x, int y, int color) {
        this.drawCentered(FontSpec.fromNullableAwt(font), graphics, text, x, y, color);
    }

    /**
     * 使用指定字体规格以 {@code (x, y)} 为水平中心绘制文本组件。
     */
    public void drawCentered(FontSpec font, GuiGraphics graphics, Component text, int x, int y, int color) {
        this.drawCentered(font, graphics, text.getVisualOrderText(), x, y, color);
    }

    /**
     * 使用 AWT 字体居中绘制字符序列。
     *
     * @deprecated 请改用 {@link SdfTextRenderer#drawCentered(FontSpec, GuiGraphics, FormattedCharSequence, int, int, int)}。
     */
    @Deprecated(forRemoval = true)
    public void drawCentered(GuiGraphics graphics, @Nullable Font font, FormattedCharSequence text, int x, int y, int color) {
        this.drawCentered(FontSpec.fromNullableAwt(font), graphics, text, x, y, color);
    }

    /**
     * 使用指定字体规格以 {@code (x, y)} 为水平中心绘制字符序列。
     */
    public void drawCentered(FontSpec font, GuiGraphics graphics, FormattedCharSequence text, int x, int y, int color) {
        SdfTextMetrics metrics = SdfTextMetrics.forFont(font, Minecraft.getInstance().font.lineHeight);
        float drawX = x - metrics.width(text) / 2;
        this.drawFormattedPass(graphics, font, text, drawX, y, color, false, System.currentTimeMillis() / 300L);
    }

    private static int colorFromStyle(Style style, int defaultColor) {
        return style.getColor() != null ? style.getColor().getValue() | (defaultColor & 0xFF000000) : defaultColor;
    }

    private static int shadowColor(int color) {
        return (color & 0xFF000000) | ((color & 0x00FCFCFC) >> 2);
    }

    private static void drawAtlas(
        GuiGraphics graphics,
        SdfGlyphAtlas atlas,
        SdfTextLayout.PageQuads pq,
        int color,
        float originX,
        int originY
    ) {
        if (pq.quads().isEmpty()) {
            return;
        }
        // Resolve after layout, even on a cache hit: pages may be new, dirty or released.
        ResourceLocation texture = SdfAtlasTexture.uploadPage(atlas, pq.pageIndex());
        SdfTextRenderState state = new SdfTextRenderState(
            new Matrix4f(graphics.pose().last().pose()),
            pq.quads(),
            texture,
            color,
            originX,
            originY
        );
        GlStateBackup backup = new GlStateBackup();
        RenderSystem.backupGlState(backup);
        var previousShader = RenderSystem.getShader();
        int previousTexture = RenderSystem.getShaderTexture(0);
        try {
            // Managed GUI backgrounds must reach the GPU before immediate text.
            graphics.flush();
            if (ALFPipelines.getSdfTextShader() == null) {
                return;
            }
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA
            );
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShader(ALFPipelines::getSdfTextShader);
            RenderSystem.setShaderTexture(0, state.atlasTexture());
            BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, ALFPipelines.SDF_TEXT_FORMAT);
            state.buildVertices(builder);
            BufferUploader.drawWithShader(builder.buildOrThrow());
        } finally {
            RenderSystem.setShader(() -> previousShader);
            RenderSystem.setShaderTexture(0, previousTexture);
            RenderSystem.restoreGlState(backup);
        }
    }
}
