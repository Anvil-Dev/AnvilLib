package dev.anvilcraft.lib.v2.wheel.client.input;

import dev.anvilcraft.lib.v2.wheel.api.WheelMenuModel;
import dev.anvilcraft.lib.v2.wheel.client.gui.screen.WheelScreen;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

public final class WheelScreenController {
    @Nullable
    private WheelScreen currentHoldScreen;

    public void openTap(WheelMenuModel menuModel) {
        Minecraft.getInstance().gui.setScreen(WheelScreen.tap(menuModel));
    }

    public void onHoldKeyPressed(WheelMenuModel menuModel) {
        this.openHold(() -> WheelScreen.hold(menuModel));
    }

    /** 按住快捷键时按需创建自定义长按轮盘，松开时仍由同一控制器触发选项。 */
    public void openHold(Supplier<? extends WheelScreen> factory) {
        Minecraft minecraft = Minecraft.getInstance();
        if (this.currentHoldScreen != null && minecraft.gui.screen() != this.currentHoldScreen) {
            this.currentHoldScreen = null;
        }
        if (this.currentHoldScreen != null) {
            return;
        }
        WheelScreen screen = factory.get();
        this.currentHoldScreen = screen;
        minecraft.gui.setScreen(screen);
    }

    public void onHoldKeyReleased() {
        if (this.currentHoldScreen == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui.screen() != this.currentHoldScreen) {
            this.currentHoldScreen = null;
            return;
        }
        WheelScreen screen = this.currentHoldScreen;
        this.currentHoldScreen = null;
        screen.triggerFromHoldRelease();
    }
}

