// SPDX-License-Identifier: MIT
// Copyright (c) 2023-2026 OreCruncher - https://github.com/OreCruncher/DynamicSurroundingsFabric

package org.orecruncher.dsurround.effects;

import net.minecraft.client.Minecraft;
import org.orecruncher.dsurround.lib.Library;

/**
 * With Fabulous graphics, the weather's target has no depth of its own until the weather pass uses it; the scene's
 * depth is copied into it at the start of the weather pass, so effects drawn there can test against the world.
 * Render thread only.
 */
public final class WeatherDepth {

    private static final RenderFailSafe FAIL_SAFE = new RenderFailSafe("weather depth copy", Library.LOGGER);

    private WeatherDepth() {
    }

    /**
     * Copies the main target's depth into the weather's target, when there is one and something needs it. Outside any
     * render pass.
     */
    public static void prepare(boolean needed) {
        if (!needed)
            return;
        var minecraft = Minecraft.getInstance();
        var weather = minecraft.levelRenderer.getWeatherTarget();
        if (weather == null)
            return;
        var main = minecraft.getMainRenderTarget();
        FAIL_SAFE.run(() -> weather.copyDepthFrom(main), () -> {});
    }
}
