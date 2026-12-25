#version 330
// SPDX-License-Identifier: MIT
// Copyright (c) 2023-2026 OreCruncher - https://github.com/OreCruncher/DynamicSurroundingsFabric

// Dynamic Surroundings cinematic aurora: a triangle over the whole screen, from the vertex's index alone, no vertex
// buffer. What turns a pixel back into a direction is in CinematicAuroraInfo, worked out in Java (see
// aurora_realistic.vsh for why).

out vec2 screenPos;

void main() {
    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    screenPos = uv * 2.0 - 1.0;
    gl_Position = vec4(screenPos, 0.0, 1.0);
}
