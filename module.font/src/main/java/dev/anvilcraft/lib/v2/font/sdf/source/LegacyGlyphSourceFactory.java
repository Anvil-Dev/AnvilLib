package dev.anvilcraft.lib.v2.font.sdf.source;

import dev.anvilcraft.lib.v2.font.FontSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.awt.Font;
import java.lang.reflect.Modifier;

/** Binary compatibility for the original factory descriptor, including already compiled lambdas. */
@ApiStatus.Internal
public interface LegacyGlyphSourceFactory {
    @Nullable IGlyphSource create(FontSpec font);

    /** @deprecated Use {@link #create(FontSpec)}. */
    @Deprecated(forRemoval = true)
    default @Nullable IGlyphSource create(Font font) {
        return create(FontSpec.fromAwt(font));
    }

    static @Nullable IGlyphSource invoke(IGlyphSourceFactory factory, FontSpec font) {
        try {
            return factory.create(font);
        } catch (AbstractMethodError error) {
            // Old binaries implement only create(Font). Never retry a failing new implementation.
            try {
                if (!Modifier.isAbstract(factory.getClass().getMethod("create", FontSpec.class).getModifiers())) throw error;
            } catch (NoSuchMethodException ignored) {
                throw error;
            }
            return factory.create(FontSpec.toAwt(font));
        }
    }
}
