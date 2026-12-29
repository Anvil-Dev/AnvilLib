package dev.anvilcraft.lib.v2.font.sdf;

import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureResources;
import org.jetbrains.annotations.ApiStatus;

/** An external texture provider that delegates release to the resource owner. */
@ApiStatus.Internal
public final class SimpleExternalTextureProvider extends ExternalTextureProvider {
    private final Runnable release;

    public SimpleExternalTextureProvider(TextureResources resources, Runnable release) {
        this(resources, resources::dumpContents, release);
    }

    SimpleExternalTextureProvider(TextureResources resources, Dumper dumper, Runnable release) {
        super(resources, dumper);
        this.release = release;
    }

    @Override
    public void releaseTexture(TextureHandle textureHandle) {
        this.release.run();
    }
}
