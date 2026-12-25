// SPDX-License-Identifier: MIT
// Copyright (c) 2023-2026 OreCruncher - https://github.com/OreCruncher/DynamicSurroundingsFabric

package org.orecruncher.dsurround.mixins.core;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.orecruncher.dsurround.effects.WeatherDepth;
import org.orecruncher.dsurround.effects.entity.HealthPopoffs;
import org.orecruncher.dsurround.effects.footprints.Footprints;
import org.orecruncher.dsurround.eventing.IWorldRender;
import org.orecruncher.dsurround.gui.overlay.lightlevel.LightLevelRenderer;
import org.orecruncher.dsurround.mixinutils.MixinHelpers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class MixinLevelRenderer {

    /**
     * The world's entities and block entities have been submitted for drawing this frame; add the footprints, the light
     * level numbers and the health pop-offs, and with a shader pack the lightning. Outside any render pass.
     */
    @Inject(method = "submitBlockEntities(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeStorage;)V", at = @At("TAIL"))
    private void dsurround$submitLightLevels(PoseStack poseStack, LevelRenderState levelRenderState, SubmitNodeStorage collector, CallbackInfo ci) {
        Footprints.submitAll(collector, levelRenderState.cameraRenderState);
        LightLevelRenderer.submit(collector, levelRenderState.cameraRenderState);
        HealthPopoffs.submit(collector, levelRenderState.cameraRenderState);
        MixinHelpers.LIGHTNING_GUARD.run(() -> MixinHelpers.lightning().submitForShaderPack(collector, levelRenderState.cameraRenderState));
    }

    /**
     * The frame's weather pass, where the level's weather is drawn: particle weather replaces vanilla's only here, not
     * where another mod calls the weather renderer itself (as Ars Nouveau did on 1.21.1, into its sky texture). The
     * pass runs as a lambda; matched by name, as its arguments differ on NeoForge.
     */
    @Inject(method = "lambda$addWeatherPass$0", at = @At("HEAD"), require = 0)
    private void dsurround$enterWeatherPass(CallbackInfo ci) {
        MixinHelpers.inLevelWeatherPass = true;
        MixinHelpers.WEATHER_DEPTH_GUARD.run(() -> WeatherDepth.prepare(true));
    }

    /**
     * After the weather and before the world border: everything the mod draws over the world (see IWorldRender).
     */
    @Inject(method = "lambda$addWeatherPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WorldBorderRenderer;render(Lnet/minecraft/client/renderer/state/level/WorldBorderRenderState;Lnet/minecraft/world/phys/Vec3;DD)V"), require = 0)
    private void dsurround$renderWorld(CallbackInfo ci) {
        IWorldRender.EVENT.invoker().onRenderWorld();
    }

    @Inject(method = "lambda$addWeatherPass$0", at = @At("RETURN"), require = 0)
    private void dsurround$leaveWeatherPass(CallbackInfo ci) {
        MixinHelpers.inLevelWeatherPass = false;
    }

    /**
     * Vanilla's rain and snow left unprepared while particle rain and snow replace them: working out every column for
     * drawing, only for the drawing to be canceled (MixinWeatherEffectRenderer), was a quarter of the render thread in
     * heavy rain, with a seasons mod's temperature looked up for each column on top. Only the level's own extraction:
     * a mod preparing the weather itself still gets vanilla's. The state is emptied rather than left as it was, so if
     * ours stops drawing (a failure), vanilla's starts from nothing and is prepared again from the next frame.
     */
    @WrapOperation(method = "extractLevel(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;extractRenderState(Lnet/minecraft/world/level/Level;IFLnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V"),
            require = 0)
    private void dsurround$skipVanillaWeather(WeatherEffectRenderer renderer, Level level, int ticks, float partialTick, Vec3 camera,
                                              WeatherRenderState state, Operation<Void> original) {
        if (MixinHelpers.PRECIPITATION_GUARD.get(() -> MixinHelpers.precipitation().replacesWeather(), false)) {
            state.reset();
            return;
        }
        original.call(renderer, level, ticks, partialTick, camera, state);
    }

    /**
     * Marks vanilla's rain being ticked, for the hooks on what it calls: the rain level (MixinLevel), its splashes and
     * its sound (MixinClientLevel). Wrapped here where it is called rather than hooked inside it, so a mod wrapping
     * the method doesn't take the hooks away.
     */
    @WrapOperation(method = "tick(Lnet/minecraft/client/Camera;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;tickRainParticles(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/Camera;ILnet/minecraft/server/level/ParticleStatus;I)V"),
            require = 0)
    private void dsurround$rainTick(WeatherEffectRenderer renderer, ClientLevel level, Camera camera, int ticks,
                                    ParticleStatus status, int weatherRadius, Operation<Void> original) {
        MixinHelpers.rainTickThread = Thread.currentThread();
        try {
            original.call(renderer, level, camera, ticks, status, weatherRadius);
        } finally {
            MixinHelpers.rainTickThread = null;
        }
    }
}
