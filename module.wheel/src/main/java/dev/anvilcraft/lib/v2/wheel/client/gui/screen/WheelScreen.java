package dev.anvilcraft.lib.v2.wheel.client.gui.screen;

import com.mojang.blaze3d.platform.InputConstants;
import dev.anvilcraft.lib.v2.wheel.AnvilLibWheel;
import dev.anvilcraft.lib.v2.wheel.api.WheelActionContext;
import dev.anvilcraft.lib.v2.wheel.api.WheelEntry;
import dev.anvilcraft.lib.v2.wheel.api.WheelMenuModel;
import dev.anvilcraft.lib.v2.wheel.api.WheelOpenMode;
import dev.anvilcraft.lib.v2.wheel.api.WheelPageModel;
import dev.anvilcraft.lib.v2.wheel.client.gui.component.WheelFrostedBackground;
import dev.anvilcraft.lib.v2.wheel.client.gui.component.WheelPageLayer;
import dev.anvilcraft.lib.v2.wheel.client.gui.component.WheelWidget;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import javax.annotation.Nullable;

/** 轮盘界面，子类可自定义控件布局并按菜单内的条目索引同步预览。 */
@EventBusSubscriber(modid = AnvilLibWheel.MOD_ID, value = Dist.CLIENT)
public class WheelScreen extends Screen {
    private static final float WHEEL_INNER_RADIUS_SCALE = 0.135f;
    private static final float WHEEL_OUTER_RADIUS_SCALE = 0.385f;
    private static final int FOCUS_FADE_MS = 280;

    private final WheelMenuModel model;
    private final WheelOpenMode openMode;
    private final Deque<List<WheelEntry>> menuStack = new ArrayDeque<>();
    private final @Nullable Vec3 focusPoint;
    private final @Nullable WheelFocusDirections focusDirections;
    private final Vector2f focusCenter = new Vector2f();
    private final Vector2f focusOffset = new Vector2f();
    private float focusProgress;
    private long lastFocusUpdate = Util.getMillis();
    private boolean retainSelection;
    private int heldMouseX;
    private int heldMouseY;

    private WheelWidget wheelWidget;
    private int currentPageIndex;
    @Nullable
    private WheelFrostedBackground frostedBackground;

    public WheelScreen(WheelMenuModel model, WheelOpenMode openMode) {
        super(Component.empty());
        this.model = model;
        this.openMode = openMode;
        this.menuStack.addLast(this.model.rootEntries());
        var target = model.focusTarget();
        if (target == null && Minecraft.getInstance().hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            target = hit.getBlockPos();
        }
        this.focusPoint = target == null ? null : target.getCenter();
        var selection = model.focusSelection();
        this.focusDirections = selection == null || this.focusPoint == null ? null : new WheelFocusDirections(selection);
    }

    public static WheelScreen tap(WheelMenuModel model) {
        return new WheelScreen(model, WheelOpenMode.TAP);
    }

    public static WheelScreen hold(WheelMenuModel model) {
        return new WheelScreen(model, WheelOpenMode.HOLD);
    }

    public void triggerFromHoldRelease() {
        if (this.openMode != WheelOpenMode.HOLD) {
            return;
        }
        if (this.wheelWidget != null && this.isChoosingDirection()) {
            var window = this.minecraft.getWindow();
            this.updateDirectionSelection((int) (this.minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth()),
                (int) (this.minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight()));
        }
        this.triggerSelectedOrClose();
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        if (this.wheelWidget == null) {
            return;
        }
        long now = Util.getMillis();
        float step = (now - this.lastFocusUpdate) / (float) FOCUS_FADE_MS;
        this.lastFocusUpdate = now;
        boolean focused = this.model.focusEnabled() && isControlDown();
        this.focusProgress = Mth.clamp(this.focusProgress + (focused ? step : -step), 0f, 1f);
        float focus = this.updateFocusCenter();
        this.updateDirectionSelection(mouseX, mouseY);
        this.wheelWidget.setAlpha(1 - focus);
        this.wheelWidget.render(guiGraphics, mouseX, mouseY, partialTick);
        if (focus > 0 && this.minecraft.screen == this) {
            this.wheelWidget.renderFocusDot(guiGraphics, this.focusCenter.x, this.focusCenter.y, focus);
        }
        if (this.minecraft.screen == this && this.wheelWidget.shouldRender() && !this.wheelWidget.isClosingAnimationStarted()) {
            WheelHints.render(guiGraphics, this.wheelWidget.visibleRadius(), this.pageCountForCurrentMenu() > 1,
                this.model.focusEnabled(), focused, this.isChoosingDirection() ? this.model.focusSelection() : null,
                this.selectedEntryIndex());
        }
    }

    private static boolean isControlDown() {
        long window = Minecraft.getInstance().getWindow().getWindow();
        return InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_CONTROL) || InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    private float updateFocusCenter() {
        float focus = this.focusProgress * this.focusProgress * (3 - 2 * this.focusProgress);
        float x = this.focusOffset.x * focus;
        float y = this.focusOffset.y * focus;
        this.focusCenter.set(this.width * 0.5f + x, this.height * 0.5f + y);
        this.wheelWidget.setPointerOffset(x, y);
        return focus;
    }

    /** 按住 Ctrl 时，方向菜单以世界轴决定朝向，以滚轮切换同一朝向的变体。 */
    public boolean isChoosingDirection() {
        return this.model.focusEnabled() && this.focusDirections != null && this.menuStack.size() == 1
            && isControlDown();
    }

    private void updateDirectionSelection(int mouseX, int mouseY) {
        if (this.focusDirections != null && this.isChoosingDirection()) {
            this.holdSelectionAt(mouseX, mouseY);
            if (this.wheelWidget.isClosingAnimationStarted()) {
                return;
            }
            this.selectFocusEntry(this.focusDirections.pick(mouseX - this.focusCenter.x, mouseY - this.focusCenter.y, this.selectedEntryIndex()));
        } else {
            if (Math.hypot(mouseX - this.heldMouseX, mouseY - this.heldMouseY) > 2) {
                this.retainSelection = false;
            }
            this.wheelWidget.setPointerSelectionEnabled(!this.retainSelection);
        }
    }

    /** 保留初始选项或刚用滚轮选中的选项，直到鼠标实际移开。 */
    public void holdSelectionAt(double mouseX, double mouseY) {
        if (this.wheelWidget == null) {
            return;
        }
        this.heldMouseX = (int) mouseX;
        this.heldMouseY = (int) mouseY;
        this.retainSelection = true;
        this.wheelWidget.setPointerSelectionEnabled(false);
    }

    /** 当前页转换到菜单中的选中索引，未选中时返回 -1。 */
    protected final int selectedEntryIndex() {
        if (this.wheelWidget == null) {
            return -1;
        }
        int slot = this.wheelWidget.getCurrentSectionIndex();
        return slot < 0 ? -1 : this.currentPageIndex * this.model.slotsPerPage() + slot;
    }

    private void selectFocusEntry(int index) {
        if (index < 0 || index == this.selectedEntryIndex() || index >= this.model.rootEntries().size()
            || !this.model.rootEntries().get(index).isSelectable(this.openMode)) {
            return;
        }
        int slots = this.model.slotsPerPage();
        this.currentPageIndex = index / slots;
        this.wheelWidget.selectFocusEntry(this.currentPageIndex, index % slots);
    }

    @SubscribeEvent
    public static void projectFocus(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL
            || !(Minecraft.getInstance().screen instanceof WheelScreen screen)) {
            return;
        }
        screen.projectFocus(event.getProjectionMatrix(), event.getCamera());
    }

    private void projectFocus(Matrix4fc projection, Camera camera) {
        if (this.focusPoint == null || this.wheelWidget == null || this.focusProgress <= 0 && this.focusDirections == null) {
            return;
        }
        // 世界投影包含行走摇晃和受击倾斜。相机坐标旋转与地形渲染使用同一四元数。
        Matrix4f matrix = new Matrix4f(projection).rotate(camera.rotation().conjugate(new Quaternionf()));
        Vector4f clip = matrix.transform(new Vector4f(this.focusPoint.subtract(camera.getPosition()).toVector3f(), 1));
        var window = this.minecraft.getWindow();
        float halfWidth = (float) (window.getWidth() / (2 * window.getGuiScale()));
        float halfHeight = (float) (window.getHeight() / (2 * window.getGuiScale()));
        if (this.focusDirections != null) {
            this.focusDirections.project(matrix, clip, halfWidth, halfHeight);
        }
        this.focusOffset.zero();
        if (clip.isFinite() && clip.w > 0 && Math.abs(clip.z) <= clip.w) {
            this.focusOffset.set((1 + clip.x / clip.w) * halfWidth - this.width * 0.5f,
                (1 - clip.y / clip.w) * halfHeight - this.height * 0.5f);
        }
        this.updateFocusCenter();
    }

    @SubscribeEvent
    public static void captureWorld(RenderGuiEvent.Pre event) {
        if (Minecraft.getInstance().screen instanceof WheelScreen screen && screen.frostedBackground != null
            && (!screen.model.focusEnabled() || screen.focusProgress < 1 || !isControlDown())) {
            screen.frostedBackground.captureWorld(event.getGuiGraphics());
        }
    }

    @SubscribeEvent
    public static void hideFocusCrosshair(RenderGuiLayerEvent.Pre event) {
        if (event.getName().equals(VanillaGuiLayers.CROSSHAIR) && Minecraft.getInstance().screen instanceof WheelScreen screen
            && screen.model.focusEnabled() && (screen.focusProgress > 0 || isControlDown())) {
            event.setCanceled(true);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
            if (this.menuStack.size() > 1) {
                this.menuStack.removeLast();
                this.currentPageIndex = 0;
                this.rebuildWheelWidget();
            } else {
                this.onClose();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (this.wheelWidget != null) {
            this.wheelWidget.onClosing();
            return;
        }
        super.onClose();
    }

    @Override
    protected void init() {
        if (this.frostedBackground != null) {
            this.frostedBackground.close();
        }
        this.frostedBackground = new WheelFrostedBackground();
        int index = this.menuStack.size() == 1 ? this.initialEntryIndex() : -1;
        boolean select = index >= 0 && index < this.model.rootEntries().size()
            && this.model.rootEntries().get(index).isSelectable(this.openMode);
        if (select) {
            this.currentPageIndex = index / this.model.slotsPerPage();
        }
        this.rebuildWheelWidget();
        if (select) {
            this.wheelWidget.setCurrentIndex(index % this.model.slotsPerPage());
            var window = this.minecraft.getWindow();
            this.holdSelectionAt(
                this.minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth(),
                this.minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight()
            );
        }
    }

    @Override
    public void removed() {
        if (this.wheelWidget != null) {
            this.wheelWidget.setFrostedBackground(null);
        }
        if (this.frostedBackground != null) {
            this.frostedBackground.close();
            this.frostedBackground = null;
        }
        WheelPageLayer.close();
        super.removed();
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.openMode == WheelOpenMode.TAP && button == 0) {
            if (this.wheelWidget != null && this.isChoosingDirection()) {
                this.updateDirectionSelection((int) mouseX, (int) mouseY);
            }
            this.triggerSelectedOrClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) {
            return false;
        }
        if (this.wheelWidget == null || this.wheelWidget.isClosingAnimationStarted()) {
            return true;
        }
        int step = scrollY < 0 ? 1 : -1;
        var selection = this.model.focusSelection();
        if (selection != null && this.isChoosingDirection()) {
            this.updateDirectionSelection((int) mouseX, (int) mouseY);
            int current = this.selectedEntryIndex();
            if (current >= 0) {
                this.selectFocusEntry(selection.cycleVariant(current, step));
            }
            return true;
        }
        int totalPages = this.pageCountForCurrentMenu();
        if (totalPages > 1) {
            this.currentPageIndex = Math.floorMod(this.currentPageIndex + step, totalPages);
            this.wheelWidget.turnPage(step, mouseX, mouseY);
        } else {
            this.wheelWidget.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        this.holdSelectionAt(mouseX, mouseY);
        return true;
    }

    /** 关闭动画期间保持最后一次预览，避免重复执行选项。 */
    protected final boolean isClosing() {
        return this.wheelWidget != null && this.wheelWidget.isClosingAnimationStarted();
    }

    private void triggerSelectedOrClose() {
        if (this.isClosing()) {
            return;
        }
        if (this.wheelWidget == null) {
            this.onClose();
            return;
        }
        int selectedIndex = this.wheelWidget.getCurrentSectionIndex();
        if (selectedIndex < 0) {
            this.onClose();
            return;
        }

        WheelPageModel page = this.currentPage();
        WheelEntry entry = page.slot(selectedIndex);

        if (!entry.isSelectable(this.openMode)) {
            this.onClose();
            return;
        }

        if (this.openMode == WheelOpenMode.TAP && entry.hasSubmenu()) {
            this.menuStack.addLast(entry.submenu());
            this.currentPageIndex = 0;
            this.rebuildWheelWidget();
            return;
        }

        if (entry.action() != null) {
            entry.action().trigger(new WheelActionContext(
                this.currentPageIndex,
                selectedIndex,
                entry.id(),
                this.openMode
            ));
        }
        this.onClose();
    }

    private List<WheelWidget.RawSection> sectionsForPage(WheelPageModel page) {
        return page.slots().stream()
            .map(entry -> {
                var renderer = entry.renderer();
                return new WheelWidget.RawSection(
                    entry.label(),
                    renderer == null ? null : renderer::render,
                    entry.isSelectable(this.openMode)
                );
            })
            .toList();
    }

    /** 每次初始化根菜单时需要恢复的选项，默认不预选。 */
    protected int initialEntryIndex() {
        return -1;
    }

    /** 子类可按当前窗口尺寸调整半径、文字缩放与指针死区。翻页和动画由界面统一管理。 */
    protected WheelWidget createWheelWidget(List<WheelWidget.RawSection> sections) {
        return new WheelWidget(
            0,
            0,
            this.width,
            this.height,
            Math.min(this.width, this.height) * WHEEL_INNER_RADIUS_SCALE,
            Math.min(this.width, this.height) * WHEEL_OUTER_RADIUS_SCALE,
            sections,
            this.model.deadZone()
        );
    }

    private void rebuildWheelWidget() {
        this.retainSelection = false;
        List<WheelEntry> entries = this.currentMenuEntries();
        WheelPageModel page = this.currentPage();
        this.wheelWidget = this.createWheelWidget(this.sectionsForPage(page));
        this.wheelWidget.setFrostedBackground(this.frostedBackground);
        this.wheelWidget.setPageLayers(
            this.model.pageCount(entries), this.currentPageIndex,
            index -> this.sectionsForPage(this.model.page(entries, index))
        );
        this.wheelWidget.setSelectionEffectColor(this.model.selectionEffectColor());
        this.wheelWidget.setSelectionEffect(this.model.selectionEffect());
        this.wheelWidget.clearSelection();
    }

    private int pageCountForCurrentMenu() {
        return this.model.pageCount(this.currentMenuEntries());
    }

    private WheelPageModel currentPage() {
        List<WheelEntry> entries = this.currentMenuEntries();
        int pageCount = this.model.pageCount(entries);
        if (this.currentPageIndex >= pageCount) {
            this.currentPageIndex = 0;
        }
        return this.model.page(entries, this.currentPageIndex);
    }

    private List<WheelEntry> currentMenuEntries() {
        return this.menuStack.getLast();
    }
}
