package dev.anvilcraft.lib.v2.font;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;
import lombok.extern.slf4j.Slf4j;
import net.neoforged.fml.loading.FMLLoader;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.BooleanSupplier;

public class AnvilLibFontConfig {
    @SerializedName("_font_family_comment")
    private final String fontFamilyComment = "Select a font family";
    @SerializedName("font_family")
    private @Nullable String fontFamily;
    @SerializedName("_font_comment")
    private final String fontComment = "Select a font";
    @SerializedName("font")
    private @Nullable String font;

    public String getFontFamily() {
        if (this.fontFamily == null) {
            if (FontManager.isDedicatedServer()) {
                return Font.SANS_SERIF;
            }
            this.fontFamily = FontManager.INSTANCE.getDefaultFontFamily();
        }
        return this.fontFamily;
    }

    public String getFont() {
        if (this.font == null) {
            if (FontManager.isDedicatedServer()) {
                return Font.SANS_SERIF;
            }
            this.font = FontManager.INSTANCE.getDefaultFont().getFontName();
        }
        return this.font;
    }

    void ensureDefaults() {
        this.getFontFamily();
        this.getFont();
    }

    void setValue(@Nullable AnvilLibFontConfig config) {
        if (config == null) {
            return;
        }
        if (config.fontFamily != null) {
            this.fontFamily = config.fontFamily;
        }
        if (config.font != null) {
            this.font = config.font;
        }
    }

    public void setFontFamily(String fontFamily) {
        this.fontFamily = fontFamily;
        AnvilLibFontConfigManager.saveConfig(this);
    }

    public void setFont(String font) {
        this.font = font;
        AnvilLibFontConfigManager.saveConfig(this);
    }

    @ApiStatus.Internal
    @Slf4j
    public static class AnvilLibFontConfigManager {
        public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
        public static @Nullable Path configPath = null;

        public static void readConfig(AnvilLibFontConfig config) {
            AnvilLibFontConfigManager.readConfig(config, FontManager::isDedicatedServer);
        }

        static void readConfig(AnvilLibFontConfig config, BooleanSupplier dedicatedServerSupplier) {
            if (dedicatedServerSupplier.getAsBoolean()) {
                return;
            }
            Path path = AnvilLibFontConfigManager.getConfigPath();
            File file = path.toFile();
            if (!file.exists()) {
                AnvilLibFontConfigManager.saveConfig(config, dedicatedServerSupplier);
                return;
            }
            try (FileReader fileReader = new FileReader(file)) {
                AnvilLibFontConfig fontConfig = GSON.fromJson(fileReader, AnvilLibFontConfig.class);
                config.setValue(fontConfig);
            } catch (Exception e) {
                log.error(e.getLocalizedMessage(), e);
            }
        }

        public static void saveConfig(AnvilLibFontConfig config) {
            AnvilLibFontConfigManager.saveConfig(config, FontManager::isDedicatedServer);
        }

        static void saveConfig(AnvilLibFontConfig config, BooleanSupplier dedicatedServerSupplier) {
            if (dedicatedServerSupplier.getAsBoolean()) {
                return;
            }
            config.ensureDefaults();
            Path path = AnvilLibFontConfigManager.getConfigPath();
            File file = path.toFile();
            if (!file.exists()) {
                File parent = file.getParentFile();
                if (parent != null) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
            }
            try (FileWriter fileWriter = new FileWriter(file)) {
                GSON.toJson(config, fileWriter);
            } catch (Exception e) {
                log.error(e.getLocalizedMessage(), e);
            }
        }

        public static Path getConfigPath() {
            return Objects.requireNonNullElseGet(
                AnvilLibFontConfigManager.configPath,
                () -> AnvilLibFontConfigManager.configPath = FMLLoader.getCurrent()
                    .getGameDir()
                    .resolve("config")
                    .resolve(AnvilLibFont.MAIN_ID)
                    .resolve("%s-client.json".formatted(AnvilLibFont.MOD_ID))
            );
        }
    }
}
