// SPDX-License-Identifier: MIT
// Copyright (c) 2023-2026 OreCruncher - https://github.com/OreCruncher/DynamicSurroundingsFabric

package org.orecruncher.dsurround.effects;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;
import org.orecruncher.dsurround.effects.aurora.CinematicAuroraFrame;
import org.orecruncher.dsurround.effects.aurora.RealisticAuroraFrame;
import org.orecruncher.dsurround.effects.groundfog.GroundFogFrame;
import org.orecruncher.dsurround.effects.halo.HaloFrame;
import org.orecruncher.dsurround.effects.precipitation.PrecipitationShaders;
import org.orecruncher.dsurround.effects.rainbow.RainbowFrame;
import org.orecruncher.dsurround.testing.ShaderSources;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Holds every shader and pipeline to the OpenGL rules for 26.1.2: #moj_import includes, #version 330, gl_VertexID,
 * vertex outputs matched to fragment inputs by name/type/interpolation, std140 blocks matching Java packing.
 */
public class ShaderRulesTests {

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // An input or output between stages, or a vertex attribute: its qualifiers, type and name
    private static final Pattern STAGE_VALUE = Pattern.compile(
            "^\\s*((?:flat|smooth|noperspective)\\s+)?(in|out)\\s+(\\w+)\\s+(\\w+)\\s*(\\[[^]]*])?\\s*;",
            Pattern.MULTILINE);

    private record StageValue(String interpolation, String type, String name) {
    }

    private static Map<String, StageValue> values(String program, String direction, String where) {
        var found = new LinkedHashMap<String, StageValue>();
        var match = STAGE_VALUE.matcher(program);
        while (match.find()) {
            if (!match.group(2).equals(direction))
                continue;
            var name = match.group(4);
            assertNull(match.group(5), where + ": " + direction + " " + name + " is an array between stages");
            var interpolation = match.group(1) == null ? "" : match.group(1).trim();
            found.put(name, new StageValue(interpolation, match.group(3), name));
        }
        return found;
    }

    private static Set<String> defined(RenderPipeline pipeline) {
        var defines = pipeline.getShaderDefines();
        var names = new HashSet<>(defines.flags());
        names.addAll(defines.values().keySet());
        return names;
    }

    // The mod's own pipelines, each with both shaders its own (a vanilla shader is vanilla's to keep right)
    private static List<RenderPipeline> ourPipelines() {
        var pipelines = new ArrayList<RenderPipeline>();
        for (var shader : ModShaders.SHADERS) {
            var pipeline = shader.pipeline();
            if (pipeline.getVertexShader().getNamespace().equals("dsurround")
                    && pipeline.getFragmentShader().getNamespace().equals("dsurround"))
                pipelines.add(pipeline);
        }
        return pipelines;
    }

    @Test
    void eachFragmentShaderTakesWhatItsVertexShaderHandsIt() throws IOException {
        var pipelines = ourPipelines();
        assertTrue(pipelines.size() > 15, "the pipelines checked: " + pipelines.size());
        for (var pipeline : pipelines) {
            var where = pipeline.getLocation().toString();
            var defined = defined(pipeline);
            var vertex = ShaderSources.program(pipeline.getVertexShader(), ".vsh", defined);
            var fragment = ShaderSources.program(pipeline.getFragmentShader(), ".fsh", defined);
            var handed = values(vertex, "out", where + " (vertex)");
            var taken = values(fragment, "in", where + " (fragment)");
            for (var entry : taken.entrySet()) {
                var out = handed.get(entry.getKey());
                assertNotNull(out, where + ": fragment input " + entry.getKey() + " missing from vertex outputs " + handed.keySet());
                assertEquals(out.type(), entry.getValue().type(), where + ": " + out + " against " + entry.getValue());
                assertEquals(out.interpolation(), entry.getValue().interpolation(), where + ": " + out + " against " + entry.getValue());
            }
        }
    }

    @Test
    void aVertexShaderReadsItsFormatInOrder() throws IOException {
        for (var pipeline : ourPipelines()) {
            var where = pipeline.getLocation().toString();
            var vertex = ShaderSources.program(pipeline.getVertexShader(), ".vsh", defined(pipeline));
            var attributes = values(vertex, "in", where);
            var format = pipeline.getVertexFormat();
            if (format == null || format == DefaultVertexFormat.EMPTY) {
                assertTrue(attributes.isEmpty(), where + " has no vertex buffer, so no attributes: " + attributes);
                continue;
            }
            var names = format.getElementAttributeNames();
            for (var attribute : attributes.values())
                assertTrue(names.contains(attribute.name()), where + ": " + attribute.name() + " isn't in its vertex format " + names);
        }
    }

    @Test
    void everyShaderIsWrittenForOpenGL() throws Exception {
        var anchor = getClass().getClassLoader().getResource("assets/dsurround/shaders/core/aurora.fsh");
        assertNotNull(anchor);
        var shaders = Path.of(anchor.toURI()).getParent().getParent();
        int checked = 0;
        try (var files = Files.walk(shaders)) {
            for (var file : files.filter(f -> f.toString().matches(".*\\.(vsh|fsh|glsl)")).toList()) {
                var code = Files.readString(file);
                var name = shaders.relativize(file).toString();
                if (name.endsWith(".glsl")) {
                    assertFalse(code.contains("#version"), name + ": an include has no #version");
                } else {
                    var lines = code.lines().map(String::trim).filter(line -> !line.isEmpty()).toList();
                    assertEquals("#version 330", lines.get(0), name);
                }
                assertFalse(code.contains("#include <"), name + ": #moj_import, not #include");
                assertFalse(code.contains("GL_ARB_separate_shader_objects"), name + ": no GL_ARB_separate_shader_objects");
                assertFalse(code.contains("gl_VertexIndex"), name + ": gl_VertexID, not gl_VertexIndex");
                checked++;
            }
        }
        assertTrue(checked > 35, "shaders checked: " + checked);
    }

    @Test
    void theScreenEffectsBlocksAreWhatTheirFramesPack() throws IOException {
        // FrameBlock writes the matrix, then the frame's vec4s: the include's block must take as much room
        var blocks = Map.of(
                "halo.glsl HaloInfo", HaloFrame.VECTORS,
                "rainbow.glsl RainbowInfo", RainbowFrame.VECTORS,
                "ground_fog.glsl GroundFogInfo", GroundFogFrame.VECTORS,
                "aurora_realistic.glsl RealisticAuroraInfo", RealisticAuroraFrame.VECTORS,
                "aurora_cinematic.glsl CinematicAuroraInfo", CinematicAuroraFrame.VECTORS);
        for (var entry : blocks.entrySet()) {
            var parts = entry.getKey().split(" ");
            var source = ShaderSources.read("include/" + parts[0]);
            assertEquals(new FrameBlock("test", entry.getValue()).size(), ShaderSources.blockSize(source, parts[1], Map.of()), entry.getKey());
        }
    }

    @Test
    void theNamesAPrecipitationShaderUsesAreDefined() throws IOException {
        // Their constants come from the pipeline (PrecipitationShaders): a name it doesn't give fails to compile
        var constant = Pattern.compile("\\b[A-Z][A-Z0-9]*_[A-Z0-9_]+\\b");
        var declared = Pattern.compile("(?:#define\\s+|const\\s+\\w+\\s+)([A-Z][A-Z0-9_]*)");
        for (var shader : PrecipitationShaders.SHADERS) {
            var pipeline = shader.pipeline();
            var defined = defined(pipeline);
            for (var shaderId : List.of(pipeline.getVertexShader(), pipeline.getFragmentShader())) {
                var extension = shaderId == pipeline.getVertexShader() ? ".vsh" : ".fsh";
                var program = ShaderSources.program(shaderId, extension, defined);
                var known = new HashSet<>(defined);
                var declaration = declared.matcher(program);
                while (declaration.find())
                    known.add(declaration.group(1));
                var code = program.replaceAll("//[^\n]*", "");
                var use = constant.matcher(code);
                while (use.find())
                    assertTrue(known.contains(use.group()), pipeline.getLocation() + " uses " + use.group() + ", which nothing defines");
            }
        }
    }

    @Test
    void everyPrecipitationPipelineTestsDepth() {
        // A builder's default is no depth state: drops would be drawn over the hills in front of them
        for (var shader : PrecipitationShaders.SHADERS)
            assertNotNull(shader.pipeline().getDepthStencilState(), shader.pipeline().getLocation() + " has no depth state");
    }
}
