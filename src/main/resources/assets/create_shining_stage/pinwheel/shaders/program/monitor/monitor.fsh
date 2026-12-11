uniform sampler2D Sampler0;

in vec2 texCoord;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    vec4 picture = texture(Sampler0, texCoord) * vertexColor;
    fragColor = vec4(picture.rgb, 1.0);
}
