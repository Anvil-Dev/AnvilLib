package dev.anvilcraft.lib.v2.font.sdf;

import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureResources;
import org.jetbrains.annotations.ApiStatus;

/// 将纹理释放回调委托给资源所有者的外部纹理提供器。
@ApiStatus.Internal
public final class SimpleExternalTextureProvider extends ExternalTextureProvider {
    private final Runnable release;

    /// 使用默认转储器创建外部纹理提供器。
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
