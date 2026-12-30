package dev.anvilcraft.lib.v2.registrum.providers;

import com.mojang.serialization.Codec;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.Cloner;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistrySetBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegistrumDataProviderTest {
    private static final ResourceKey<Registry<String>> BUILTIN_KEY =
        ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("test", "builtin"));
    private static final ResourceKey<Registry<String>> MOD_WORLD_KEY =
        ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("mekanism", "chemical"));
    private static final ResourceKey<Registry<String>> RELOADABLE_KEY =
        ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("test", "reloadable"));

    private static MappedRegistry<String> frozenRegistry(ResourceKey<Registry<String>> registryKey, String namespace, String path, String value) {
        MappedRegistry<String> registry = new MappedRegistry<>(registryKey, Lifecycle.stable());
        ResourceKey<String> entryKey = ResourceKey.create(registryKey, Identifier.fromNamespaceAndPath(namespace, path));
        registry.register(entryKey, value, RegistrationInfo.BUILT_IN);
        registry.freeze();
        return registry;
    }

    @Test
    void extractWorldLookupRetainsModdedWorldAndExcludesReloadable() {
        MappedRegistry<String> builtin = frozenRegistry(BUILTIN_KEY, "test", "core", "core");
        MappedRegistry<String> modWorld = frozenRegistry(MOD_WORLD_KEY, "mekanism", "hydrogen", "hydrogen");
        MappedRegistry<String> reloadable = frozenRegistry(RELOADABLE_KEY, "test", "base", "base");

        HolderLookup.Provider eventRegistries = HolderLookup.Provider.create(
            Stream.of(builtin, modWorld, reloadable)
        );

        HolderLookup.Provider worldLookup = RegistrumDataProvider.extractWorldLookup(
            eventRegistries,
            RELOADABLE_KEY::equals
        );

        assertTrue(worldLookup.lookup(BUILTIN_KEY).isPresent());
        assertTrue(worldLookup.lookup(MOD_WORLD_KEY).isPresent());
        assertEquals(
            "hydrogen",
            worldLookup.lookupOrThrow(MOD_WORLD_KEY)
                .getOrThrow(ResourceKey.create(MOD_WORLD_KEY, Identifier.fromNamespaceAndPath("mekanism", "hydrogen")))
                .value()
        );
        assertTrue(worldLookup.lookup(RELOADABLE_KEY).isEmpty());
    }

    @Test
    void reloadablePatchSucceedsWhenEventRegistriesContainModdedWorldRegistry() {
        MappedRegistry<String> builtin = frozenRegistry(BUILTIN_KEY, "test", "core", "core");
        MappedRegistry<String> modWorld = frozenRegistry(MOD_WORLD_KEY, "mekanism", "hydrogen", "hydrogen");
        MappedRegistry<String> reloadable = frozenRegistry(RELOADABLE_KEY, "test", "base", "base");

        HolderLookup.Provider eventRegistries = HolderLookup.Provider.create(
            Stream.of(builtin, modWorld, reloadable)
        );
        Cloner.Factory reloadableCloners = new Cloner.Factory()
            .addCodec(RELOADABLE_KEY, Codec.STRING);
        ResourceKey<String> addedKey = ResourceKey.create(RELOADABLE_KEY, Identifier.fromNamespaceAndPath("test", "added"));
        RegistrySetBuilder reloadableBuilder = new RegistrySetBuilder()
            .add(RELOADABLE_KEY, ctx -> ctx.register(addedKey, "added"));

        // Reproduce the previous bug: a world lookup missing modded world registries fails during reloadable patch.
        HolderLookup.Provider vanillaOnlyWorld = HolderLookup.Provider.create(Stream.of(builtin));
        NullPointerException npe = assertThrows(
            NullPointerException.class,
            () -> reloadableBuilder.buildPatch(vanillaOnlyWorld, eventRegistries, reloadableCloners)
        );
        assertTrue(npe.getMessage().contains("mekanism:chemical"));

        // With extractWorldLookup, modded world registries stay on the world layer so reloadable patching succeeds.
        HolderLookup.Provider extractedWorld = RegistrumDataProvider.extractWorldLookup(
            eventRegistries,
            RELOADABLE_KEY::equals
        );
        RegistrySetBuilder.PatchedRegistries patched = reloadableBuilder.buildPatch(
            extractedWorld,
            eventRegistries,
            reloadableCloners
        );
        assertEquals(
            "hydrogen",
            patched.full()
                .lookupOrThrow(MOD_WORLD_KEY)
                .getOrThrow(ResourceKey.create(MOD_WORLD_KEY, Identifier.fromNamespaceAndPath("mekanism", "hydrogen")))
                .value()
        );
        assertEquals(
            "base",
            patched.full()
                .lookupOrThrow(RELOADABLE_KEY)
                .getOrThrow(ResourceKey.create(RELOADABLE_KEY, Identifier.fromNamespaceAndPath("test", "base")))
                .value()
        );
        assertEquals(
            "added",
            patched.full()
                .lookupOrThrow(RELOADABLE_KEY)
                .getOrThrow(addedKey)
                .value()
        );
    }
}
