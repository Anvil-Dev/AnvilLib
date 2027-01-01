package dev.anvilcraft.lib.v2.font.screen;

import com.mojang.blaze3d.platform.InputConstants;
import dev.anvilcraft.lib.v2.font.AnvilLibFont;
import dev.anvilcraft.lib.v2.font.AnvilLibFontConfig.PixelFontRenderMode;
import dev.anvilcraft.lib.v2.font.FontManager;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.sdf.SdfGlyphAtlas;
import dev.anvilcraft.lib.v2.font.sdf.SdfGuiFont;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/// AnvilLib 字体配置界面：
/// - 左上：字体优先级列表（支持上移、下移、移除，每个条目以对应字体预览）
/// - 左下：使用当前生效字体链的多行实时文本测试框 + “文字渲染测试界面”按钮
/// - 右侧：支持实时搜索的系统字体选择器及像素字体渲染方式
/// - 界面其余所有文本（标题、生效链路、分组标题、搜索框、按钮等）均使用当前生效字体链渲染
@ApiStatus.Internal
public class FontConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 20;
    private static final int SCROLLBAR_WIDTH = 5;
    private static final int BORDER_COLOR = 0xFF5A6078;
    private static final int PANEL_BG = 0xCC14161F;
    private static final int ROW_BG = 0xCC1D202D;
    private static final int ROW_HOVER_BG = 0xCC2E344B;
    private static final int ROW_SELECTED_BG = 0xCC233245;
    private static final int PLACEHOLDER_COLOR = 0xFF7A8199;
    private static final int TEST_BUTTON_HEIGHT = 20;
    private static final int TEST_BUTTON_GAP = 4;

    protected final Screen lastScreen;
    private final List<String> draftFonts;
    private PixelFontRenderMode draftPixelMode;
    private final List<String> allSystemFamilies;
    private final Font activeFont;
    private final Map<String, Font> perFamilyRowFonts = new HashMap<>();

    private List<FontSpec> cachedActiveChain;
    private List<String> filteredSystemFamilies;
    private String searchQuery = "";
    private String testText;
    private @Nullable EditBox searchBox;
    private @Nullable MultiLineEditBox testTextBox;
    private @Nullable ConfiguredListWidget configuredListWidget;
    private @Nullable SystemPickerWidget systemPickerWidget;

    private int contentLeft;
    private int contentWidth;
    private int leftWidth;
    private int rightLeft;
    private int rightWidth;
    private int bodyTop;
    private int bodyHeight;
    private int priorityListHeight;
    private int testSectionTop;

    /// 供 NeoForge 配置屏幕扩展点调用的构造方法。
    ///
    /// @param ignored 所属模组容器（未使用）
    /// @param parent  返回时的上一级界面
    public FontConfigScreen(final ModContainer ignored, final Screen parent) {
        this(parent);
    }

    /// 创建字体配置界面。
    ///
    /// @param parent 返回时的上一级界面
    public FontConfigScreen(final Screen parent) {
        super(Component.translatable("screen.anvillib_font.config"));
        this.lastScreen = parent;
        this.draftFonts = new ArrayList<>(AnvilLibFont.CONFIG.getFonts());
        this.draftPixelMode = AnvilLibFont.CONFIG.getPixelFontRenderMode();
        this.allSystemFamilies = collectSystemFamilies();
        this.filteredSystemFamilies = this.allSystemFamilies;
        this.testText = Component.translatable("screen.anvillib_font.config.preview_sample").getString();
        this.cachedActiveChain = FontManager.INSTANCE.resolveFontChain(this.draftFonts);
        this.activeFont = SdfGuiFont.create(this::resolveActiveFontChain, () -> this.draftPixelMode);
    }

    private static List<String> collectSystemFamilies() {
        Set<String> unique = new LinkedHashSet<>();
        for (String family : FontManager.INSTANCE.getFamilyNames()) {
            if (family != null && !family.isBlank()) {
                unique.add(family.trim());
            }
        }
        List<String> sorted = new ArrayList<>(unique);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(sorted);
    }

    private List<FontSpec> resolveActiveFontChain() {
        return this.cachedActiveChain;
    }

    private void onDraftFontsChanged() {
        this.cachedActiveChain = FontManager.INSTANCE.resolveFontChain(this.draftFonts);
        for (FontSpec spec : this.cachedActiveChain) {
            SdfGlyphAtlas.forFont(spec);
        }
        if (this.configuredListWidget != null) {
            this.configuredListWidget.clampScroll();
        }
        if (this.testTextBox != null) {
            // Re-run line wrapping for the newly selected font's glyph widths.
            String current = this.testTextBox.getValue();
            this.testTextBox.setValue(current, true);
        }
    }

    @Override
    protected void init() {
        int margin = Math.max(12, Math.min(24, this.width / 24));
        this.contentWidth = Math.max(280, this.width - margin * 2);
        this.contentLeft = (this.width - this.contentWidth) / 2;

        int gap = 10;
        this.leftWidth = (this.contentWidth - gap) / 2;
        this.rightWidth = this.contentWidth - gap - this.leftWidth;
        this.rightLeft = this.contentLeft + this.leftWidth + gap;

        this.bodyTop = 44;
        int footerHeight = 32;
        this.bodyHeight = Math.max(128, this.height - this.bodyTop - footerHeight - 4);
        this.priorityListHeight = Math.max(46, (this.bodyHeight - 18) / 2);
        this.testSectionTop = this.bodyTop + this.priorityListHeight + 17;

        // Top-left: configured priority list
        this.configuredListWidget = new ConfiguredListWidget(
            this.contentLeft,
            this.bodyTop,
            this.leftWidth,
            this.priorityListHeight
        );
        this.addRenderableWidget(this.configuredListWidget);

        // Bottom-left: multi-line preview text box using active font + Font Test Screen button below
        int leftBottom = this.bodyTop + this.bodyHeight;
        int testBtnY = leftBottom - TEST_BUTTON_HEIGHT;
        int multiLineHeight = Math.max(36, testBtnY - TEST_BUTTON_GAP - this.testSectionTop);
        this.testTextBox = MultiLineEditBox.builder()
            .setX(this.contentLeft)
            .setY(this.testSectionTop)
            .setPlaceholder(Component.translatable("screen.anvillib_font.config.test_placeholder"))
            .setTextColor(0xFFF2F4FF)
            .setTextShadow(true)
            .build(
                this.activeFont,
                this.leftWidth,
                multiLineHeight,
                Component.translatable("screen.anvillib_font.config.test_header")
            );
        this.testTextBox.setValue(this.testText, true);
        this.testTextBox.setValueListener(text -> this.testText = text);
        this.addRenderableWidget(this.testTextBox);

        this.addRenderableWidget(new ActiveFontButton(
            this.contentLeft,
            testBtnY,
            this.leftWidth,
            TEST_BUTTON_HEIGHT,
            Component.translatable("screen.anvillib_font.config.test"),
            _ -> this.minecraft.gui.setScreen(new FontTestScreen(this, this.activeFont))
        ));

        // Right column: searchable system font list and pixel font rendering mode
        int searchHeight = 20;
        this.searchBox = new EditBox(
            this.activeFont,
            this.rightLeft,
            this.bodyTop,
            this.rightWidth,
            searchHeight,
            Component.translatable("screen.anvillib_font.config.search_placeholder")
        );
        this.searchBox.setMaxLength(128);
        this.searchBox.setValue(this.searchQuery);
        this.searchBox.setResponder(this::onSearchChanged);
        this.addRenderableWidget(this.searchBox);

        int pickerTop = this.bodyTop + searchHeight + 3;
        int pickerHeight = testBtnY - 17 - pickerTop;
        this.systemPickerWidget = new SystemPickerWidget(
            this.rightLeft,
            pickerTop,
            this.rightWidth,
            pickerHeight
        );
        this.addRenderableWidget(this.systemPickerWidget);

        var pixelModeButton = new ActiveFontButton(
            this.rightLeft, testBtnY, this.rightWidth, TEST_BUTTON_HEIGHT, this.pixelModeLabel(),
            button -> {
                this.draftPixelMode = this.draftPixelMode.next();
                button.setMessage(this.pixelModeLabel());
            }
        );
        this.addRenderableWidget(pixelModeButton);

        // Footer buttons
        int buttonY = this.height - 26;
        int buttonWidth = Math.min(110, (this.contentWidth - 16) / 3);
        int totalFooterWidth = buttonWidth * 3 + 16;
        int footerLeft = (this.width - totalFooterWidth) / 2;

        this.addRenderableWidget(new ActiveFontButton(
            footerLeft,
            buttonY,
            buttonWidth,
            20,
            Component.translatable("screen.anvillib_font.config.reset"),
            _ -> {
                this.draftFonts.clear();
                this.draftPixelMode = PixelFontRenderMode.DEFAULT;
                pixelModeButton.setMessage(this.pixelModeLabel());
                this.onDraftFontsChanged();
            }
        ));

        this.addRenderableWidget(new ActiveFontButton(
            footerLeft + buttonWidth + 8,
            buttonY,
            buttonWidth,
            20,
            CommonComponents.GUI_CANCEL,
            _ -> this.minecraft.gui.setScreen(this.lastScreen)
        ));

        this.addRenderableWidget(new ActiveFontButton(
            footerLeft + (buttonWidth + 8) * 2,
            buttonY,
            buttonWidth,
            20,
            CommonComponents.GUI_DONE,
            _ -> {
                AnvilLibFont.CONFIG.apply(this.draftFonts, this.draftPixelMode);
                this.minecraft.gui.setScreen(this.lastScreen);
            }
        ));

        this.setInitialFocus(this.searchBox);
    }

    private Component pixelModeLabel() {
        return Component.translatable("screen.anvillib_font.config.pixel_font_render_mode." + this.draftPixelMode.name().toLowerCase(Locale.ROOT));
    }

    private void onSearchChanged(String query) {
        this.searchQuery = query;
        this.filteredSystemFamilies = FontManager.filterFontFamilies(this.allSystemFamilies, query);
        if (this.systemPickerWidget != null) {
            this.systemPickerWidget.resetScroll();
        }
    }

    private void toggleFamily(String family) {
        String trimmed = family.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        int existingIndex = this.indexOfIgnoreCase(trimmed);
        if (existingIndex >= 0) {
            this.draftFonts.remove(existingIndex);
        } else {
            this.draftFonts.add(trimmed);
        }
        this.onDraftFontsChanged();
    }

    private void addCustomFamily(String family) {
        String trimmed = family.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        if (this.indexOfIgnoreCase(trimmed) < 0) {
            this.draftFonts.add(trimmed);
        }
        if (this.searchBox != null) {
            this.searchBox.setValue("");
        }
        this.onDraftFontsChanged();
    }

    private int indexOfIgnoreCase(String family) {
        for (int i = 0; i < this.draftFonts.size(); i++) {
            if (this.draftFonts.get(i).equalsIgnoreCase(family)) {
                return i;
            }
        }
        return -1;
    }

    private boolean hasExactSystemMatch(String trimmedQuery) {
        for (String family : this.allSystemFamilies) {
            if (family.equalsIgnoreCase(trimmedQuery)) {
                return true;
            }
        }
        return false;
    }

    private Font resolveRowFont(String familyName, String renderedLabel) {
        FontSpec spec = FontManager.INSTANCE.findFontSpec(familyName);
        if (spec == null || !SdfGuiFont.warmAndCheckReady(spec, renderedLabel)) {
            return this.activeFont;
        }
        return this.perFamilyRowFonts.computeIfAbsent(
            spec.name(),
            _ -> SdfGuiFont.create(() -> List.of(spec), () -> this.draftPixelMode)
        );
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.lastScreen);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics) {
        super.extractRenderState(guiGraphics);

        // Title & active fallback chain subtitle rendered in active font
        guiGraphics.centeredText(this.activeFont, this.title, this.width / 2, 8, 0xFFFFFFFF);
        String chainText = this.draftFonts.isEmpty()
            ? Component.translatable(
                "screen.anvillib_font.config.active_default",
                FontManager.INSTANCE.getDefaultFontSpec().name()
            ).getString()
            : Component.translatable(
                "screen.anvillib_font.config.active_chain",
                String.join(" -> ", this.draftFonts)
            ).getString();
        guiGraphics.centeredText(
            this.activeFont,
            Component.literal(truncate(this.activeFont, chainText, this.contentWidth)),
            this.width / 2,
            20,
            0xFF9AA3C2
        );

        // Column & section headers rendered in active font
        int topHeaderY = this.bodyTop - 11;
        guiGraphics.text(
            this.activeFont,
            Component.translatable("screen.anvillib_font.config.selected_header", this.draftFonts.size()),
            this.contentLeft,
            topHeaderY,
            0xFFD8DCEF
        );
        guiGraphics.text(
            this.activeFont,
            Component.translatable(
                "screen.anvillib_font.config.system_header",
                this.filteredSystemFamilies.size(),
                this.allSystemFamilies.size()
            ),
            this.rightLeft,
            topHeaderY,
            0xFFD8DCEF
        );
        guiGraphics.text(
            this.activeFont,
            Component.translatable("screen.anvillib_font.config.test_header"),
            this.contentLeft,
            this.testSectionTop - 11,
            0xFFD8DCEF
        );

        guiGraphics.text(
            this.activeFont,
            Component.translatable("screen.anvillib_font.config.pixel_font_render_mode"),
            this.rightLeft,
            this.bodyTop + this.bodyHeight - TEST_BUTTON_HEIGHT - 11,
            0xFFD8DCEF
        );

        // Visible placeholder overlay for empty search EditBox (even while focused)
        if (this.searchBox != null && this.searchBox.getValue().isEmpty()) {
            String hint = truncate(
                this.activeFont,
                Component.translatable("screen.anvillib_font.config.search_placeholder").getString(),
                this.searchBox.getWidth() - 12
            );
            guiGraphics.text(
                this.activeFont,
                Component.literal(hint),
                this.searchBox.getX() + 5,
                this.searchBox.getY() + (this.searchBox.getHeight() - this.activeFont.lineHeight) / 2,
                PLACEHOLDER_COLOR
            );
        }
    }

    private static String truncate(Font targetFont, String text, int maxWidth) {
        if (maxWidth <= 8) {
            return "";
        }
        if (targetFont.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int ellipsisWidth = targetFont.width(ellipsis);
        return targetFont.plainSubstrByWidth(text, Math.max(0, maxWidth - ellipsisWidth)) + ellipsis;
    }

    private static void drawScrollbar(
        GuiGraphicsExtractor gui,
        int x,
        int y,
        int width,
        int height,
        int scrollOffset,
        int maxScroll,
        int visibleRows,
        int totalRows
    ) {
        gui.fill(x, y, x + width, y + height, 0x8010121A);
        int thumbHeight = Math.max(14, (int) ((double) visibleRows / Math.max(1, totalRows) * height));
        int trackSpan = Math.max(1, height - thumbHeight);
        int thumbY = y + (int) Math.round((double) scrollOffset / Math.max(1, maxScroll) * trackSpan);
        gui.fill(x, thumbY, x + width, thumbY + thumbHeight, 0xCC7B85A6);
    }

    private final class ActiveFontButton extends Button.Plain {
        ActiveFontButton(int x, int y, int width, int height, Component message, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics) {
            this.extractDefaultSprite(graphics);
            int textColor = this.active ? 0xFFFFFFFF : 0xFFA0A0A0;
            String label = truncate(FontConfigScreen.this.activeFont, this.getMessage().getString(), this.getWidth() - 8);
            graphics.centeredText(
                FontConfigScreen.this.activeFont,
                Component.literal(label),
                this.getX() + this.getWidth() / 2,
                this.getY() + (this.getHeight() - FontConfigScreen.this.activeFont.lineHeight) / 2,
                textColor
            );
        }
    }

    private final class ConfiguredListWidget extends AbstractWidget {
        private static final int ACTION_BTN_WIDTH = 16;
        private static final int ACTION_BTN_GAP = 2;

        private int scrollOffset = 0;
        private boolean draggingScrollbar = false;

        ConfiguredListWidget(int x, int y, int width, int height) {
            super(x, y, width, height, Component.translatable("screen.anvillib_font.config.selected_header", 0));
        }

        private int visibleRows() {
            return Math.max(1, (this.getHeight() - 2) / ROW_HEIGHT);
        }

        private int maxScroll() {
            return Math.max(0, FontConfigScreen.this.draftFonts.size() - this.visibleRows());
        }

        void clampScroll() {
            this.scrollOffset = Math.clamp(this.scrollOffset, 0, this.maxScroll());
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor gui) {
            int x1 = this.getX();
            int y1 = this.getY();
            int x2 = x1 + this.getWidth();
            int y2 = y1 + this.getHeight();
            gui.fill(x1, y1, x2, y2, BORDER_COLOR);
            gui.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, PANEL_BG);

            if (FontConfigScreen.this.draftFonts.isEmpty()) {
                String emptyHint = truncate(
                    FontConfigScreen.this.activeFont,
                    Component.translatable("screen.anvillib_font.config.empty_hint").getString(),
                    this.getWidth() - 12
                );
                gui.centeredText(
                    FontConfigScreen.this.activeFont,
                    Component.literal(emptyHint),
                    x1 + this.getWidth() / 2,
                    y1 + (this.getHeight() - FontConfigScreen.this.activeFont.lineHeight) / 2,
                    0xFF8C93AD
                );
                return;
            }

            boolean hasScroll = this.maxScroll() > 0;
            int contentRight = x2 - 1 - (hasScroll ? SCROLLBAR_WIDTH + 1 : 0);
            int innerTop = y1 + 1;
            int innerBottom = y2 - 1;
            int mouseX = gui.mouseX();
            int mouseY = gui.mouseY();

            gui.enableScissor(x1 + 1, innerTop, contentRight, innerBottom);
            for (int i = 0; i < FontConfigScreen.this.draftFonts.size(); i++) {
                int rowTop = innerTop + (i - this.scrollOffset) * ROW_HEIGHT;
                int rowBottom = rowTop + ROW_HEIGHT;
                if (rowBottom <= innerTop || rowTop >= innerBottom) {
                    continue;
                }

                boolean rowHovered = mouseX >= x1 + 1 && mouseX < contentRight
                    && mouseY >= Math.max(rowTop, innerTop) && mouseY < Math.min(rowBottom, innerBottom);
                gui.fill(x1 + 1, rowTop, contentRight, rowBottom - 1, rowHovered ? ROW_HOVER_BG : ROW_BG);

                int removeX = contentRight - ACTION_BTN_WIDTH - 2;
                int downX = removeX - ACTION_BTN_WIDTH - ACTION_BTN_GAP;
                int upX = downX - ACTION_BTN_WIDTH - ACTION_BTN_GAP;
                int btnTop = rowTop + 2;
                int btnBottom = rowBottom - 3;

                this.drawMiniButton(gui, upX, btnTop, ACTION_BTN_WIDTH, btnBottom - btnTop, "▲", i > 0, mouseX, mouseY, 0xFF3E4764);
                this.drawMiniButton(
                    gui, downX, btnTop, ACTION_BTN_WIDTH, btnBottom - btnTop,
                    "▼", i < FontConfigScreen.this.draftFonts.size() - 1, mouseX, mouseY, 0xFF3E4764
                );
                this.drawMiniButton(gui, removeX, btnTop, ACTION_BTN_WIDTH, btnBottom - btnTop, "×", true, mouseX, mouseY, 0xFF7B333D);

                String family = FontConfigScreen.this.draftFonts.get(i);
                boolean installed = FontManager.INSTANCE.isFontInstalled(family);
                String prefix = "#" + (i + 1) + " ";
                int prefixX = x1 + 5;
                int textY = rowTop + (ROW_HEIGHT - FontConfigScreen.this.activeFont.lineHeight) / 2;
                gui.text(FontConfigScreen.this.activeFont, Component.literal(prefix), prefixX, textY, 0xFF8C96B8);

                int nameX = prefixX + FontConfigScreen.this.activeFont.width(prefix);
                String rawName = installed ? family : family + " (!)";
                Font rowFont = installed ? FontConfigScreen.this.resolveRowFont(family, family) : FontConfigScreen.this.activeFont;
                int maxLabelWidth = Math.max(16, upX - nameX - 4);
                String label = truncate(rowFont, rawName, maxLabelWidth);
                gui.text(
                    rowFont,
                    Component.literal(label),
                    nameX,
                    textY,
                    installed ? 0xFFF0F2FA : 0xFFE8B45A
                );
            }
            gui.disableScissor();

            if (hasScroll) {
                drawScrollbar(
                    gui,
                    x2 - SCROLLBAR_WIDTH - 1,
                    innerTop,
                    SCROLLBAR_WIDTH,
                    innerBottom - innerTop,
                    this.scrollOffset,
                    this.maxScroll(),
                    this.visibleRows(),
                    FontConfigScreen.this.draftFonts.size()
                );
            }
        }

        private void drawMiniButton(
            GuiGraphicsExtractor gui,
            int bx,
            int by,
            int bw,
            int bh,
            String symbol,
            boolean enabled,
            int mouseX,
            int mouseY,
            int hoverColor
        ) {
            boolean hovered = enabled && mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh;
            int bg = !enabled ? 0x80181A24 : (hovered ? hoverColor : 0xCC2A2F42);
            gui.fill(bx, by, bx + bw, by + bh, bg);
            gui.centeredText(
                FontConfigScreen.this.activeFont,
                Component.literal(symbol),
                bx + bw / 2,
                by + (bh - FontConfigScreen.this.activeFont.lineHeight) / 2,
                enabled ? 0xFFFFFFFF : 0xFF565C72
            );
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            if (scrollY == 0 || !this.isMouseOver(mouseX, mouseY) || this.maxScroll() == 0) {
                return false;
            }
            this.scrollOffset = Math.clamp(this.scrollOffset - (int) Math.signum(scrollY), 0, this.maxScroll());
            return true;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
            if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || !this.isMouseOver(event.x(), event.y())) {
                return false;
            }
            int x2 = this.getX() + this.getWidth();
            boolean hasScroll = this.maxScroll() > 0;
            if (hasScroll && event.x() >= x2 - SCROLLBAR_WIDTH - 2) {
                this.draggingScrollbar = true;
                this.scrollToMouse(event.y());
                return true;
            }
            int innerTop = this.getY() + 1;
            int index = this.scrollOffset + (int) ((event.y() - innerTop) / ROW_HEIGHT);
            if (index < 0 || index >= FontConfigScreen.this.draftFonts.size()) {
                return false;
            }
            int contentRight = x2 - 1 - (hasScroll ? SCROLLBAR_WIDTH + 1 : 0);
            int removeX = contentRight - ACTION_BTN_WIDTH - 2;
            int downX = removeX - ACTION_BTN_WIDTH - ACTION_BTN_GAP;
            int upX = downX - ACTION_BTN_WIDTH - ACTION_BTN_GAP;

            if (event.x() >= removeX && event.x() < removeX + ACTION_BTN_WIDTH) {
                FontConfigScreen.this.draftFonts.remove(index);
                FontConfigScreen.this.onDraftFontsChanged();
                return true;
            }
            if (event.x() >= downX && event.x() < downX + ACTION_BTN_WIDTH && index < FontConfigScreen.this.draftFonts.size() - 1) {
                Collections.swap(FontConfigScreen.this.draftFonts, index, index + 1);
                FontConfigScreen.this.onDraftFontsChanged();
                return true;
            }
            if (event.x() >= upX && event.x() < upX + ACTION_BTN_WIDTH && index > 0) {
                Collections.swap(FontConfigScreen.this.draftFonts, index, index - 1);
                FontConfigScreen.this.onDraftFontsChanged();
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
            if (this.draggingScrollbar) {
                this.scrollToMouse(event.y());
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            this.draggingScrollbar = false;
            return false;
        }

        private void scrollToMouse(double mouseY) {
            int max = this.maxScroll();
            if (max <= 0) {
                this.scrollOffset = 0;
                return;
            }
            double ratio = Math.clamp((mouseY - (this.getY() + 1)) / Math.max(1.0, this.getHeight() - 2.0), 0.0, 1.0);
            this.scrollOffset = Math.clamp((int) Math.round(ratio * max), 0, max);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, this.getMessage());
        }
    }

    private final class SystemPickerWidget extends AbstractWidget {
        private int scrollOffset = 0;
        private boolean draggingScrollbar = false;

        SystemPickerWidget(int x, int y, int width, int height) {
            super(x, y, width, height, Component.translatable("screen.anvillib_font.config.system_header", 0, 0));
        }

        private boolean showCustomRow() {
            String trimmed = FontConfigScreen.this.searchQuery.trim();
            return !trimmed.isEmpty() && !FontConfigScreen.this.hasExactSystemMatch(trimmed);
        }

        private int totalRows() {
            return FontConfigScreen.this.filteredSystemFamilies.size() + (this.showCustomRow() ? 1 : 0);
        }

        private int visibleRows() {
            return Math.max(1, (this.getHeight() - 2) / ROW_HEIGHT);
        }

        private int maxScroll() {
            return Math.max(0, this.totalRows() - this.visibleRows());
        }

        void resetScroll() {
            this.scrollOffset = 0;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor gui) {
            int x1 = this.getX();
            int y1 = this.getY();
            int x2 = x1 + this.getWidth();
            int y2 = y1 + this.getHeight();
            gui.fill(x1, y1, x2, y2, BORDER_COLOR);
            gui.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, PANEL_BG);

            int total = this.totalRows();
            if (total == 0) {
                gui.centeredText(
                    FontConfigScreen.this.activeFont,
                    Component.translatable("screen.anvillib_font.config.no_matches"),
                    x1 + this.getWidth() / 2,
                    y1 + (this.getHeight() - FontConfigScreen.this.activeFont.lineHeight) / 2,
                    0xFF8C93AD
                );
                return;
            }

            Set<String> selectedLower = new HashSet<>();
            for (String f : FontConfigScreen.this.draftFonts) {
                selectedLower.add(f.toLowerCase(Locale.ROOT));
            }

            boolean custom = this.showCustomRow();
            boolean hasScroll = this.maxScroll() > 0;
            int contentRight = x2 - 1 - (hasScroll ? SCROLLBAR_WIDTH + 1 : 0);
            int innerTop = y1 + 1;
            int innerBottom = y2 - 1;
            int mouseX = gui.mouseX();
            int mouseY = gui.mouseY();

            gui.enableScissor(x1 + 1, innerTop, contentRight, innerBottom);
            for (int row = 0; row < total; row++) {
                int rowTop = innerTop + (row - this.scrollOffset) * ROW_HEIGHT;
                int rowBottom = rowTop + ROW_HEIGHT;
                if (rowBottom <= innerTop || rowTop >= innerBottom) {
                    continue;
                }
                boolean hovered = mouseX >= x1 + 1 && mouseX < contentRight
                    && mouseY >= Math.max(rowTop, innerTop) && mouseY < Math.min(rowBottom, innerBottom);

                if (custom && row == 0) {
                    gui.fill(x1 + 1, rowTop, contentRight, rowBottom - 1, hovered ? 0xCC334A3C : 0xCC1E2C25);
                    String label = truncate(
                        FontConfigScreen.this.activeFont,
                        Component.translatable(
                            "screen.anvillib_font.config.add_custom", FontConfigScreen.this.searchQuery.trim()
                        ).getString(),
                        Math.max(16, contentRight - x1 - 10)
                    );
                    gui.text(
                        FontConfigScreen.this.activeFont,
                        Component.literal(label),
                        x1 + 5,
                        rowTop + (ROW_HEIGHT - FontConfigScreen.this.activeFont.lineHeight) / 2,
                        0xFF9BE6B0
                    );
                    continue;
                }

                int familyIndex = custom ? row - 1 : row;
                String family = FontConfigScreen.this.filteredSystemFamilies.get(familyIndex);
                boolean selected = selectedLower.contains(family.toLowerCase(Locale.ROOT));
                int bg = hovered ? ROW_HOVER_BG : (selected ? ROW_SELECTED_BG : ROW_BG);
                gui.fill(x1 + 1, rowTop, contentRight, rowBottom - 1, bg);

                String badge = selected ? "✓" : (hovered ? "+" : "");
                int badgeWidth = badge.isEmpty() ? 0 : FontConfigScreen.this.activeFont.width(badge) + 6;
                Font rowFont = FontConfigScreen.this.resolveRowFont(family, family);
                String label = truncate(rowFont, family, Math.max(16, contentRight - x1 - 10 - badgeWidth));
                gui.text(
                    rowFont,
                    Component.literal(label),
                    x1 + 5,
                    rowTop + (ROW_HEIGHT - rowFont.lineHeight) / 2,
                    selected ? 0xFFAEE2FF : 0xFFE6E9F4
                );
                if (!badge.isEmpty()) {
                    gui.text(
                        FontConfigScreen.this.activeFont,
                        Component.literal(badge),
                        contentRight - badgeWidth + 2,
                        rowTop + (ROW_HEIGHT - FontConfigScreen.this.activeFont.lineHeight) / 2,
                        selected ? 0xFF7BE89A : 0xFFC8D0EA
                    );
                }
            }
            gui.disableScissor();

            if (hasScroll) {
                drawScrollbar(
                    gui,
                    x2 - SCROLLBAR_WIDTH - 1,
                    innerTop,
                    SCROLLBAR_WIDTH,
                    innerBottom - innerTop,
                    this.scrollOffset,
                    this.maxScroll(),
                    this.visibleRows(),
                    total
                );
            }
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            if (scrollY == 0 || !this.isMouseOver(mouseX, mouseY) || this.maxScroll() == 0) {
                return false;
            }
            this.scrollOffset = Math.clamp(this.scrollOffset - (int) Math.signum(scrollY), 0, this.maxScroll());
            return true;
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
            if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || !this.isMouseOver(event.x(), event.y())) {
                return false;
            }
            int x2 = this.getX() + this.getWidth();
            if (this.maxScroll() > 0 && event.x() >= x2 - SCROLLBAR_WIDTH - 2) {
                this.draggingScrollbar = true;
                this.scrollToMouse(event.y());
                return true;
            }
            int innerTop = this.getY() + 1;
            int row = this.scrollOffset + (int) ((event.y() - innerTop) / ROW_HEIGHT);
            int total = this.totalRows();
            if (row < 0 || row >= total) {
                return false;
            }
            boolean custom = this.showCustomRow();
            if (custom && row == 0) {
                FontConfigScreen.this.addCustomFamily(FontConfigScreen.this.searchQuery);
                return true;
            }
            int familyIndex = custom ? row - 1 : row;
            FontConfigScreen.this.toggleFamily(FontConfigScreen.this.filteredSystemFamilies.get(familyIndex));
            return true;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
            if (this.draggingScrollbar) {
                this.scrollToMouse(event.y());
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            this.draggingScrollbar = false;
            return false;
        }

        private void scrollToMouse(double mouseY) {
            int max = this.maxScroll();
            if (max <= 0) {
                this.scrollOffset = 0;
                return;
            }
            double ratio = Math.clamp((mouseY - (this.getY() + 1)) / Math.max(1.0, this.getHeight() - 2.0), 0.0, 1.0);
            this.scrollOffset = Math.clamp((int) Math.round(ratio * max), 0, max);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, this.getMessage());
        }
    }
}
