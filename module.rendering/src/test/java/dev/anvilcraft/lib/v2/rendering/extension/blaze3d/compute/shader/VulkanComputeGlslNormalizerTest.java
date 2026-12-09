package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader;

import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.lwjgl.vulkan.VK12;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Verifies GLSL atomic_uint normalization, SPIR-V compilation, and Spvc descriptor reflection
 * across synthetic cases and real module compute shaders.
 */
public final class VulkanComputeGlslNormalizerTest {
    private VulkanComputeGlslNormalizerTest() {
    }

    public static void main(String[] args) throws IOException {
        testAddShaderNormalizationAndCompile();
        testTestShaderWithExplicitOffset();
        testMultiCounterSharedBindingAndAllIntrinsics();
        testUnchangedShadersAndRealHiZShadersCompile();
        testRealTestModuleShadersCompile();
    }

    private static void testAddShaderNormalizationAndCompile() throws IOException {
        String addGlsl = """
            #version 460 core
            layout(local_size_x = 16, local_size_y = 1, local_size_z = 1) in;
            layout(std430, binding = 0) readonly buffer Input { float data[]; } a;
            layout(std430, binding = 1) writeonly buffer Output { float data[]; } b;
            layout(std140, binding = 2) uniform AddParameter { float f1; int arraySize; };
            layout(binding = 3) uniform atomic_uint Counter;
            void main() {
                uint idx = gl_GlobalInvocationID.x;
                if (idx >= arraySize) return;
                b.data[idx] = a.data[idx] + f1;
                atomicCounterIncrement(Counter);
            }
            """;
        String normalized = VulkanComputeGlslNormalizer.normalize(addGlsl);
        require(!normalized.contains("atomic_uint"), "atomic_uint declaration should be rewritten");
        require(normalized.contains("binding = 67"), "binding 3 should shift by ATOMIC_GLSL_OFFSET (64 -> 67)");
        require(normalized.contains("atomicAdd(_alr_atomic_buf_3._v[0u], 1u)"), "atomicCounterIncrement should rewrite");

        Identifier id = Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/add.csh");
        VulkanCompiledComputeShader compiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            Map.of(id, addGlsl),
            id,
            ShaderDefines.EMPTY
        );
        requireSpirvMagic(compiled.spirvBytes());
        assertBinding(compiled.bindings(), 2 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
        assertBinding(compiled.bindings(), 0 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(compiled.bindings(), 1 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(compiled.bindings(), 3 + VulkanComputeBindingLayout.ATOMIC_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
    }

    private static void testTestShaderWithExplicitOffset() {
        String testGlsl = """
            #version 460 core
            layout(local_size_x = 64, local_size_y = 1, local_size_z = 1) in;
            struct Value { vec4 va; vec4 vb; };
            layout(std140, binding = 0) uniform ComputeUniform { mat4 ProjMat; };
            layout(std430, binding = 1) readonly buffer Input { Value data[]; } a;
            layout(std430, binding = 2) writeonly buffer Output { vec4 result[]; } b;
            layout(binding = 3, rgba8) uniform image2D Img;
            layout(binding = 4, offset = 0) uniform atomic_uint InvocationCounter;
            layout(binding = 5) uniform sampler2D TestTex;
            void main() {
                uint idx = gl_GlobalInvocationID.x;
                ivec2 imgSize = imageSize(Img);
                ivec2 pos = ivec2(int(idx) % imgSize.x, int(idx) / imgSize.x);
                if (pos.y >= imgSize.y) return;
                vec2 uv = (vec2(pos) + 0.5) / vec2(imgSize);
                vec4 sampled = texture(TestTex, uv);
                imageStore(Img, pos, sampled);
                b.result[idx] = sampled;
                atomicCounterIncrement(InvocationCounter);
            }
            """;
        Identifier id = Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/test.csh");
        VulkanCompiledComputeShader compiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            Map.of(id, testGlsl),
            id,
            ShaderDefines.EMPTY
        );
        requireSpirvMagic(compiled.spirvBytes());
        assertBinding(compiled.bindings(), 0 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
        assertBinding(compiled.bindings(), 1 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(compiled.bindings(), 2 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(compiled.bindings(), 3 + VulkanComputeBindingLayout.IMAGE_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1);
        assertBinding(compiled.bindings(), 4 + VulkanComputeBindingLayout.ATOMIC_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(compiled.bindings(), 5 + VulkanComputeBindingLayout.TEXTURE_BASE, VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1);
    }

    private static void testMultiCounterSharedBindingAndAllIntrinsics() {
        String glsl = """
            #version 460 core
            layout(local_size_x = 1) in;
            layout(binding = 2, offset = 0) uniform atomic_uint c0;
            layout(binding = 2, offset = 4) uniform atomic_uint c1;
            layout(std430, binding = 0) buffer Out { uint vals[8]; };
            uint helper(uint x, uint y) { return x + y; }
            void main() {
                vals[0] = atomicCounterIncrement(c0);
                vals[1] = atomicCounterDecrement(c1);
                vals[2] = atomicCounter(c0);
                vals[3] = atomicCounterAdd(c1, helper(1u, 2u));
                vals[4] = atomicCounterSubtract(c0, 3u);
                vals[5] = atomicCounterExchange(c1, 9u);
                vals[6] = atomicCounterCompSwap(c0, 1u, helper(4u, 5u));
            }
            """;
        String normalized = VulkanComputeGlslNormalizer.normalize(glsl);
        require(countOccurrences(normalized, "_alr_atomic_block_2 { uint _v[]; } _alr_atomic_buf_2;") == 1,
            "shared binding should only emit one SSBO declaration");
        require(normalized.contains("_alr_atomic_buf_2._v[0u]"), "offset 0 should map to _v[0u]");
        require(normalized.contains("_alr_atomic_buf_2._v[1u]"), "offset 4 should map to _v[1u]");
        require(normalized.contains("atomicOr(_alr_atomic_buf_2._v[0u], 0u)"), "atomicCounter should map to atomicOr");
        require(normalized.contains("atomicAdd(_alr_atomic_buf_2._v[1u], (helper(1u, 2u)))"), "atomicCounterAdd should preserve nested parens");
        require(normalized.contains("atomicCompSwap(_alr_atomic_buf_2._v[0u], (1u), (helper(4u, 5u)))"), "atomicCounterCompSwap should rewrite");

        Identifier id = Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/multi_atomic.csh");
        VulkanCompiledComputeShader compiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            Map.of(id, glsl),
            id,
            ShaderDefines.EMPTY
        );
        requireSpirvMagic(compiled.spirvBytes());
        require(compiled.bindings().size() == 2, "expected 2 bindings (Out SSBO + shared atomic SSBO)");
    }

    private static void testUnchangedShadersAndRealHiZShadersCompile() throws IOException {
        Path shaderDir = Path.of("src/main/resources/assets/anvillib_rendering/shaders/compute");
        if (!Files.isDirectory(shaderDir)) {
            shaderDir = Path.of("module.rendering/src/main/resources/assets/anvillib_rendering/shaders/compute");
        }
        require(Files.isDirectory(shaderDir), "missing rendering compute shader dir: " + shaderDir.toAbsolutePath());

        Map<Identifier, String> sources = new HashMap<>();
        try (var stream = Files.list(shaderDir)) {
            for (Path p : stream.toList()) {
                if (Files.isRegularFile(p)) {
                    String name = p.getFileName().toString();
                    sources.put(
                        Identifier.fromNamespaceAndPath("anvillib_rendering", "shaders/compute/" + name),
                        Files.readString(p)
                    );
                }
            }
        }

        Identifier depthId = Identifier.fromNamespaceAndPath("anvillib_rendering", "shaders/compute/depth_convert.csh");
        String normalizedDepth = VulkanComputeGlslNormalizer.normalize(sources.get(depthId));
        require(normalizedDepth.contains("binding = 193"),
            "depth_convert.csh sampler2D binding 1 should shift to 193 (1 + TEXTURE_BASE)");
        VulkanCompiledComputeShader depthCompiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            sources, depthId, ShaderDefines.EMPTY
        );
        requireSpirvMagic(depthCompiled.spirvBytes());
        assertBinding(depthCompiled.bindings(), 0 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
        assertBinding(depthCompiled.bindings(), 1 + VulkanComputeBindingLayout.TEXTURE_BASE, VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1);
        assertBinding(depthCompiled.bindings(), 2 + VulkanComputeBindingLayout.IMAGE_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1);

        Identifier spdId = Identifier.fromNamespaceAndPath("anvillib_rendering", "shaders/compute/ffx_spd_downsample_pass.csh");
        for (int noLds : new int[]{0, 1}) {
            ShaderDefines spdDefines = ShaderDefines.builder()
                .define("FFX_SPD_OPTION_DOWNSAMPLE_FILTER", "2")
                .define("FFX_SPD_OPTION_WAVE_INTEROP_LDS", noLds)
                .build();
            VulkanCompiledComputeShader spdCompiled = ComputeShaderPreprocessor.compileToVulkanSpv(
                sources, spdId, spdDefines
            );
            requireSpirvMagic(spdCompiled.spirvBytes());
            assertBinding(spdCompiled.bindings(), 0 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
            assertBinding(spdCompiled.bindings(), 0 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
            assertBinding(spdCompiled.bindings(), 0 + VulkanComputeBindingLayout.TEXTURE_BASE, VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1);
            assertBinding(spdCompiled.bindings(), 1 + VulkanComputeBindingLayout.IMAGE_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1);
            assertBinding(spdCompiled.bindings(), 2 + VulkanComputeBindingLayout.IMAGE_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 13);
        }

        Identifier hizId = Identifier.fromNamespaceAndPath("anvillib_rendering", "shaders/compute/hiz_occlusion_test.csh");
        VulkanCompiledComputeShader hizCompiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            sources, hizId, ShaderDefines.EMPTY
        );
        requireSpirvMagic(hizCompiled.spirvBytes());
        assertBinding(hizCompiled.bindings(), 0 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
        assertBinding(hizCompiled.bindings(), 0 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(hizCompiled.bindings(), 1 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(hizCompiled.bindings(), 0 + VulkanComputeBindingLayout.IMAGE_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 13);
    }

    private static void testRealTestModuleShadersCompile() throws IOException {
        Path shaderDir = Path.of("../module.test/src/main/resources/assets/anvillib_test/shaders/compute");
        if (!Files.isDirectory(shaderDir)) {
            shaderDir = Path.of("module.test/src/main/resources/assets/anvillib_test/shaders/compute");
        }
        require(Files.isDirectory(shaderDir), "missing test module compute shader dir: " + shaderDir.toAbsolutePath());

        Map<Identifier, String> sources = new HashMap<>();
        try (var stream = Files.list(shaderDir)) {
            for (Path p : stream.toList()) {
                if (Files.isRegularFile(p)) {
                    String name = p.getFileName().toString();
                    sources.put(
                        Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/" + name),
                        Files.readString(p)
                    );
                }
            }
        }

        Identifier emptyId = Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/empty.csh");
        String emptySource = sources.get(emptyId);
        require(VulkanComputeGlslNormalizer.normalize(emptySource).equals(emptySource),
            "shaders without samplers or atomic_uint should remain unchanged");
        VulkanCompiledComputeShader emptyCompiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            sources, emptyId, ShaderDefines.EMPTY
        );
        requireSpirvMagic(emptyCompiled.spirvBytes());
        require(emptyCompiled.bindings().isEmpty(), "empty.csh should reflect zero bindings, got " + emptyCompiled.bindings());

        Identifier addId = Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/add.csh");
        VulkanCompiledComputeShader addCompiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            sources, addId, ShaderDefines.EMPTY
        );
        requireSpirvMagic(addCompiled.spirvBytes());
        assertBinding(addCompiled.bindings(), 0 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(addCompiled.bindings(), 1 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(addCompiled.bindings(), 2 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
        assertBinding(addCompiled.bindings(), 3 + VulkanComputeBindingLayout.ATOMIC_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);

        Identifier blurId = Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/image_and_sampler.csh");
        VulkanCompiledComputeShader blurCompiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            sources, blurId, ShaderDefines.EMPTY
        );
        requireSpirvMagic(blurCompiled.spirvBytes());
        assertBinding(blurCompiled.bindings(), 0 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
        assertBinding(blurCompiled.bindings(), 1 + VulkanComputeBindingLayout.TEXTURE_BASE, VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1);
        assertBinding(blurCompiled.bindings(), 2 + VulkanComputeBindingLayout.IMAGE_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1);

        Identifier testId = Identifier.fromNamespaceAndPath("anvillib_test", "shaders/compute/test.csh");
        VulkanCompiledComputeShader testCompiled = ComputeShaderPreprocessor.compileToVulkanSpv(
            sources, testId, ShaderDefines.EMPTY
        );
        requireSpirvMagic(testCompiled.spirvBytes());
        assertBinding(testCompiled.bindings(), 0 + VulkanComputeBindingLayout.UBO_BASE, VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1);
        assertBinding(testCompiled.bindings(), 1 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(testCompiled.bindings(), 2 + VulkanComputeBindingLayout.SSBO_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(testCompiled.bindings(), 3 + VulkanComputeBindingLayout.IMAGE_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1);
        assertBinding(testCompiled.bindings(), 4 + VulkanComputeBindingLayout.ATOMIC_BASE, VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1);
        assertBinding(testCompiled.bindings(), 5 + VulkanComputeBindingLayout.TEXTURE_BASE, VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1);
    }

    private static void requireSpirvMagic(byte[] bytes) {
        require(bytes.length >= 20 && (bytes.length & 3) == 0, "invalid SPIR-V size: " + bytes.length);
        int magic = (bytes[0] & 0xFF) | ((bytes[1] & 0xFF) << 8) | ((bytes[2] & 0xFF) << 16) | ((bytes[3] & 0xFF) << 24);
        require(magic == 0x07230203, "expected SPIR-V magic 0x07230203, got 0x" + Integer.toHexString(magic));
    }

    private static void assertBinding(
        List<VulkanCompiledComputeShader.ReflectedBinding> bindings,
        int expectedBinding,
        int expectedType,
        int expectedCount
    ) {
        VulkanCompiledComputeShader.ReflectedBinding match = bindings.stream()
            .filter(b -> b.binding() == expectedBinding)
            .findFirst()
            .orElseThrow(() -> new AssertionError(
                "Missing reflected binding " + expectedBinding + " in " + bindings
            ));
        require(match.vkDescriptorType() == expectedType,
            "binding " + expectedBinding + " expected type " + expectedType + ", got " + match.vkDescriptorType());
        require(match.descriptorCount() == expectedCount,
            "binding " + expectedBinding + " expected count " + expectedCount + ", got " + match.descriptorCount());
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
