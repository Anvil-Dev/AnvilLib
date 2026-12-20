package dev.anvilcraft.lib.v2.font.sdf.source;

import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.awt.FontFormatException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@ApiStatus.Internal
@Slf4j
public record FontFile(Path path, int index) {
    private static final Set<String> LOGICAL_FAMILIES = Set.of(
        Font.DIALOG, Font.DIALOG_INPUT, Font.MONOSPACED, Font.SANS_SERIF, Font.SERIF
    );

    public static @Nullable FontFile find(Font font) {
        if (font.isTransformed() || LOGICAL_FAMILIES.contains(font.getFamily(Locale.ENGLISH))) return null;
        String name = font.getPSName();
        if (font.isItalic() && name.equals(font.deriveFont(font.getStyle() & ~Font.ITALIC).getPSName())) return null;
        if (font.isBold() && name.equals(font.deriveFont(font.getStyle() & ~Font.BOLD).getPSName())) return null;
        return Index.find(name);
    }

    private static final class Index {
        private static final Map<String, FontFile> FACES = new HashMap<>();
        private static final Iterator<Path> FILES = fontFiles().iterator();

        private static synchronized @Nullable FontFile find(String postScriptName) {
            while (!FACES.containsKey(postScriptName) && FILES.hasNext()) {
                Path file = FILES.next();
                try {
                    Font[] fonts = Font.createFonts(file.toFile());
                    for (int i = 0; i < fonts.length; i++) {
                        FACES.putIfAbsent(fonts[i].getPSName(), new FontFile(file, i));
                    }
                } catch (IOException | FontFormatException | SecurityException e) {
                    log.debug("Cannot read font names from {}", file, e);
                }
            }
            return FACES.get(postScriptName);
        }
    }

    private static List<Path> fontFiles() {
        List<Path> files = new ArrayList<>();
        for (Path dir : fontDirectories()) {
            if (!Files.isDirectory(dir)) continue;
            try (var paths = Files.walk(dir, 8)) {
                paths.filter(FontFile::isFontFile).forEach(files::add);
            } catch (IOException | UncheckedIOException | SecurityException e) {
                log.debug("Cannot list font directory {}", dir, e);
            }
        }
        return files;
    }

    private static boolean isFontFile(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return (name.endsWith(".ttf") || name.endsWith(".ttc") || name.endsWith(".otf")) && Files.isRegularFile(path);
    }

    private static List<Path> fontDirectories() {
        Path home = Path.of(System.getProperty("user.home"));
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            return List.of(
                Path.of(System.getenv().getOrDefault("LOCALAPPDATA", home.resolve("AppData/Local").toString()), "Microsoft/Windows/Fonts"),
                Path.of(System.getenv().getOrDefault("WINDIR", "C:/Windows"), "Fonts")
            );
        }
        if (os.startsWith("mac")) {
            return List.of(home.resolve("Library/Fonts"), Path.of("/Library/Fonts"), Path.of("/System/Library/Fonts"));
        }
        return List.of(
            Path.of(System.getenv().getOrDefault("XDG_DATA_HOME", home.resolve(".local/share").toString()), "fonts"),
            home.resolve(".fonts"), Path.of("/usr/local/share/fonts"), Path.of("/usr/share/fonts")
        );
    }
}