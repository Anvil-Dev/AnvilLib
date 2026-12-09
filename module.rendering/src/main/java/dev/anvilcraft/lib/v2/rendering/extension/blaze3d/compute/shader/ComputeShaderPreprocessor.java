package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader;

import com.mojang.blaze3d.pipeline.ShaderSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader.vk.VulkanCompiledComputeShader;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.util.shaderc.ShadercIncludeResolve;
import org.lwjgl.util.shaderc.ShadercIncludeResultRelease;
import org.lwjgl.util.spvc.Spvc;
import org.lwjgl.util.spvc.SpvcReflectedResource;
import org.lwjgl.vulkan.VK12;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Comparator;

/**
 * Uses the game's shaderc preprocessor/compiler and Spvc reflection for OpenGL and Vulkan compute shaders.
 */
final class ComputeShaderPreprocessor {
    private static final int SPV_EXECUTION_MODEL_GL_COMPUTE = 5;
    private static final int SPV_DECORATION_BINDING = 33;
    private static final int SPV_DECORATION_DESCRIPTOR_SET = 34;

    private ComputeShaderPreprocessor() {
    }

    static String process(Map<Identifier, String> sources, Identifier id, ShaderDefines defines) {
        return processWithTarget(
            sources,
            id,
            defines,
            Shaderc.shaderc_target_env_opengl,
            Shaderc.shaderc_env_version_opengl_4_5
        );
    }

    static VulkanCompiledComputeShader compileToVulkanSpv(
        Map<Identifier, String> sources,
        Identifier id,
        ShaderDefines defines
    ) {
        String preprocessed = processWithTarget(
            sources,
            id,
            defines,
            Shaderc.shaderc_target_env_vulkan,
            Shaderc.shaderc_env_version_vulkan_1_2
        );
        byte[] spirvBytes = compileGlslToVulkanSpvBytes(id, preprocessed);
        List<VulkanCompiledComputeShader.ReflectedBinding> bindings = reflectSpirvBindings(id, spirvBytes);
        return new VulkanCompiledComputeShader(spirvBytes, bindings);
    }

    private static ShadercIncludeResolve createIncludeResolve(
        Map<Identifier, String> sources,
        List<ShaderSource.CachedIncludeSource> allocated
    ) {
        return ShadercIncludeResolve.create((user, requested, kind, requesting, depth) -> {
            String path = MemoryUtil.memUTF8(requested);
            Identifier include;
            if (kind == Shaderc.shaderc_include_type_relative && !path.contains(":")) {
                Identifier parent = Identifier.parse(MemoryUtil.memUTF8(requesting));
                String parentPath = parent.getPath();
                include = parent.withPath(parentPath.substring(0, parentPath.lastIndexOf('/') + 1) + path);
            } else {
                include = Identifier.parse(path).withPrefix("shaders/include/");
            }
            String text = sources.get(include);
            var result = text == null ? ShaderSource.CachedIncludeSource.createError("Missing include: " + include)
                : ShaderSource.CachedIncludeSource.create(include, normalizeIncludes(text));
            allocated.add(result);
            return result.includeResultPtr();
        });
    }

    private static String processWithTarget(
        Map<Identifier, String> sources,
        Identifier id,
        ShaderDefines defines,
        int targetEnv,
        int envVersion
    ) {
        String source = sources.get(id);
        if (source == null) throw new IllegalArgumentException("Missing compute shader: " + id);
        List<ShaderSource.CachedIncludeSource> allocated = new ArrayList<>();
        long compiler = Shaderc.shaderc_compiler_initialize();
        long options = Shaderc.shaderc_compile_options_initialize();
        ShadercIncludeResultRelease release = ShadercIncludeResultRelease.create((_, _) -> {
        });
        //noinspection TryFinallyCanBeTryWithResources
        try (ShadercIncludeResolve resolver = createIncludeResolve(sources, allocated)) {
            Shaderc.shaderc_compile_options_set_target_env(options, targetEnv, envVersion);
            defines.values().forEach((name, value) -> Shaderc.shaderc_compile_options_add_macro_definition(
                options,
                name,
                value
            ));
            defines.flags().forEach(name -> Shaderc.shaderc_compile_options_add_macro_definition(options, name, ""));
            Shaderc.shaderc_compile_options_set_include_callbacks(options, resolver, release, 0L);
            long result = Shaderc.shaderc_compile_into_preprocessed_text(
                compiler, normalizeIncludes(source),
                Shaderc.shaderc_compute_shader, id.toString(), "main", options
            );
            try {
                if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
                    throw new IllegalStateException(Shaderc.shaderc_result_get_error_message(result));
                }
                return MemoryUtil.memUTF8(Shaderc.shaderc_result_get_bytes(result));
            } finally {
                Shaderc.shaderc_result_release(result);
            }
        } finally {
            allocated.forEach(ShaderSource.CachedIncludeSource::close);
            Shaderc.shaderc_compile_options_release(options);
            Shaderc.shaderc_compiler_release(compiler);
            release.close();
        }
    }

    private static byte[] compileGlslToVulkanSpvBytes(Identifier id, String vulkanGlsl) {
        long compiler = Shaderc.shaderc_compiler_initialize();
        long options = Shaderc.shaderc_compile_options_initialize();
        try {
            Shaderc.shaderc_compile_options_set_target_env(
                options,
                Shaderc.shaderc_target_env_vulkan,
                Shaderc.shaderc_env_version_vulkan_1_2
            );

            long result = Shaderc.shaderc_compile_into_spv(
                compiler,
                vulkanGlsl,
                Shaderc.shaderc_compute_shader,
                id.toString(),
                "main",
                options
            );
            try {
                if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
                    throw new IllegalStateException(
                        "Failed to compile Vulkan compute shader " + id + ": "
                            + Shaderc.shaderc_result_get_error_message(result)
                    );
                }
                ByteBuffer bytes = Shaderc.shaderc_result_get_bytes(result);
                if (bytes == null || bytes.remaining() == 0 || (bytes.remaining() & 3) != 0) {
                    throw new IllegalStateException("Invalid SPIR-V output for compute shader " + id);
                }
                byte[] copy = new byte[bytes.remaining()];
                bytes.get(copy);
                return copy;
            } finally {
                Shaderc.shaderc_result_release(result);
            }
        } finally {
            Shaderc.shaderc_compile_options_release(options);
            Shaderc.shaderc_compiler_release(compiler);
        }
    }

    private static List<VulkanCompiledComputeShader.ReflectedBinding> reflectSpirvBindings(
        Identifier id,
        byte[] spirvBytes
    ) {
        ByteBuffer nativeSpv = MemoryUtil.memAlloc(spirvBytes.length);
        long context = 0L;
        try {
            nativeSpv.put(spirvBytes);
            nativeSpv.flip();
            IntBuffer words = nativeSpv.asIntBuffer();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer ptr = stack.callocPointer(1);
                checkSpvc(Spvc.spvc_context_create(ptr), "Couldn't create spvc context");
                context = ptr.get(0);

                checkSpvc(
                    Spvc.spvc_context_parse_spirv(context, words, words.remaining(), ptr),
                    "Couldn't parse compute SPIR-V for " + id
                );
                long parsedIr = ptr.get(0);

                checkSpvc(
                    Spvc.spvc_context_create_compiler(
                        context,
                        Spvc.SPVC_BACKEND_NONE,
                        parsedIr,
                        Spvc.SPVC_CAPTURE_MODE_COPY,
                        ptr
                    ),
                    "Couldn't create spvc compiler for " + id
                );
                long compiler = ptr.get(0);

                checkSpvc(
                    Spvc.spvc_compiler_set_entry_point(compiler, "main", SPV_EXECUTION_MODEL_GL_COMPUTE),
                    "Couldn't set compute entry point for " + id
                );
                checkSpvc(
                    Spvc.spvc_compiler_create_shader_resources(compiler, ptr),
                    "Couldn't reflect shader resources for " + id
                );
                long resources = ptr.get(0);

                List<VulkanCompiledComputeShader.ReflectedBinding> bindings = new ArrayList<>();
                collectBindings(
                    id, compiler, resources,
                    Spvc.SPVC_RESOURCE_TYPE_UNIFORM_BUFFER,
                    VK12.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER,
                    bindings
                );
                collectBindings(
                    id, compiler, resources,
                    Spvc.SPVC_RESOURCE_TYPE_STORAGE_BUFFER,
                    VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,
                    bindings
                );
                collectBindings(
                    id, compiler, resources,
                    Spvc.SPVC_RESOURCE_TYPE_SAMPLED_IMAGE,
                    VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER,
                    bindings
                );
                collectBindings(
                    id, compiler, resources,
                    Spvc.SPVC_RESOURCE_TYPE_STORAGE_IMAGE,
                    VK12.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,
                    bindings
                );
                bindings.sort(Comparator.comparingInt(VulkanCompiledComputeShader.ReflectedBinding::binding));
                for (int i = 1; i < bindings.size(); i++) {
                    var previous = bindings.get(i - 1);
                    var current = bindings.get(i);
                    if (previous.binding() == current.binding()) {
                        throw new IllegalStateException(
                            "Duplicate descriptor binding " + current.binding() + " in compute shader " + id
                                + ": '" + previous.name() + "' and '" + current.name() + "'"
                        );
                    }
                }
                return List.copyOf(bindings);
            }
        } finally {
            if (context != 0L) {
                Spvc.spvc_context_destroy(context);
            }
            MemoryUtil.memFree(nativeSpv);
        }
    }

    private static void collectBindings(
        Identifier id,
        long compiler,
        long resources,
        int spvcResourceType,
        int vkDescriptorType,
        List<VulkanCompiledComputeShader.ReflectedBinding> out
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer listPtr = stack.callocPointer(1);
            PointerBuffer countPtr = stack.callocPointer(1);
            checkSpvc(
                Spvc.spvc_resources_get_resource_list_for_type(resources, spvcResourceType, listPtr, countPtr),
                "Couldn't list reflected compute resources for " + id
            );
            long count = countPtr.get(0);
            if (count <= 0) {
                return;
            }
            SpvcReflectedResource.Buffer list = SpvcReflectedResource.create(listPtr.get(0), (int) count);
            for (int i = 0; i < count; i++) {
                SpvcReflectedResource res = list.get(i);
                String name = res.nameString();
                if (!Spvc.spvc_compiler_has_decoration(compiler, res.id(), SPV_DECORATION_BINDING)) {
                    throw new IllegalStateException(
                        "Compute resource '" + name + "' in " + id + " has no SPIR-V Binding decoration"
                    );
                }
                int set = Spvc.spvc_compiler_get_decoration(compiler, res.id(), SPV_DECORATION_DESCRIPTOR_SET);
                if (set != 0) {
                    throw new IllegalStateException(
                        "Compute resource '" + name + "' in " + id + " uses unsupported descriptor set " + set
                    );
                }
                int binding = Spvc.spvc_compiler_get_decoration(compiler, res.id(), SPV_DECORATION_BINDING);

                long typeHandle = Spvc.spvc_compiler_get_type_handle(compiler, res.type_id());
                int dims = Spvc.spvc_type_get_num_array_dimensions(typeHandle);
                int descriptorCount = 1;
                for (int d = 0; d < dims; d++) {
                    if (!Spvc.spvc_type_array_dimension_is_literal(typeHandle, d)) {
                        throw new IllegalStateException(
                            "Compute resource '" + name + "' in " + id + " uses a specialization/runtime array size"
                        );
                    }
                    descriptorCount *= Spvc.spvc_type_get_array_dimension(typeHandle, d);
                }

                out.add(new VulkanCompiledComputeShader.ReflectedBinding(
                    set,
                    binding,
                    vkDescriptorType,
                    descriptorCount,
                    name
                ));
            }
        }
    }

    private static void checkSpvc(int status, String message) {
        if (status != Spvc.SPVC_SUCCESS) {
            throw new IllegalStateException(message + " (spvc status=" + status + ")");
        }
    }

    private static String normalizeIncludes(String source) {
        return source.replace("#moj_import", "#include");
    }
}
