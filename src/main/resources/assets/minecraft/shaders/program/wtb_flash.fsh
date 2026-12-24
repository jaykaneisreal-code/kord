#version 150

uniform sampler2D DiffuseSampler;
in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec4 color = texture(DiffuseSampler, vec2(texCoord.x, 1.0 - texCoord.y));
    fragColor = vec4(1.0 - color.rgb, 1.0);
}
