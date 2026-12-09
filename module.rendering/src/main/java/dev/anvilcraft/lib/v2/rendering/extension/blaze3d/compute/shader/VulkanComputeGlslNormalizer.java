package dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.shader;

import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normalizes OpenGL compute GLSL constructs (such as {@code uniform atomic_uint}) into Vulkan-compatible GLSL
 * so the same {@code .csh} compute shaders compile cleanly for both OpenGL and Vulkan.
 */
@ApiStatus.Internal
public final class VulkanComputeGlslNormalizer {
    private static final Pattern SAMPLER_DECL_PATTERN = Pattern.compile(
        "(layout\\s*\\()([^)]*)(\\)\\s*uniform\\s+(?:(?:lowp|mediump|highp)\\s+)?[iu]?sampler\\w+\\b)"
    );
    private static final Pattern ATOMIC_DECL_PATTERN = Pattern.compile(
        "layout\\s*\\(([^)]*)\\)\\s*uniform\\s+atomic_uint\\s+([A-Za-z_]\\w*)\\s*;"
    );
    private static final Pattern BINDING_PATTERN = Pattern.compile("\\bbinding\\s*=\\s*(\\d+)\\b");
    private static final Pattern OFFSET_PATTERN = Pattern.compile("\\boffset\\s*=\\s*(\\d+)\\b");
    private static final Pattern ATOMIC_CALL_PATTERN = Pattern.compile(
        "(?<![A-Za-z0-9_])atomicCounter(Increment|Decrement|Add|Subtract|Exchange|CompSwap)?\\s*\\("
    );

    private VulkanComputeGlslNormalizer() {
    }

    public static String normalize(String preprocessedGlsl) {
        String shiftedSamplers = shiftSamplerBindings(preprocessedGlsl);
        if (!shiftedSamplers.contains("atomic_uint")) {
            return shiftedSamplers;
        }

        Matcher declMatcher = ATOMIC_DECL_PATTERN.matcher(shiftedSamplers);
        Map<String, CounterDecl> counters = new HashMap<>();
        Set<Integer> emittedBindings = new HashSet<>();
        StringBuilder afterDecls = new StringBuilder(shiftedSamplers.length() + 128);
        int lastEnd = 0;

        while (declMatcher.find()) {
            String layoutArgs = declMatcher.group(1);
            String counterName = declMatcher.group(2);

            Matcher bindingMatcher = BINDING_PATTERN.matcher(layoutArgs);
            if (!bindingMatcher.find()) {
                throw new IllegalArgumentException(
                    "Atomic counter '" + counterName + "' must declare an explicit layout(binding = N)"
                );
            }
            int binding = Integer.parseInt(bindingMatcher.group(1));

            int offsetBytes = 0;
            Matcher offsetMatcher = OFFSET_PATTERN.matcher(layoutArgs);
            if (offsetMatcher.find()) {
                offsetBytes = Integer.parseInt(offsetMatcher.group(1));
                if ((offsetBytes & 3) != 0) {
                    throw new IllegalArgumentException(
                        "Atomic counter '" + counterName + "' offset must be a multiple of 4 bytes: " + offsetBytes
                    );
                }
            }
            int uintIndex = offsetBytes >>> 2;
            CounterDecl decl = new CounterDecl(counterName, binding, uintIndex);
            if (counters.put(counterName, decl) != null) {
                throw new IllegalArgumentException("Duplicate atomic_uint declaration: " + counterName);
            }

            afterDecls.append(shiftedSamplers, lastEnd, declMatcher.start());
            if (emittedBindings.add(binding)) {
                int glslBinding = VulkanComputeBindingLayout.ATOMIC_GLSL_OFFSET + binding;
                afterDecls.append("layout(std430, binding = ")
                    .append(glslBinding)
                    .append(") buffer _alr_atomic_block_")
                    .append(binding)
                    .append(" { uint _v[]; } _alr_atomic_buf_")
                    .append(binding)
                    .append(';');
            }
            lastEnd = declMatcher.end();
        }
        if (counters.isEmpty()) {
            return shiftedSamplers;
        }
        afterDecls.append(shiftedSamplers, lastEnd, shiftedSamplers.length());
        return rewriteCalls(afterDecls.toString(), counters);
    }

    private static String shiftSamplerBindings(String source) {
        if (!source.contains("sampler")) {
            return source;
        }
        Matcher matcher = SAMPLER_DECL_PATTERN.matcher(source);
        StringBuilder out = null;
        int lastEnd = 0;
        while (matcher.find()) {
            String layoutArgs = matcher.group(2);
            Matcher bindingMatcher = BINDING_PATTERN.matcher(layoutArgs);
            if (!bindingMatcher.find()) {
                continue;
            }
            int originalBinding = Integer.parseInt(bindingMatcher.group(1));
            int shiftedBinding = VulkanComputeBindingLayout.TEXTURE_BASE + originalBinding;
            String updatedLayoutArgs = layoutArgs.substring(0, bindingMatcher.start(1))
                + shiftedBinding
                + layoutArgs.substring(bindingMatcher.end(1));
            if (out == null) {
                out = new StringBuilder(source.length() + 32);
            }
            out.append(source, lastEnd, matcher.start());
            out.append(matcher.group(1)).append(updatedLayoutArgs).append(matcher.group(3));
            lastEnd = matcher.end();
        }
        if (out == null) {
            return source;
        }
        out.append(source, lastEnd, source.length());
        return out.toString();
    }

    private static String rewriteCalls(String source, Map<String, CounterDecl> counters) {
        StringBuilder out = new StringBuilder(source.length() + 64);
        int cursor = 0;
        Matcher matcher = ATOMIC_CALL_PATTERN.matcher(source);
        while (matcher.find(cursor)) {
            int matchStart = matcher.start();
            out.append(source, cursor, matchStart);
            int openParen = matcher.end() - 1;
            int closeParen = findMatchingParen(source, openParen);
            if (closeParen < 0) {
                out.append(source, matchStart, source.length());
                return out.toString();
            }

            String suffix = matcher.group(1) == null ? "" : matcher.group(1);
            String inside = source.substring(openParen + 1, closeParen);
            List<String> args = splitTopLevelArgs(inside);
            String targetName = args.isEmpty() ? "" : args.get(0).trim();
            CounterDecl decl = counters.get(targetName);
            if (decl == null) {
                // Keep untouched (recursively normalizing arguments in case nested calls target a declared counter).
                out.append(source, matchStart, openParen + 1)
                    .append(rewriteCalls(inside, counters))
                    .append(')');
                cursor = closeParen + 1;
                continue;
            }

            String slot = decl.slotExpression();
            String replacement = switch (suffix) {
                case "Increment" -> {
                    requireArgCount(suffix, args, 1);
                    yield "atomicAdd(" + slot + ", 1u)";
                }
                case "Decrement" -> {
                    requireArgCount(suffix, args, 1);
                    yield "(atomicAdd(" + slot + ", 0xFFFFFFFFu) - 1u)";
                }
                case "" -> {
                    requireArgCount(suffix, args, 1);
                    yield "atomicOr(" + slot + ", 0u)";
                }
                case "Add" -> {
                    requireArgCount(suffix, args, 2);
                    String arg1 = rewriteCalls(args.get(1).trim(), counters);
                    yield "atomicAdd(" + slot + ", (" + arg1 + "))";
                }
                case "Subtract" -> {
                    requireArgCount(suffix, args, 2);
                    String arg1 = rewriteCalls(args.get(1).trim(), counters);
                    yield "atomicAdd(" + slot + ", uint(-int(" + arg1 + ")))";
                }
                case "Exchange" -> {
                    requireArgCount(suffix, args, 2);
                    String arg1 = rewriteCalls(args.get(1).trim(), counters);
                    yield "atomicExchange(" + slot + ", (" + arg1 + "))";
                }
                case "CompSwap" -> {
                    requireArgCount(suffix, args, 3);
                    String arg1 = rewriteCalls(args.get(1).trim(), counters);
                    String arg2 = rewriteCalls(args.get(2).trim(), counters);
                    yield "atomicCompSwap(" + slot + ", (" + arg1 + "), (" + arg2 + "))";
                }
                default -> throw new IllegalStateException("Unexpected atomicCounter suffix: " + suffix);
            };
            out.append(replacement);
            cursor = closeParen + 1;
        }
        out.append(source, cursor, source.length());
        return out.toString();
    }

    private static void requireArgCount(String suffix, List<String> args, int expected) {
        if (args.size() != expected) {
            throw new IllegalArgumentException(
                "atomicCounter" + suffix + " expects " + expected + " arguments, got " + args.size()
            );
        }
    }

    private static int findMatchingParen(String source, int openParenIndex) {
        int depth = 0;
        for (int i = openParenIndex; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static List<String> splitTopLevelArgs(String input) {
        List<String> args = new ArrayList<>();
        if (input.isBlank()) {
            return args;
        }
        int parenDepth = 0;
        int bracketDepth = 0;
        int braceDepth = 0;
        int start = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '(' -> parenDepth++;
                case ')' -> parenDepth--;
                case '[' -> bracketDepth++;
                case ']' -> bracketDepth--;
                case '{' -> braceDepth++;
                case '}' -> braceDepth--;
                case ',' -> {
                    if (parenDepth == 0 && bracketDepth == 0 && braceDepth == 0) {
                        args.add(input.substring(start, i));
                        start = i + 1;
                    }
                }
                default -> { }
            }
        }
        args.add(input.substring(start));
        return args;
    }

    private record CounterDecl(String name, int binding, int uintIndex) {
        private String slotExpression() {
            return "_alr_atomic_buf_" + binding + "._v[" + uintIndex + "u]";
        }
    }
}
