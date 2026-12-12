package dev.anvilcraft.lib.v2.wheel.client.gui.screen;

import dev.anvilcraft.lib.v2.wheel.api.WheelFocusSelection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** 根据实际可用的轮盘操作显示提示，窗口较窄时分行并避开盘面。 */
final class WheelHints {
    private static final String PREFIX = "screen.anvillib_wheel.hint.";
    private static final Component SCROLL = Component.translatable(PREFIX + "scroll").withColor(0xFFD044);
    private static final Component POINTER = Component.translatable(PREFIX + "pointer").withColor(0x55CCFF);
    private static final Component CTRL = Component.literal("[Ctrl]").withColor(0x55FFFF);

    private WheelHints() {
    }

    static void render(GuiGraphicsExtractor graphics, float radius, boolean paged, boolean canFocus, boolean focused,
                       @Nullable WheelFocusSelection directions, int entryIndex) {
        var client = Minecraft.getInstance();
        var font = client.font;
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        var lines = font.split(message(paged, canFocus, focused, directions, entryIndex), Math.max(1, width - 20));
        int lineHeight = font.lineHeight + 1;
        int textHeight = lines.size() * lineHeight;
        int hudHeight = Math.max(Math.max(client.gui.hud.leftHeight, client.gui.hud.rightHeight) + 9, 68);
        int y = Math.max(height - hudHeight - 7 - textHeight, (int) Math.ceil(height * 0.5f + radius) + 2);
        if (y + textHeight > height - 23) {
            // 底部的快捷栏和轮盘夹不下完整提示时，保留原字号并移到轮盘上方。
            y = Math.max(2, (int) Math.floor(height * 0.5f - radius) - 2 - textHeight);
        }
        graphics.nextStratum();
        for (var line : lines) {
            graphics.centeredText(font, line, width / 2, y, 0xFFFFFFFF);
            y += lineHeight;
        }
    }

    static Component message(
        boolean paged, boolean canFocus, boolean focused, @Nullable WheelFocusSelection directions, int entryIndex
    ) {
        if (focused && directions != null) {
            Component variant = entryIndex < 0 ? null : directions.variantLabel(entryIndex);
            if (variant != null) {
                return Component.translatable(PREFIX + "variant", POINTER, SCROLL, variant.copy().withColor(0x55FFFF));
            }
            return Component.translatable(PREFIX + "direction", POINTER);
        }
        Component choice = Component.translatable(PREFIX + (paged ? "pages" : "choose"), SCROLL, POINTER);
        if (!canFocus) {
            return choice;
        }
        return Component.translatable(PREFIX + (focused ? "release" : "hold"), choice, CTRL);
    }
}
