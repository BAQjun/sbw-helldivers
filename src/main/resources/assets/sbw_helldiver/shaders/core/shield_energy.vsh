#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float EffectMode;
out vec2 effectUV;
out vec4 vertexColor;
void main(){gl_Position=EffectMode>3.5 ? vec4(Position,1.0) : ProjMat*ModelViewMat*vec4(Position,1.0);effectUV=UV0;vertexColor=Color;}
