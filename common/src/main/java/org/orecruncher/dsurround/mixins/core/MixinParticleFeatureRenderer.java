// SPDX-License-Identifier: MIT
// Copyright (c) 2023-2026 OreCruncher - https://github.com/OreCruncher/DynamicSurroundingsFabric

package org.orecruncher.dsurround.mixins.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.ParticleFeatureRenderer;
import org.orecruncher.dsurround.effects.Transforms;
import org.orecruncher.dsurround.effects.particles.PointLights;
import org.orecruncher.dsurround.effects.particles.SoftParticles;
import org.orecruncher.dsurround.effects.particles.Streaks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks the drawing of particles for soft particles, firefly/flame point lights and spark streaks, all of which read
 * the scene's depth.
 */
@Mixin(ParticleFeatureRenderer.class)
public class MixinParticleFeatureRenderer {

    /**
     * Before translucent particles are drawn, and outside their render pass: copy the scene's depth, and draw the
     * point lights, so the fireflies and flames drawn next are on top of their own light, and the streaks of sparks and
     * molten droplets.
     */
    @Inject(method = "render(Lnet/minecraft/client/renderer/SubmitNodeCollection;Z)V", at = @At("HEAD"))
    private void dsurround$beforeRender(SubmitNodeCollection collection, boolean translucent, CallbackInfo ci) {
        if (!translucent)
            return;
        var minecraft = Minecraft.getInstance();
        var particleTarget = minecraft.levelRenderer.getParticlesTarget();
        var target = particleTarget != null ? particleTarget : minecraft.getMainRenderTarget();
        SoftParticles.captureSceneDepth(target);
        PointLights.draw(target);
        Streaks.draw(target, Transforms.camera());
    }

    @Inject(method = "endFrame()V", at = @At("TAIL"))
    private void dsurround$afterFrame(CallbackInfo ci) {
        SoftParticles.endFrame();
        Streaks.endFrame();
        PointLights.endFrame();
    }
}
