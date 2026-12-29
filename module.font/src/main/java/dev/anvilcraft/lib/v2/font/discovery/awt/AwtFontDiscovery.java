package dev.anvilcraft.lib.v2.font.discovery.awt;

import com.google.common.annotations.Beta;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.discovery.DiscoveredFont;
import dev.anvilcraft.lib.v2.font.discovery.IFontDiscovery;
import dev.anvilcraft.lib.v2.font.sdf.source.FontFile;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import java.awt.AWTError;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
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
import java.util.NavigableSet;
import java.util.TreeMap;

/** Enumerate Java fonts and lazily match physical PostScript names to files and collection indices. */
@Beta
@Slf4j
public enum AwtFontDiscovery implements IFontDiscovery {
    INSTANCE;

    @Override
    public List<DiscoveredFont> discover() {
        try {
            var fonts = new TreeMap<String, Font>();
            for (Font font : GraphicsEnvironment.getLocalGraphicsEnvironment().getAllFonts()) {
                fonts.put(font.getFontName(), font);
            }
            List<DiscoveredFont> result = new ArrayList<>(fonts.size());
            fonts.forEach((name, font) -> result.add(new DiscoveredFont(
                name, font.getFamily(), groupName(fonts.navigableKeySet(), name), FontSpec.fromAwt(font)
            )));
            return result;
        } catch (AWTError e) {
            throw new IllegalStateException("Cannot enumerate AWT fonts", e);
        }
    }

    // Preserve the configuration screen's original groups, including fonts with inconsistent family metadata.
    private static String groupName(NavigableSet<String> fonts, String name) {
        for (int i = 1; i < name.length(); i++) {
            String prefix = name.substring(0, i);
            if (fonts.contains(prefix)) return prefix;
            if (prefix.endsWith(" ")) {
                String first = fonts.ceiling(prefix);
                String second = fonts.higher(first);
                if (second != null && second.startsWith(prefix)) return prefix.stripTrailing();
            }
        }
        return name;
    }

    @Override
    public @Nullable FontFile find(FontSpec spec) {
        try {
            String name = postScriptName(spec);
            return name == null ? null : Index.find(name);
        } catch (AWTError e) {
            throw new IllegalStateException("Cannot resolve AWT font " + spec.name(), e);
        }
    }

    private static @Nullable String postScriptName(FontSpec spec) {
        Font font = FontSpec.toAwt(spec);
        if (font.isTransformed() || font.hasLayoutAttributes()) return null;
        String family = font.getFamily(Locale.ENGLISH);
        for (LogicalFont logical : LogicalFont.values()) {
            if (logical.family().equals(family)) return null;
        }
        String name = font.getPSName();
        if (font.isItalic() && name.equals(font.deriveFont(font.getStyle() & ~Font.ITALIC).getPSName())) return null;
        if (font.isBold() && name.equals(font.deriveFont(font.getStyle() & ~Font.BOLD).getPSName())) return null;
        return name;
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
                paths.filter(AwtFontDiscovery::isFontFile).forEach(files::add);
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
