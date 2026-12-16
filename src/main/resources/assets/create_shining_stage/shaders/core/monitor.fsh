#version 150
uniform sampler2D Sampler0;
in vec2 texCoord;
in vec4 vertexColor;
out vec4 fragColor;
void main() {
    vec3 rgb = vertexColor.r > 0.99 ? texture(Sampler0, texCoord).rgb : vertexColor.rgb;
    fragColor = vec4(rgb, 1.0);
}
