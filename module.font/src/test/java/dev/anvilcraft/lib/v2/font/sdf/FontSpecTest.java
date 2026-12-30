package dev.anvilcraft.lib.v2.font;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class FontSpecTest {
    @Test
    void constructorValidatesStyleAndFiniteSize() {
        FontSpec spec = new FontSpec("SansSerif", FontSpec.BOLD | FontSpec.ITALIC, 24.5f);
        Assertions.assertEquals("SansSerif", spec.name());
        Assertions.assertEquals(FontSpec.BOLD | FontSpec.ITALIC, spec.style());
        Assertions.assertEquals(24.5f, spec.size());
        Assertions.assertSame(spec, spec.withStyle(spec.style()));
        Assertions.assertSame(spec, spec.withSize(spec.size()));
        Assertions.assertEquals(new FontSpec("SansSerif", FontSpec.PLAIN, 24.5f), spec.withStyle(FontSpec.PLAIN));
        Assertions.assertEquals(new FontSpec("SansSerif", FontSpec.BOLD | FontSpec.ITALIC, 32f), spec.withSize(32f));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new FontSpec("Dialog", 4, 16f));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new FontSpec("Dialog", FontSpec.PLAIN, Float.NaN));
    }

    @Test
    void fromLogicalNameParsesAliasesAndStyleSuffixes() {
        Assertions.assertEquals(LogicalFont.DIALOG.at(FontSpec.BOLD, 18f), FontSpec.fromLogicalName("dialog.bold", FontSpec.PLAIN, 18f));
        Assertions.assertEquals(
            LogicalFont.MONOSPACED.at(FontSpec.BOLD | FontSpec.ITALIC, 14f),
            FontSpec.fromLogicalName("Monospaced.bolditalic", FontSpec.PLAIN, 14f)
        );
        Assertions.assertEquals(LogicalFont.SERIF, new FontSpec("serif", FontSpec.PLAIN, 16f).logicalFamily());
        Assertions.assertNull(FontSpec.fromLogicalName("Dialog.unknown", FontSpec.PLAIN, 16f));
        Assertions.assertNull(FontSpec.fromLogicalName("CustomFace", FontSpec.PLAIN, 16f));
    }
}
