package dev.anvilcraft.lib.v2.wheel.client.gui.component;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.anvilcraft.lib.v2.wheel.api.WheelSelectionEffect;
import dev.anvilcraft.lib.v2.wheel.client.init.LibShaders;
import dev.anvilcraft.lib.v2.wheel.util.MathUtil;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.renderer.CompiledShaderProgram;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntFunction;
import javax.annotation.Nullable;

@Slf4j
@SuppressWarnings(
    {
        "UnusedReturnValue",
        "unused"
    }
)
public class WheelWidget extends AbstractWidget {
    public static final int IGNORE_CURSOR_MOVE_LENGTH = 15;
    public static final int DEFAULT_SELECTION_EFFECT_COLOR = 0xFFFABC02;
    private static final float SELECTION_DOT_DIAMETER_RATIO = 0.9f;
    private static final float TAU = (float) (Math.PI * 2.0);
    private static final float ANGLE_AA_RAD = 0.06f;
    private static final Vector2f ROTATION_START = new Vector2f(0, 1);
    // 中心区域与扇区之间的白色不透明分隔圆环：半径在中心区基础上外扩的距离与线宽
    // （releases/26.1 的 SdfGraphics.stroke 实际厚度为入参一半）
    private static final float SEPARATOR_RING_GAP = 4f;
    private static final float SEPARATOR_RING_THICKNESS = 2f;
    // 高亮扇区内缘相对中心区的内缩量（贴合分隔圆环外侧）
    private static final float SECTION_INNER_INSET = 8f;
    // 未停住时高亮扇区外缘相对盘面外边缘的内缩量；停住后内外缘同步外扩 SETTLE_EXPAND 距离
    private static final float SECTION_OUTER_INSET = 2f;
    // 鼠标停住后高亮扇区内外缘同步向外扩张的距离与动画参数
    private static final float SETTLE_EXPAND = 2f;
    private static final long SETTLE_DELAY_MS = 500L;
    private static final long SETTLE_ANIM_MS = 200L;
    // 指向鼠标方向的尖括号箭头（贴在分隔圆环内侧）尺寸与线宽
    private static final float HOVER_CHEVRON_SIZE = 9f;
    private static final float HOVER_CHEVRON_THICKNESS = 4f;
    private static final float HOVER_CHEVRON_RING_GAP = 4f;
    // 中心悬停名缩放倍率
    private static final float CENTER_TITLE_SCALE = 1.4f;
    private static final int PAGE_TURN_MS = 280;
    private static final int FROSTED_TINT = 0x30FFFFFF;

    // 绘制深度分层：盘面/毛玻璃 < 分隔圆环 < 高亮 < 图标
    private static final float DISC_Z = 50f;
    private static final float RING_Z = 60f;
    private static final float SELECTION_Z = 80f;

    private final Minecraft minecraft = Minecraft.getInstance();
    private final Vector2f centerPos;
    private final float ringInnerRadius;
    private final float ringOuterRadius;
    private final int delay; // ms
    private final int animationMs; // ms
    private final int closingAnimationMs; // ms
    private final int ringColor;
    private int selectionEffectColor;
    private final float selectionAnimationSpeedFactor;
    private final int textColor;
    private final float textScale;
    private List<WheelSection> sections;
    private final float degreeOffsetAngle;
    private final Map<Integer, List<WheelSection>> pages = new HashMap<>();
    private @Nullable IntFunction<List<RawSection>> sectionsForPage;
    private int pageCount = 1;
    private int targetPage;
    private double startPage;
    private long turnTime;
    private int outgoingPage;
    private int outgoingSelection = -1;
    private float pageDepth;
    private float pointerOffsetX;
    private float pointerOffsetY;
    private boolean pointerSelectionEnabled = true;

    private long displayTime = System.currentTimeMillis();
    private float currentAngle = 0;
    @Getter
    private int currentSectionIndex = -1;
    // 环扇高亮当前渲染角度（弧度，轮盘坐标系），每帧向目标扇区平滑逼近
    private float selectionAngleRad = 0;
    // 最近一次选中扇区变化的时间，用于“鼠标停住”检测
    private long selectionChangeTime = System.currentTimeMillis();
    // 鼠标相对轮盘中心的方向角（弧度，与 WheelSection.angle 同坐标系），在死区内时为 null
    @Nullable
    private Float mouseAngleRad;
    private Vector2f selectionEffectPos;
    private boolean animationStarted = false;
    @Getter
    @Setter
    private boolean closingAnimationStarted = false;
    private final int deadZone;
    private WheelSelectionEffect selectionEffect = WheelSelectionEffect.DOT;
    @Nullable
    private WheelFrostedBackground frostedBackground;
    private boolean hasPreviousPage;
    private boolean hasNextPage;

    public WheelWidget(
        int x,
        int y,
        int width,
        int height,
        float ringInnerRadius,
        float ringOuterRadius,
        float textScale,
        List<RawSection> sections,
        int deadZone
    ) {
        this(x, y, width, height, Component.empty(), ringInnerRadius, ringOuterRadius, textScale, sections, deadZone);
    }

    public WheelWidget(
        int x,
        int y,
        int width,
        int height,
        float ringInnerRadius,
        float ringOuterRadius,
        float textScale,
        float degreeOffsetAngle,
        List<RawSection> sections,
        int deadZone
    ) {
        this(x, y, width, height, Component.empty(), ringInnerRadius, ringOuterRadius, textScale, degreeOffsetAngle, sections, deadZone);
    }

    public WheelWidget(int x, int y, int width, int height, float ringInnerRadius, float ringOuterRadius, List<RawSection> sections, int deadZone) {
        this(x, y, width, height, Component.empty(), ringInnerRadius, ringOuterRadius, sections, deadZone);
    }

    public WheelWidget(
        int x,
        int y,
        int width,
        int height,
        Component message,
        float ringInnerRadius,
        float ringOuterRadius,
        float textScale,
        float degreeOffsetAngle,
        List<RawSection> sections,
        int deadZone
    ) {
        this(
            x,
            y,
            width,
            height,
            message,
            ringInnerRadius,
            ringOuterRadius,
            150,
            300,
            150,
            0x69000000,
            DEFAULT_SELECTION_EFFECT_COLOR,
            5f,
            0xfdfdfd,
            textScale,
            degreeOffsetAngle,
            sections,
            deadZone
        );
    }

    public WheelWidget(
        int x,
        int y,
        int width,
        int height,
        Component message,
        float ringInnerRadius,
        float ringOuterRadius,
        List<RawSection> sections,
        int deadZone
    ) {
        this(
            x,
            y,
            width,
            height,
            message,
            ringInnerRadius,
            ringOuterRadius,
            150,
            300,
            150,
            0x69000000,
            DEFAULT_SELECTION_EFFECT_COLOR,
            5f,
            0xfdfdfd,
            1f,
            0f,
            sections,
            deadZone
        );
    }

    public WheelWidget(
        int x,
        int y,
        int width,
        int height,
        Component message,
        float ringInnerRadius,
        float ringOuterRadius,
        float degreeOffsetAngle,
        List<RawSection> sections,
        int deadZone
    ) {
        this(
            x,
            y,
            width,
            height,
            message,
            ringInnerRadius,
            ringOuterRadius,
            150,
            300,
            150,
            0x69000000,
            DEFAULT_SELECTION_EFFECT_COLOR,
            5f,
            0xfdfdfd,
            1f,
            degreeOffsetAngle,
            sections,
            deadZone
        );
    }

    public WheelWidget(
        int x,
        int y,
        int width,
        int height,
        float ringInnerRadius,
        float ringOuterRadius,
        int delay,
        int animationMs,
        int closingAnimationMs,
        int ringColor,
        int selectionEffectColor,
        float selectionAnimationSpeedFactor,
        int textColor,
        float textScale,
        List<RawSection> sections,
        int deadZone
    ) {
        this(
            x,
            y,
            width,
            height,
            Component.empty(),
            ringInnerRadius,
            ringOuterRadius,
            delay,
            animationMs,
            closingAnimationMs,
            ringColor,
            selectionEffectColor,
            selectionAnimationSpeedFactor,
            textColor,
            textScale,
            0f,
            sections,
            deadZone
        );
    }

    public WheelWidget(
        int x,
        int y,
        int width,
        int height,
        Component message,
        float ringInnerRadius,
        float ringOuterRadius,
        int delay,
        int animationMs,
        int closingAnimationMs,
        int ringColor,
        int selectionEffectColor,
        float selectionAnimationSpeedFactor,
        int textColor,
        float textScale,
        float degreeOffsetAngle,
        List<RawSection> sections,
        int deadZone
    ) {
        super(x, y, width, height, message);
        this.centerPos = new Vector2f(this.getX() + this.getWidth() / 2f, this.getY() + this.getHeight() / 2f);
        this.ringInnerRadius = Math.max(ringInnerRadius, IGNORE_CURSOR_MOVE_LENGTH);
        this.ringOuterRadius = ringOuterRadius;
        this.delay = delay;
        this.animationMs = animationMs;
        this.closingAnimationMs = closingAnimationMs;
        this.ringColor = ringColor;
        this.selectionEffectColor = selectionEffectColor;
        this.selectionAnimationSpeedFactor = selectionAnimationSpeedFactor;
        this.textColor = textColor;
        this.textScale = textScale;
        this.deadZone = deadZone;
        this.degreeOffsetAngle = degreeOffsetAngle;
        this.sections = this.buildSections(sections);
        this.selectionEffectPos = MathUtil.rotate(MathUtil.copy(ROTATION_START).mul(this.getSectionCircleRadius()), this.currentAngle);
    }

    private List<WheelSection> buildSections(List<RawSection> sections) {
        List<WheelSection> result = new ArrayList<>(sections.size());
        float degreeEachRotation = 360f / sections.size();
        for (int i = 0; i < sections.size(); i++) {
            RawSection section = sections.get(i);
            float rotation = MathUtil.clampWithProportion((degreeEachRotation * i + this.degreeOffsetAngle) % 360, 0, 360);
            Vector2f rotated = MathUtil.rotationDegrees(ROTATION_START, rotation)
                .mul(1, -1)
                .mul(this.getSectionCircleRadius())
                .add(this.centerPos);
            float detectionStart = (float) (Math.toRadians(rotation - degreeEachRotation / 2f) + Math.PI * 2);
            float detectionEnd = (float) (Math.toRadians(rotation + degreeEachRotation / 2f) + Math.PI * 2);
            // 单槽覆盖整圈，两端若同时取模就会把扇区缩成一条射线。
            detectionStart = sections.size() == 1 ? 0 : detectionStart % TAU;
            detectionEnd = sections.size() == 1 ? TAU : detectionEnd % TAU;
            result.add(new WheelSection(
                rotated,
                (float) (Math.toRadians(rotation) % (Math.PI * 2)),
                detectionStart,
                detectionEnd,
                section
            ));
        }
        return result;
    }

    public void renderDisc(
        GuiGraphics guiGraphics,
        float progress
    ) {
        this.renderDisc(guiGraphics, this.centerPos.x, this.centerPos.y, this.getDiscRadius() * progress, this.ringColor);
    }

    public void renderFrostedBackground(
        GuiGraphics guiGraphics,
        float progress
    ) {
        if (this.frostedBackground == null) {
            return;
        }
        try {
            Window window = this.minecraft.getWindow();
            float guiScale = (float) window.getGuiScale();
            Matrix4f matrix4f = guiGraphics.pose().last().pose();
            float radius = this.getDiscRadius() * progress * radiusScale(matrix4f, guiScale);
            if (radius <= 0) {
                return;
            }
            int blurredTextureId = this.frostedBackground.pageTexture(guiGraphics);
            if (blurredTextureId < 0) {
                return;
            }
            int tint = Math.round((FROSTED_TINT >>> 24) * (1 - this.pageDepth)) << 24 | 0xFFFFFF;
            float w = (float) window.getGuiScaledWidth();
            float h = (float) window.getGuiScaledHeight();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            CompiledShaderProgram frostedDiscShader = LibShaders.getFrostedDiscShader();
            if (frostedDiscShader == null) {
                RenderSystem.disableBlend();
                RenderSystem.enableDepthTest();
                log.error("Wheel frosted disc shader is not ready");
                return;
            }
            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder bufferBuilder = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            // 全屏 quad：GUI 顶部 (y=0) 对应纹理 v=1（纹理数据顶部），做 V 轴翻转
            bufferBuilder.addVertex(matrix4f, 0, 0, DISC_Z).setUv(0, 1).setColor(tint);
            bufferBuilder.addVertex(matrix4f, 0, h, DISC_Z).setUv(0, 0).setColor(tint);
            bufferBuilder.addVertex(matrix4f, w, h, DISC_Z).setUv(1, 0).setColor(tint);
            bufferBuilder.addVertex(matrix4f, w, 0, DISC_Z).setUv(1, 1).setColor(tint);
            RenderSystem.setShaderTexture(0, blurredTextureId);
            RenderSystem.setShader(frostedDiscShader);
            Vector2f center = screenCenter(matrix4f, this.centerPos.x, this.centerPos.y, guiScale);
            frostedDiscShader.safeGetUniform("Center").set(center.x, center.y);
            frostedDiscShader.safeGetUniform("FramebufferSize").set((float) window.getWidth(), (float) window.getHeight());
            frostedDiscShader.safeGetUniform("Radius").set(radius);
            frostedDiscShader.safeGetUniform("AntiAliasingRadius").set(1.25f);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
        } catch (Exception e) {
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            log.error("Wheel frosted background failed to render", e);
        }
    }

    public void renderSeparatorRing(
        GuiGraphics guiGraphics,
        float progress
    ) {
        // SdfGraphics.stroke 实际厚度为入参一半，此处直接以厚度/2 作为环带半宽
        float radius = (this.ringInnerRadius + SEPARATOR_RING_GAP) * progress;
        float halfThickness = SEPARATOR_RING_THICKNESS * 0.5f;
        WheelWidget.renderRing(
            guiGraphics,
            this.centerPos.x,
            this.centerPos.y,
            0x99FFFFFF,
            radius - halfThickness,
            radius + halfThickness
        );
    }

    public void renderSelectionEffect(GuiGraphics guiGraphics, float centerX, float centerY, int color, float ringWidth) {
        float dotDiameter = this.getSelectionDotDiameter(ringWidth) * 2.0f;
        float dotRadius = dotDiameter * 0.5f;
        Window window = this.minecraft.getWindow();
        float guiScale = (float) window.getGuiScale();
        Matrix4f matrix4f = guiGraphics.pose().last().pose();
        float x1 = centerX - dotRadius - 5;
        float y1 = centerY - dotRadius - 5;
        float x2 = centerX + dotRadius + 5;
        float y2 = centerY + dotRadius + 5;
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        CompiledShaderProgram selectionShader = LibShaders.getSelectionShader();
        if (selectionShader == null) {
            this.renderSelectionFallback(guiGraphics, centerX, centerY, color, dotRadius);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            return;
        }
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.QUADS,
            DefaultVertexFormat.POSITION_COLOR
        );
        bufferBuilder.addVertex(matrix4f, x1, y1, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x1, y2, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y2, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y1, SELECTION_Z).setColor(color);
        RenderSystem.setShader(selectionShader);
        Vector2f center = screenCenter(matrix4f, centerX, centerY, guiScale);
        selectionShader.safeGetUniform("Center").set(center.x, center.y);
        selectionShader
            .safeGetUniform("FramebufferSize")
            .set((float) window.getWidth(), (float) window.getHeight());
        selectionShader
            .safeGetUniform("Radius")
            .set(dotRadius * radiusScale(matrix4f, guiScale));
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    public void renderAnnularSectorSelection(
        GuiGraphics guiGraphics,
        float centerX,
        float centerY,
        int color,
        float innerRadius,
        float outerRadius,
        float centerAngleRad,
        float rangeAngleRad
    ) {
        float boundsRadius = outerRadius + 5;
        float x1 = centerX - boundsRadius;
        float y1 = centerY - boundsRadius;
        float x2 = centerX + boundsRadius;
        float y2 = centerY + boundsRadius;
        Window window = this.minecraft.getWindow();
        float guiScale = (float) window.getGuiScale();
        // Wheel section angle uses "up" as zero; shader atan uses +X as zero.
        float shaderCenterAngle = centerAngleRad + TAU / 4.0f;
        Matrix4f matrix4f = guiGraphics.pose().last().pose();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        CompiledShaderProgram annularSectorShader = LibShaders.getAnnularSectorShader();
        if (annularSectorShader == null) {
            this.renderAnnularSectorFallback(
                guiGraphics,
                centerX,
                centerY,
                color,
                innerRadius,
                outerRadius,
                centerAngleRad,
                rangeAngleRad
            );
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            return;
        }
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.QUADS,
            DefaultVertexFormat.POSITION_COLOR
        );
        bufferBuilder.addVertex(matrix4f, x1, y1, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x1, y2, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y2, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y1, SELECTION_Z).setColor(color);
        RenderSystem.setShader(annularSectorShader);
        Vector2f center = screenCenter(matrix4f, centerX, centerY, guiScale);
        annularSectorShader.safeGetUniform("Center").set(center.x, window.getHeight() - center.y);
        annularSectorShader
            .safeGetUniform("InnerRadius")
            .set(innerRadius * radiusScale(matrix4f, guiScale));
        annularSectorShader
            .safeGetUniform("OuterRadius")
            .set(outerRadius * radiusScale(matrix4f, guiScale));
        annularSectorShader
            .safeGetUniform("AntiAliasingRadius")
            .set(1.25f);
        annularSectorShader
            .safeGetUniform("AngleAntiAliasingRad")
            .set(ANGLE_AA_RAD);
        annularSectorShader
            .safeGetUniform("CenterAngleRad")
            .set(shaderCenterAngle);
        annularSectorShader
            .safeGetUniform("RangeAngleRad")
            .set(rangeAngleRad);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    public WheelWidget setSelectionEffect(WheelSelectionEffect selectionEffect) {
        this.selectionEffect = Objects.requireNonNull(selectionEffect, "selectionEffect");
        return this;
    }

    public WheelWidget setSelectionEffectColor(int selectionEffectColor) {
        this.selectionEffectColor = selectionEffectColor;
        return this;
    }

    public WheelWidget setFrostedBackground(@Nullable WheelFrostedBackground frostedBackground) {
        this.frostedBackground = frostedBackground;
        return this;
    }

    public WheelWidget setPageState(boolean hasPreviousPage, boolean hasNextPage) {
        this.hasPreviousPage = hasPreviousPage;
        this.hasNextPage = hasNextPage;
        return this;
    }

    /** 分页共用同一个控件，使滚动中再次翻页能从当前显示位置继续。 */
    public void setPageLayers(int pageCount, int initialPage, IntFunction<List<RawSection>> sectionsForPage) {
        this.pages.clear();
        this.pageCount = pageCount;
        this.targetPage = initialPage;
        this.startPage = initialPage;
        this.pages.put(initialPage, this.sections);
        this.sectionsForPage = sectionsForPage;
        this.setPageState(pageCount > 1, pageCount > 1);
    }

    public void turnPage(int direction) {
        this.movePages(Integer.signum(direction));
    }

    /** 先按指针选择新页扇区，指针在中心或空槽时沿用最近的合法槽位。 */
    public void turnPage(int direction, double mouseX, double mouseY) {
        int previousSlot = this.currentSectionIndex;
        this.turnPage(direction);
        this.setPointerSelectionEnabled(true);
        this.checkMousePos(mouseX, mouseY);
        if (this.currentSectionIndex < 0 && previousSlot >= 0) {
            this.setCurrentIndex(this.findNextSelectableIndex(previousSlot + 1, -1));
        }
    }

    /** 空间选向可以指向任意页，页码和槽位必须在同一次输入中更新。 */
    public void selectFocusEntry(int pageIndex, int slot) {
        int steps = Math.floorMod(pageIndex - Math.floorMod(this.targetPage, this.pageCount), this.pageCount);
        this.movePages(steps > this.pageCount / 2 ? steps - this.pageCount : steps);
        this.setCurrentIndex(slot);
    }

    private void movePages(int steps) {
        if (this.pageCount <= 1 || steps == 0) {
            return;
        }
        long now = Util.getMillis();
        this.startPage = this.pagePosition(now);
        this.turnTime = now;
        this.outgoingPage = this.targetPage;
        this.outgoingSelection = this.currentSectionIndex;
        this.targetPage += steps;
        this.sections = this.pageSections(this.targetPage);
        this.clearSelection();
    }

    private List<WheelSection> pageSections(int page) {
        if (this.sectionsForPage == null) {
            return this.sections;
        }
        return this.pages.computeIfAbsent(Math.floorMod(page, this.pageCount),
            index -> this.buildSections(this.sectionsForPage.apply(index)));
    }

    private double pagePosition(long now) {
        double t = Math.clamp((now - this.turnTime) / (double) PAGE_TURN_MS, 0, 1);
        return this.startPage + (this.targetPage - this.startPage) * t * t * (3 - 2 * t);
    }

    public void setPointerOffset(float x, float y) {
        this.pointerOffsetX = x;
        this.pointerOffsetY = y;
    }

    public void setPointerSelectionEnabled(boolean enabled) {
        this.pointerSelectionEnabled = enabled;
        if (!enabled) {
            this.mouseAngleRad = null;
        }
    }

    public WheelWidget setCurrentIndex(int index) {
        if (index < 0 || index >= this.sections.size()) return this;
        if (!this.sections.get(index).selectable()) return this;
        this.setCurrentSectionIndex(index);
        this.currentAngle = this.sections.get(index).angle;
        this.selectionEffectPos = MathUtil.rotate(MathUtil.copy(ROTATION_START).mul(this.getSectionCircleRadius()), this.currentAngle);
        return this;
    }

    public WheelWidget clearSelection() {
        this.setCurrentSectionIndex(-1);
        return this;
    }

    public float getSectionCircleRadius() {
        // 图标圆心所在圆周的半径：分隔圆环与盘面外缘之间扇区的中间位置
        return (this.ringOuterRadius + this.ringInnerRadius) * 0.5f;
    }

    private float getDiscRadius() {
        return this.ringOuterRadius;
    }

    public int getSectionSize() {
        return this.sections.size();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) {
            return true;
        }
        int direction = scrollY > 0 ? 1 : -1;
        int index = this.currentSectionIndex;
        if (index < 0) {
            index = direction > 0 ? -1 : 0;
        }
        int next = this.findNextSelectableIndex(index, direction);
        if (next >= 0) {
            this.setCurrentSectionIndex(next);
            this.currentAngle = this.sections.get(next).angle;
        }
        return true;
    }

    public void checkMousePos(double mouseX, double mouseY) {
        if (this.closingAnimationStarted || !this.pointerSelectionEnabled) {
            return;
        }
        float centerX = this.centerPos.x + this.pointerOffsetX;
        float centerY = this.centerPos.y + this.pointerOffsetY;
        Vector2f cursorPos = new Vector2f((float) mouseX - centerX, (float) mouseY - centerY);
        if (cursorPos.length() < this.deadZone * this.layoutScale()) {
            this.mouseAngleRad = null;
            this.setCurrentSectionIndex(-1);
            return;
        }
        Vector2f rotationStart = new Vector2f(0, 1);
        cursorPos.normalize();
        double rot = Math.acos(rotationStart.dot(cursorPos) / (rotationStart.length() * cursorPos.length()));
        double rotation = cursorPos.x < 0 ? Math.PI - rot : Math.PI + rot;
        this.mouseAngleRad = (float) (rotation % (Math.PI * 2));
        for (WheelSection section : this.sections) {
            // 跨越 0° 的扇区由圆周末尾与开头两段组成。
            boolean containsRotation = section.angleStart > section.angleEnd
                ? rotation >= section.angleStart || rotation <= section.angleEnd
                : rotation >= section.angleStart && rotation <= section.angleEnd;
            if (containsRotation && section.selectable) {
                this.currentAngle = section.angle;
                this.setCurrentSectionIndex(this.sections.indexOf(section));
                return;
            }
        }
        this.setCurrentSectionIndex(-1);
    }

    private void setCurrentSectionIndex(int index) {
        if (this.currentSectionIndex == index) {
            return;
        }
        this.currentSectionIndex = index;
        this.selectionChangeTime = System.currentTimeMillis();
    }

    private int findNextSelectableIndex(int start, int direction) {
        if (this.sections.isEmpty()) {
            return -1;
        }
        int idx = start;
        for (int i = 0; i < this.sections.size(); i++) {
            idx = (idx + direction + this.sections.size()) % this.sections.size();
            if (this.sections.get(idx).selectable) {
                return idx;
            }
        }
        return -1;
    }

    public boolean shouldRender() {
        if (this.animationStarted) return true;
        return (this.displayTime + this.delay) <= System.currentTimeMillis();
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.checkMousePos(mouseX, mouseY);
        this.renderWidget(guiGraphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderClosingAnimation(guiGraphics);
        if (!this.shouldRender()) {
            return;
        }
        if (this.closingAnimationStarted) return;
        if (!this.animationStarted) {
            this.animationStarted = true;
            this.displayTime = System.currentTimeMillis();
        }
        float elapsed = System.currentTimeMillis() - this.displayTime;
        float progress = this.animationMs > 0 ? Math.min(1, elapsed / this.animationMs) : 1;
        this.renderPages(guiGraphics, 1 - (1 - progress) * (1 - progress));
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {
    }

    public void renderClosingAnimation(GuiGraphics graphics) {
        if (!this.closingAnimationStarted) {
            return;
        }
        float remaining = this.closingAnimationMs <= 0 ? 0
            : 1 - (System.currentTimeMillis() - this.displayTime) / (float) this.closingAnimationMs;
        if (remaining <= 0) {
            this.minecraft.setScreen(null);
            return;
        }
        this.renderPages(graphics, 1 - (1 - remaining) * (1 - remaining));
    }

    private int sideLayers() {
        if (!this.hasPreviousPage && !this.hasNextPage) {
            return 0;
        }
        return this.pageCount >= 4 ? 2 : 1;
    }

    float layoutScale() {
        int layers = this.sideLayers();
        float extent = WheelPageLayer.offset(layers) + WheelPageLayer.scale(layers);
        float horizontalMargin = Math.max(4f, this.getWidth() * 0.04f);
        float available = Math.min((this.getWidth() * 0.5f - horizontalMargin) / extent, (this.getHeight() - 8) * 0.5f);
        return Math.clamp(available / this.ringOuterRadius, 0f, 1f);
    }

    /** 提示文字按适配窗口后的盘面边缘排版，避免盖住选项图标。 */
    public float visibleRadius() {
        return this.ringOuterRadius * this.layoutScale();
    }

    private void renderPages(GuiGraphics graphics, float progress) {
        try {
            if (this.frostedBackground != null && this.alpha > 0 && progress > 0) {
                this.frostedBackground.pageTexture(graphics);
            }
            this.drawPages(graphics, progress);
        } finally {
            if (this.frostedBackground != null) {
                this.frostedBackground.endFrame();
            }
        }
    }

    private void drawPages(GuiGraphics graphics, float progress) {
        if (this.alpha <= 0 || progress <= 0) {
            return;
        }
        double position = this.pagePosition(Util.getMillis());
        int left = (int) Math.floor(position);
        int right = (int) Math.ceil(position);
        int nearest = (int) Math.round(position);
        int layers = this.sideLayers();
        float fit = this.layoutScale();
        if (fit <= 0) {
            return;
        }
        for (int level = layers; level >= 1; level--) {
            int previous = nearest - level;
            int next = nearest + level;
            if (this.hasPreviousPage && previous < left) {
                this.drawPageAt(graphics, position, previous, layers, fit, progress);
            }
            if (this.hasNextPage && next > right) {
                this.drawPageAt(graphics, position, next, layers, fit, progress);
            }
        }
        // 翻动的两页在整个过渡期间保持相同的绘制顺序，跨半页只替换最远处已经淡出的页面。
        this.drawPageAt(graphics, position, left, layers, fit, progress);
        if (right != left) {
            this.drawPageAt(graphics, position, right, layers, fit, progress);
        }
    }

    private void drawPageAt(GuiGraphics graphics, double position, int page, int layers, float fit, float progress) {
        float distance = (float) (page - position);
        float depth = Math.abs(distance);
        float opacity = this.alpha * WheelPageLayer.opacity(depth, layers);
        if (opacity <= 0) {
            return;
        }
        float layoutRadius = this.ringOuterRadius * fit * progress;
        float tier = Math.min(depth, layers);
        float scale = WheelPageLayer.scale(tier);
        float side = distance < 0 ? -1 : 1;
        float offset = side * WheelPageLayer.offset(tier) * layoutRadius;
        float radius = scale * layoutRadius;
        float neighbor = depth - 1;
        float neighborOffset = Math.signum(neighbor) * WheelPageLayer.offset(Math.abs(neighbor));
        float neighborRadius = WheelPageLayer.scale(Math.abs(neighbor));
        boolean masked = depth > 0 || this.alpha < 1;
        if (depth >= 1) {
            float x = this.centerPos.x + offset;
            graphics.enableScissor((int) Math.floor(x - radius - 3), (int) Math.floor(this.centerPos.y - radius - 3),
                (int) Math.ceil(x + radius + 3), (int) Math.ceil(this.centerPos.y + radius + 3));
        }
        var pose = graphics.pose();
        this.pageDepth = Math.min(depth, 1);
        boolean captured = false;
        boolean completed = false;
        pose.pushPose();
        pose.translate(this.centerPos.x + offset, this.centerPos.y, 0);
        pose.scale(fit * scale, fit * scale, 1);
        pose.translate(-this.centerPos.x, -this.centerPos.y, 0);
        try {
            if (masked) {
                WheelPageLayer.begin(graphics);
                captured = true;
            }
            this.renderDisc(graphics, progress);
            if (depth < 1) {
                this.renderFrostedBackground(graphics, progress);
            }
            this.renderSeparatorRing(graphics, progress);
            float rim = this.ringOuterRadius * progress;
            renderRing(graphics, this.centerPos.x, this.centerPos.y, 0x99F1F5FC, Math.max(0f, rim - 1.25f), rim + 1.25f);
            List<WheelSection> contents = this.pageSections(page);
            int selected = -1;
            if (page == this.targetPage) {
                selected = this.currentSectionIndex;
            } else if (page == this.outgoingPage && depth < 1) {
                selected = this.outgoingSelection;
            }
            if (page == this.targetPage && progress == 1) {
                this.renderHoverChevron(graphics);
            }
            if (selected >= 0) {
                if (page == this.targetPage && progress == 1) {
                    this.renderSelection(graphics);
                } else {
                    this.renderSectionSelection(graphics, contents.get(selected), progress);
                }
            }
            int size = this.getRendererSize((this.ringOuterRadius - this.ringInnerRadius) * progress, contents.size(), progress);
            for (WheelSection section : contents) {
                if (section.renderer() == null) {
                    continue;
                }
                float x = (section.center.x - this.centerPos.x) * progress;
                float y = (section.center.y - this.centerPos.y) * progress;
                // 背页图标完全处在前一张圆盘内时，可省去对应方块和实体的模型提取。
                if (depth >= 1 && Math.hypot(offset + x * fit * scale - side * neighborOffset * layoutRadius, y * fit * scale)
                    + size * fit * scale * 0.71f < neighborRadius * layoutRadius) {
                    continue;
                }
                pose.pushPose();
                try {
                    pose.translate(this.centerPos.x + x, this.centerPos.y + y, 0);
                    section.renderer().render(graphics, pose, size, size);
                } finally {
                    pose.popPose();
                }
            }
            if (selected >= 0 && depth < 0.5f) {
                float title = 1 - 2 * depth;
                this.renderCenterTitle(graphics, contents.get(selected), progress * title * title * (3 - 2 * title));
            }
            completed = true;
        } finally {
            pose.popPose();
            this.pageDepth = 0;
            try {
                if (captured) {
                    if (completed) {
                        WheelPageLayer.finish(graphics, this.centerPos, layoutRadius, side, depth, neighborOffset, neighborRadius, opacity);
                    } else {
                        WheelPageLayer.abort(graphics);
                    }
                }
            } finally {
                if (depth >= 1) {
                    graphics.disableScissor();
                }
            }
        }
    }

    private void renderSectionSelection(GuiGraphics graphics, WheelSection section, float progress) {
        if (this.selectionEffect == WheelSelectionEffect.ANNULAR_SECTOR) {
            float settle = this.settleProgress();
            float expand = settle * SETTLE_EXPAND;
            this.renderAnnularSectorSelection(graphics, this.centerPos.x, this.centerPos.y, this.getSelectionSectorColor(settle),
                (this.ringInnerRadius + SECTION_INNER_INSET + expand) * progress,
                (this.ringOuterRadius - SECTION_OUTER_INSET + expand) * progress, section.angle,
                section.halfAngle());
        } else {
            Vector2f direction = MathUtil.rotate(MathUtil.copy(ROTATION_START), section.angle).mul(1, -1);
            Vector2f center = direction.mul(this.getSectionCircleRadius() * progress).add(this.centerPos);
            this.renderSelectionEffect(graphics, center.x, center.y, this.selectionEffectColor,
                (this.ringOuterRadius - this.ringInnerRadius) * progress);
        }
    }

    private void renderSelection(GuiGraphics guiGraphics) {
        if (this.selectionEffect == WheelSelectionEffect.ANNULAR_SECTOR) {
            this.renderSelectionAnnularSector(guiGraphics);
            return;
        }
        float selectionEffectAngle = MathUtil.angle(MathUtil.copy(ROTATION_START), this.selectionEffectPos);

        float diffAngle = this.currentAngle - selectionEffectAngle;

        if (diffAngle > Math.PI) {
            diffAngle -= (float) (Math.PI * 2);
        } else if (diffAngle < -Math.PI) {
            diffAngle += (float) (Math.PI * 2);
        }

        this.selectionEffectPos = MathUtil.rotate(this.selectionEffectPos, diffAngle / this.selectionAnimationSpeedFactor);

        Vector2f pos = MathUtil.copy(this.selectionEffectPos).mul(1, -1).add(this.centerPos);

        this.renderSelectionEffect(
            guiGraphics,
            pos.x,
            pos.y,
            this.selectionEffectColor,
            this.ringOuterRadius - this.ringInnerRadius
        );
    }

    private void renderSelectionAnnularSector(GuiGraphics guiGraphics) {
        WheelSection currentSection = this.sections.get(this.currentSectionIndex);
        // 渲染角度沿最短路径向目标扇区角度平滑逼近，高亮在两个扇区间滑动
        float diffAngle = this.normalizeSignedAngle(currentSection.angle - this.selectionAngleRad);
        this.selectionAngleRad += diffAngle / this.selectionAnimationSpeedFactor;

        float rangeAngle = currentSection.halfAngle();
        // 选区停稳后贴合盘面外缘，半透明的填色仍能看见方块后的世界。
        float settle = this.settleProgress();
        float expand = settle * SETTLE_EXPAND;
        this.renderAnnularSectorSelection(
            guiGraphics,
            this.centerPos.x,
            this.centerPos.y,
            this.getSelectionSectorColor(settle),
            this.ringInnerRadius + SECTION_INNER_INSET + expand,
            this.ringOuterRadius - SECTION_OUTER_INSET + expand,
            this.selectionAngleRad,
            rangeAngle
        );
    }

    private int getSelectionSectorColor(float settle) {
        int baseAlpha = (this.selectionEffectColor >>> 24) & 0xFF;
        int alpha = Math.round(baseAlpha * (0.14f + 0.18f * settle));
        return (alpha << 24) | (this.selectionEffectColor & 0xFFFFFF);
    }

    /**
     * 鼠标停住（选中扇区在 SETTLE_DELAY_MS 内未变化）后，0→1 的平滑外推动画进度。
     */
    private float settleProgress() {
        long elapsed = System.currentTimeMillis() - this.selectionChangeTime;
        float p = Mth.clamp((elapsed - SETTLE_DELAY_MS) / (float) SETTLE_ANIM_MS, 0.0f, 1.0f);
        return p * p * (3.0f - 2.0f * p);
    }

    private float normalizeSignedAngle(float angle) {
        float normalized = angle % TAU;
        if (normalized > Math.PI) {
            normalized -= TAU;
        } else if (normalized < -Math.PI) {
            normalized += TAU;
        }
        return normalized;
    }

    private void renderCenterTitle(GuiGraphics guiGraphics, WheelSection section, float progress) {
        Component title = section.subTitle();
        if (title == null || title.getString().isEmpty()) {
            return;
        }
        PoseStack poseStack = guiGraphics.pose();
        poseStack.pushPose();
        poseStack.translate(this.centerPos.x, this.centerPos.y, 0);
        float scale = this.textScale * CENTER_TITLE_SCALE;
        poseStack.scale(scale, scale, 1);
        // 文字位置以顶边为基准，向上移动半个行高使标题居中。
        int textY = -this.minecraft.font.lineHeight / 2;
        guiGraphics.drawCenteredString(this.minecraft.font, title, 1, textY + 1, Math.round(0x99 * progress) << 24);
        guiGraphics.drawCenteredString(this.minecraft.font, title, 0, textY, (Math.round(0xff * progress) << 24) | this.textColor);
        poseStack.popPose();
    }

    /**
     * 在分隔圆环内侧渲染一个指向鼠标方向的尖括号箭头。
     */
    private void renderHoverChevron(GuiGraphics guiGraphics) {
        if (this.mouseAngleRad == null) {
            return;
        }
        // 与扇区排布同一坐标系换算屏幕方向：正上方为 0
        Vector2f dir = MathUtil.rotate(MathUtil.copy(ROTATION_START), this.mouseAngleRad).mul(1, -1);
        Vector2f perp = new Vector2f(-dir.y, dir.x);
        float tipDist = this.ringInnerRadius - HOVER_CHEVRON_RING_GAP;
        Vector2f tip = new Vector2f(dir).mul(tipDist).add(this.centerPos);
        Vector2f base = new Vector2f(dir).mul(tipDist - HOVER_CHEVRON_SIZE).add(this.centerPos);
        Vector2f wingA = new Vector2f(base).add(new Vector2f(perp).mul(HOVER_CHEVRON_SIZE * 0.8f));
        Vector2f wingB = new Vector2f(base).add(new Vector2f(perp).mul(-HOVER_CHEVRON_SIZE * 0.8f));
        float halfThickness = HOVER_CHEVRON_THICKNESS * 0.5f;
        this.renderSegment(guiGraphics, wingA.x, wingA.y, tip.x, tip.y, 0xBFFFFFFF, halfThickness);
        this.renderSegment(guiGraphics, wingB.x, wingB.y, tip.x, tip.y, 0xBFFFFFFF, halfThickness);
    }

    private void renderSegment(
        GuiGraphics guiGraphics,
        float x0,
        float y0,
        float x1,
        float y1,
        int color,
        float halfThickness
    ) {
        Window window = this.minecraft.getWindow();
        float guiScale = (float) window.getGuiScale();
        float margin = halfThickness + 5;
        float minX = Math.min(x0, x1) - margin;
        float minY = Math.min(y0, y1) - margin;
        float maxX = Math.max(x0, x1) + margin;
        float maxY = Math.max(y0, y1) + margin;
        Matrix4f matrix4f = guiGraphics.pose().last().pose();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        CompiledShaderProgram segmentShader = LibShaders.getSegmentShader();
        if (segmentShader == null) {
            this.renderSegmentFallback(guiGraphics, x0, y0, x1, y1, color, halfThickness);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            return;
        }
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        bufferBuilder.addVertex(matrix4f, minX, minY, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, minX, maxY, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, maxX, maxY, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, maxX, minY, SELECTION_Z).setColor(color);
        RenderSystem.setShader(segmentShader);
        Vector2f point0 = screenCenter(matrix4f, x0, y0, guiScale);
        segmentShader.safeGetUniform("Point0").set(point0.x, point0.y);
        Vector2f point1 = screenCenter(matrix4f, x1, y1, guiScale);
        segmentShader.safeGetUniform("Point1").set(point1.x, point1.y);
        segmentShader.safeGetUniform("LineWidth").set(halfThickness * 2f * radiusScale(matrix4f, guiScale));
        segmentShader.safeGetUniform("FramebufferSize").set((float) window.getWidth(), (float) window.getHeight());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    private float getSelectionDotDiameter(float ringWidth) {
        return ringWidth * SELECTION_DOT_DIAMETER_RATIO;
    }

    private int getRendererSize(float ringWidth, int slots, float progress) {
        float diameter = this.getSelectionDotDiameter(ringWidth);
        if (slots > 2) {
            double chord = 2 * this.getSectionCircleRadius() * progress * Math.sin(Math.PI / slots);
            diameter = (float) Math.min(diameter, chord * 0.9);
        }
        return Math.max(1, Math.round(diameter));
    }

    public void onClosing() {
        if (this.shouldRender() && !this.closingAnimationStarted) {
            this.displayTime = System.currentTimeMillis();
            this.closingAnimationStarted = true;
        } else {
            this.minecraft.setScreen(null);
        }
    }

    /** 用实际世界投影的图形界面坐标绘制专注白点。 */
    public void renderFocusDot(GuiGraphics graphics, float x, float y, float opacity) {
        this.renderDisc(graphics, x, y, 2f, Math.round(255 * opacity) << 24 | 0xFFFFFF);
    }

    private void renderDisc(GuiGraphics guiGraphics, float centerX, float centerY, float radius, int color) {
        Window window = this.minecraft.getWindow();
        float guiScale = (float) window.getGuiScale();
        Matrix4f matrix4f = guiGraphics.pose().last().pose();
        float x1 = centerX - radius - 5;
        float y1 = centerY - radius - 5;
        float x2 = centerX + radius + 5;
        float y2 = centerY + radius + 5;
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        CompiledShaderProgram discShader = LibShaders.getDiscShader();
        if (discShader == null) {
            this.renderDiscFallback(guiGraphics, centerX, centerY, radius, color);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            return;
        }
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.QUADS,
            DefaultVertexFormat.POSITION_COLOR
        );
        bufferBuilder.addVertex(matrix4f, x1, y1, DISC_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x1, y2, DISC_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y2, DISC_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y1, DISC_Z).setColor(color);
        RenderSystem.setShader(discShader);
        Vector2f center = screenCenter(matrix4f, centerX, centerY, guiScale);
        discShader.safeGetUniform("Center").set(center.x, center.y);
        discShader.safeGetUniform("FramebufferSize").set((float) window.getWidth(), (float) window.getHeight());
        discShader.safeGetUniform("Radius").set(radius * radiusScale(matrix4f, guiScale));
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    private void renderDiscFallback(GuiGraphics guiGraphics, float centerX, float centerY, float radius, int centerColor) {
        Matrix4f matrix4f = guiGraphics.pose().last().pose();
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.TRIANGLE_FAN,
            DefaultVertexFormat.POSITION_COLOR
        );
        int edgeColor = centerColor & 0x00FFFFFF;
        int segments = 48;
        bufferBuilder.addVertex(matrix4f, centerX, centerY, DISC_Z).setColor(centerColor);
        for (int i = 0; i <= segments; i++) {
            float angle = (float) (Math.PI * 2 * i / segments);
            float sin = (float) Math.sin(angle);
            float cos = (float) Math.cos(angle);
            bufferBuilder.addVertex(matrix4f, centerX + cos * radius, centerY + sin * radius, DISC_Z).setColor(edgeColor);
        }
        RenderSystem.setShader(net.minecraft.client.renderer.CoreShaders.POSITION_COLOR);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
    }

    private void renderSelectionFallback(GuiGraphics guiGraphics, float centerX, float centerY, int color, float radius) {
        this.renderDiscFallback(guiGraphics, centerX, centerY, radius, color);
    }

    private void renderAnnularSectorFallback(
        GuiGraphics guiGraphics,
        float centerX,
        float centerY,
        int color,
        float innerRadius,
        float outerRadius,
        float centerAngleRad,
        float rangeAngleRad
    ) {
        Matrix4f matrix4f = guiGraphics.pose().last().pose();
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.TRIANGLE_STRIP,
            DefaultVertexFormat.POSITION_COLOR
        );
        int segments = 48;
        float startAngle = centerAngleRad - rangeAngleRad;
        float sweepAngle = rangeAngleRad * 2;
        for (int i = 0; i <= segments; i++) {
            float angle = startAngle + sweepAngle * i / segments;
            float sin = (float) Math.sin(angle);
            float cos = (float) Math.cos(angle);
            bufferBuilder.addVertex(matrix4f, centerX + cos * outerRadius, centerY + sin * outerRadius, SELECTION_Z).setColor(color);
            bufferBuilder.addVertex(matrix4f, centerX + cos * innerRadius, centerY + sin * innerRadius, SELECTION_Z).setColor(color);
        }
        RenderSystem.setShader(net.minecraft.client.renderer.CoreShaders.POSITION_COLOR);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
    }

    private void renderSegmentFallback(
        GuiGraphics guiGraphics,
        float x0,
        float y0,
        float x1,
        float y1,
        int color,
        float halfThickness
    ) {
        Vector2f dir = new Vector2f(x1 - x0, y1 - y0);
        float length = dir.length();
        if (length <= 0) {
            log.warn("Wheel segment fallback skipped: zero-length segment");
            return;
        }
        dir.div(length);
        Vector2f perp = new Vector2f(-dir.y, dir.x).mul(halfThickness);
        Matrix4f matrix4f = guiGraphics.pose().last().pose();
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.TRIANGLE_STRIP,
            DefaultVertexFormat.POSITION_COLOR
        );
        bufferBuilder.addVertex(matrix4f, x0 + perp.x, y0 + perp.y, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x0 - perp.x, y0 - perp.y, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x1 + perp.x, y1 + perp.y, SELECTION_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x1 - perp.x, y1 - perp.y, SELECTION_Z).setColor(color);
        RenderSystem.setShader(net.minecraft.client.renderer.CoreShaders.POSITION_COLOR);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
    }

    private static Vector2f screenCenter(Matrix4f pose, float x, float y, float guiScale) {
        return new Vector2f(pose.m00() * x + pose.m10() * y + pose.m30(), pose.m01() * x + pose.m11() * y + pose.m31()).mul(guiScale);
    }

    private static float radiusScale(Matrix4f pose, float guiScale) {
        return (float) Math.hypot(pose.m00(), pose.m01()) * guiScale;
    }

    public static void renderRing(
        GuiGraphics guiGraphics,
        float centerX,
        float centerY,
        int color,
        float innerDiameter,
        float outerDiameter
    ) {
        PoseStack poseStack = guiGraphics.pose();
        Matrix4f matrix4f = poseStack.last().pose();
        float x1 = centerX - outerDiameter - 5;
        float y1 = centerY - outerDiameter - 5;
        float x2 = centerX + outerDiameter + 5;
        float y2 = centerY + outerDiameter + 5;
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        CompiledShaderProgram ringShader = LibShaders.getRingShader();
        if (ringShader == null) {
            renderRingFallback(guiGraphics, centerX, centerY, color, innerDiameter, outerDiameter);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            return;
        }
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.QUADS,
            DefaultVertexFormat.POSITION_COLOR
        );
        bufferBuilder.addVertex(matrix4f, x1, y1, RING_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x1, y2, RING_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y2, RING_Z).setColor(color);
        bufferBuilder.addVertex(matrix4f, x2, y1, RING_Z).setColor(color);

        Window window = Minecraft.getInstance().getWindow();
        float guiScale = (float) window.getGuiScale();
        RenderSystem.setShader(ringShader);

        Vector2f center = screenCenter(matrix4f, centerX, centerY, guiScale);
        ringShader.safeGetUniform("Center").set(center.x, window.getHeight() - center.y);
        ringShader
            .safeGetUniform("InnerDiameter")
            .set(innerDiameter * radiusScale(matrix4f, guiScale));
        ringShader
            .safeGetUniform("OuterDiameter")
            .set(outerDiameter * radiusScale(matrix4f, guiScale));

        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    private static void renderRingFallback(
        GuiGraphics guiGraphics,
        float centerX,
        float centerY,
        int color,
        float innerDiameter,
        float outerDiameter
    ) {
        PoseStack poseStack = guiGraphics.pose();
        Matrix4f matrix4f = poseStack.last().pose();
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder bufferBuilder = tesselator.begin(
            VertexFormat.Mode.TRIANGLE_STRIP,
            DefaultVertexFormat.POSITION_COLOR
        );
        float innerRadius = innerDiameter;
        float outerRadius = outerDiameter;
        int segments = 96;
        for (int i = 0; i <= segments; i++) {
            float angle = (float) (Math.PI * 2 * i / segments);
            float sin = (float) Math.sin(angle);
            float cos = (float) Math.cos(angle);
            bufferBuilder.addVertex(matrix4f, centerX + cos * outerRadius, centerY + sin * outerRadius, RING_Z).setColor(color);
            bufferBuilder.addVertex(matrix4f, centerX + cos * innerRadius, centerY + sin * innerRadius, RING_Z).setColor(color);
        }
        RenderSystem.setShader(net.minecraft.client.renderer.CoreShaders.POSITION_COLOR);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferUploader.drawWithShader(Objects.requireNonNull(bufferBuilder.build()));
    }

    @FunctionalInterface
    public interface SectionRenderer {
        void render(GuiGraphics graphics, PoseStack pose, int width, int height);
    }

    public record WheelSection(
        Vector2f center, float angle, float angleStart, float angleEnd, Component subTitle,
        @Nullable SectionRenderer renderer, boolean selectable
    ) {
        public WheelSection(Vector2f center, float angle, float angleStart, float angleEnd, RawSection section) {
            this(center, angle, angleStart, angleEnd, section.name(), section.renderer(), section.selectable());
        }

        private float halfAngle() {
            float span = this.angleEnd - this.angleStart;
            return (span < 0 ? TAU + span : span) * 0.5f;
        }
    }

    public record RawSection(Component name, @Nullable SectionRenderer renderer, boolean selectable) {
        public RawSection(Component name, @Nullable SectionRenderer renderer) {
            this(name, renderer, true);
        }
    }

}
