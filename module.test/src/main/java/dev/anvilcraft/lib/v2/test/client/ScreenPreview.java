package dev.anvilcraft.lib.v2.test.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.anvilcraft.lib.v2.font.screen.FontTestScreen;
import dev.anvilcraft.lib.v2.test.AnvilLibTest;
import dev.anvilcraft.lib.v2.test.flexible.FlexibleTestScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;

@EventBusSubscriber(modid = AnvilLibTest.MOD_ID, value = Dist.CLIENT)
public final class ScreenPreview {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TARGET = System.getProperty("anvillib.openScreen", "");
    private static final boolean CAPTURE = Boolean.getBoolean("anvillib.screenShot");
    private static boolean pending = !TARGET.isBlank();
    private static int waitingTicks;
    private static int captureTicks;
    private static Screen preview;

    private ScreenPreview() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!pending && captureTicks == 0) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getOverlay() != null) return;
        if (pending) {
            if (CAPTURE && ++waitingTicks > 400) {
                LOGGER.error("Timed out waiting for the title screen, current screen: {}", minecraft.screen);
                minecraft.stop();
                return;
            }
            if (CAPTURE && minecraft.screen instanceof AccessibilityOnboardingScreen onboarding) {
                onboarding.onClose();
                return;
            }
            if (!(minecraft.screen instanceof TitleScreen title)) return;
            pending = false;
            Screen screen = switch (TARGET) {
                case "font" -> new FontTestScreen(title);
                case "flexible" -> new FlexibleTestScreen();
                default -> null;
            };
            if (screen == null) {
                LOGGER.warn("Unknown preview screen: {}", TARGET);
                if (CAPTURE) minecraft.stop();
                return;
            }
            LOGGER.info("Opening screen preview: {}", TARGET);
            if (CAPTURE && screen instanceof FlexibleTestScreen) {
                minecraft.options.guiScale().set(1);
                minecraft.resizeDisplay();
            }
            minecraft.setScreen(screen);
            if (CAPTURE) {
                preview = screen;
                captureTicks = 60;
            }
        } else if (--captureTicks == 0) {
            if (minecraft.screen != preview) {
                LOGGER.error("Preview closed before capture, current screen: {}", minecraft.screen);
                minecraft.stop();
                return;
            }
            if (preview instanceof FontTestScreen font) font.logLayout();
            Path path = minecraft.gameDirectory.toPath().resolve(TARGET + ".png");
            try (NativeImage image = Screenshot.takeScreenshot(minecraft.getMainRenderTarget())) {
                image.writeToFile(path);
                LOGGER.info("Screen preview saved to {}", path);
            } catch (IOException exception) {
                LOGGER.error("Cannot save screen preview to {}", path, exception);
            } finally {
                minecraft.stop();
            }
        }
    }
}
