// SPDX-License-Identifier: MIT
// Copyright (c) 2023-2026 OreCruncher - https://github.com/OreCruncher/DynamicSurroundingsFabric

package org.orecruncher.dsurround.mixins.core;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.orecruncher.dsurround.effects.particles.ParticleLayerTimers;
import org.orecruncher.dsurround.effects.particles.SoftParticles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Hooks the drawing of quad particle layers for soft particles, layer ordering and per-layer profiling.
 */
@Mixin(QuadParticleRenderState.class)
public class MixinQuadParticleRenderState {

    /**
     * The order the layers are drawn in: the game's has none to speak of (a map by identity), so it changes from launch
     * to launch. Mist goes last, or a ripple or foam under it is drawn on top of it (see {@link SoftParticles#drawsLast}).
     */
    @WrapOperation(method = "render(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState$PreparedBuffers;Lnet/minecraft/client/renderer/feature/ParticleFeatureRenderer$ParticleBufferCache;Lcom/mojang/blaze3d/systems/RenderPass;Lnet/minecraft/client/renderer/texture/TextureManager;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;entrySet()Ljava/util/Set;"))
    private <V> Set<Map.Entry<SingleQuadParticle.Layer, V>> dsurround$layerOrder(Map<SingleQuadParticle.Layer, V> layers, Operation<Set<Map.Entry<SingleQuadParticle.Layer, V>>> original) {
        var entries = original.call(layers);
        var ordered = new LinkedHashSet<Map.Entry<SingleQuadParticle.Layer, V>>();
        for (var entry : entries)
            if (!SoftParticles.drawsLast(entry.getKey()))
                ordered.add(entry);
        if (ordered.size() == entries.size())
            return entries;
        for (var entry : entries)
            if (SoftParticles.drawsLast(entry.getKey()))
                ordered.add(entry);
        return ordered;
    }

    /**
     * As each particle layer's pipeline is set: swaps it for its vanilla equivalent if there is no depth copy, and
     * binds the copy for a soft pipeline, which reads it.
     */
    @WrapOperation(method = "render(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState$PreparedBuffers;Lnet/minecraft/client/renderer/feature/ParticleFeatureRenderer$ParticleBufferCache;Lcom/mojang/blaze3d/systems/RenderPass;Lnet/minecraft/client/renderer/texture/TextureManager;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
    private void dsurround$setPipeline(RenderPass pass, RenderPipeline pipeline, Operation<Void> original) {
        ParticleLayerTimers.begin(pipeline);
        var chosen = SoftParticles.choosePipeline(pipeline);
        original.call(pass, chosen);
        SoftParticles.bind(pass, chosen);
    }

    /**
     * Ends the timing of one of our layers once it is drawn (see ParticleLayerTimers). Only for recordings, so optional
     * ({@code OptionalHook.PARTICLE_COSTS}): without it, a layer's time runs on to the next layer's start.
     */
    @WrapOperation(method = "render(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState$PreparedBuffers;Lnet/minecraft/client/renderer/feature/ParticleFeatureRenderer$ParticleBufferCache;Lcom/mojang/blaze3d/systems/RenderPass;Lnet/minecraft/client/renderer/texture/TextureManager;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderPass;drawIndexed(IIII)V"), require = 0)
    private void dsurround$layerDrawn(RenderPass pass, int baseVertex, int firstIndex, int indexCount, int instanceCount, Operation<Void> original) {
        original.call(pass, baseVertex, firstIndex, indexCount, instanceCount);
        ParticleLayerTimers.end();
    }
}
