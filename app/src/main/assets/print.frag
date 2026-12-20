#version 300 es
precision highp float;
precision highp sampler3D;
in vec2 uv;
out vec4 color;
uniform sampler2D photo;
uniform highp sampler2D grains;
uniform sampler3D negative;
uniform sampler3D paper;
uniform vec2 sizePx, origin, whole;
uniform vec4 viewRect;
uniform float seed;
uniform vec2 stockResponse; // grain and back-reflection amounts
uniform int count;
uniform vec4 boxes[6], eyes[6], details[6], lights[6];

float luma(vec3 c) { return dot(c,vec3(.213,.715,.072)); }
// Both exposures and granularity are computed before the paper scan. CMY
// is optical density, not normalized RGB. Spatial coordinates stay global.
vec3 expose(vec3 c) {
    return texture(negative,(clamp(c,0.,1.)*32.+.5)/33.).rgb;
}
vec3 scanPrint(vec3 density) {
    vec3 shaped = 1.-sqrt(clamp((2.05-density)*.5,0.,1.));
    return texture(paper,(shaped*64.+.5)/65.).rgb;
}
// Compensate the neutral part of cross-layer inhibition. A strong layer
// reduces development in its neighbours. Limit the excursion on saturated dyes.
vec3 interlayer(vec3 density) {
    vec3 d = density - luma(density);
    vec3 crossLayer = vec3(.76*d.g+.24*d.b, .58*d.r+.42*d.b, .21*d.r+.79*d.g);
    vec3 separation = d - crossLayer;
    separation -= luma(separation);
    // Compensate at middle grey: less density on the shadow side, slightly
    // more through the upper midtones, easing into the print shoulder.
    float dMid = luma(density);
    float curve = -.058 + .080*smoothstep(.89,1.66,dMid);
    return curve + .083*separation/(1.+4.6*abs(separation));
}
// Grain is a density fluctuation. The three colour records share a common
// component, with a weaker independent one in each emulsion. Measure distance
// in film coordinates so orientation, readback tiles and the viewport agree.
vec3 emulsion(vec2 px, vec3 density, float shortSide) {
    float scale = shortSide/3072.;
    vec2 p = (floor(px)+.5)/max(1.,scale);
    vec2 phase = vec2(13.71,37.27)*seed;
    // Slow coordinate jitter breaks up repetitions of the generated 256 field.
    // Use a separate rotated grain population for wider dye clouds.
    vec4 warp = texture(grains,p/24576.+phase)-.5;
    vec2 primary = mat2(.908,.337,-.337,.908)*p;
    vec4 fine = texture(grains,(primary+warp.xy*44.)/256.+phase);
    vec2 rotated = mat2(.573,-.427,.427,.573)*p;
    vec4 cloud = texture(grains,(rotated+warp.zw*39.)/256.-phase.yx);
    vec4 field = ((fine-.5)*.87+(cloud-.5)*.49)*10.37;
    vec3 records = field.aaa + vec3(.41,.17,.64)*field.rgb;
    // Density deviation falls where the print derivative grows. Both film
    // base and paper white are quiet. Small previews integrate many grains.
    vec3 sigma = .086-.048*smoothstep(vec3(.52),vec3(1.76),density);
    sigma *= smoothstep(vec3(.13),vec3(.57),density);
    sigma *= 1.-smoothstep(vec3(1.69),vec3(2.04),density);
    return records*sigma*clamp(scale,.19,1.);
}
float protect(vec2 p, vec2 center, vec2 radii) {
    return smoothstep(.72,1.25,length((p-center)/radii));
}
float pool(vec2 p, vec2 center, vec2 radius) {
    vec2 d = (p-center)/radius;
    return 1.-smoothstep(.02,1.,dot(d,d));
}
void main() {
    vec2 st = viewRect.xy+uv*viewRect.zw;
    vec2 px = st*sizePx + origin;
    vec2 pos = px/whole;
    vec3 c = texture(photo,st).rgb;
    float y = luma(c);
    float unit = min(whole.x,whole.y)/850.;
    float lift = 0., refine = 0., faceWeight = 0., amber = 0.;
    float skin = smoothstep(-.035,.04,c.r-c.b)*(1.-smoothstep(.25,.45,c.r-c.g))
              *smoothstep(-.055,.02,c.g-c.b)*smoothstep(.06,.22,y)*(1.-smoothstep(.84,.99,y));
    for (int i=0;i<count;i++) {
        vec2 radius = boxes[i].zw;
        vec2 p = (pos-boxes[i].xy)/radius;
        // A longer taper below the jaw blends into the upper neck. Skin
        // likelihood keeps hair, a white collar and the background out of it.
        vec2 contour = vec2(p.x, p.y - .16*max(p.y,0.));
        if (dot(contour,contour)>1.44) continue;
        float weight = 1.-smoothstep(.57,1.20,length(contour));
        vec4 face = details[i], light = lights[i];
        vec2 a = eyes[i].xy, b = eyes[i].zw;
        vec2 down = face.xy-.5*(a+b);
        float safeEyes = protect(p,a,vec2(.29,.119))*protect(p,b,vec2(.29,.119));
        float safe = safeEyes*protect(p,face.xy,vec2(.43,.18));
        float region = weight*skin*face.w;
        faceWeight = max(faceWeight,region);
        refine = max(refine,safe*region);
        amber = max(amber,weight*skin*safe*light.w);
        // Signed imbalance chooses just the shaded cheek. Max prevents two
        // overlapping detections from doubling the exposure of a pixel.
        vec2 cheek = (light.x>0. ? a : b) + .48*down;
        float extra = abs(light.x)*pool(p,cheek,vec2(.65,.64));
        extra += light.y*pool(p,a+.245*down,vec2(.34,.163));
        extra += light.z*pool(p,b+.245*down,vec2(.34,.163));
        float fill = face.z*mix(1.,.74+.26*safe,face.w);
        lift = max(lift,weight*((.12+.88*skin)*fill + safe*skin*extra));
    }
    vec3 base = c;
    if (refine>.005) {
        // Reduce only a measured excess of warm or green light. Luma and
        // existing texture are preserved; no nearby pixel replaces skin.
        float greenBias = clamp(c.g-c.r+.012,0.,.052);
        vec3 tint = refine*(vec3(.003,-.002,.002)+greenBias*vec3(.65,-.5,.18));
        tint += amber*vec3(-.38,-.08,1.);
        c += tint-vec3(luma(tint));
    }
    c += min(lift,.075)*smoothstep(.04,.40,y)*(1.-smoothstep(.62,.91,y))*vec3(1.,.99,.985);
    // Two inner pairs for fabric and two outer pairs for local development.
    // All eight samples double as halation sources. The face corrections above
    // never enter the neighbourhood signal, so masks cannot imprint a contour.
    vec3 surround = vec3(0.);
    float glow = 0., meanY = 0., maxDiff = 0.;
    float nearPx = clamp(unit*.88,2.,3.);
    for (int i=0;i<4;i++) {
        vec2 offset = i==0 ? vec2(nearPx,0.) : i==1 ? vec2(0.,nearPx) :
            (i==2 ? vec2(5.5,5.5) : vec2(-5.5,5.5))*max(1.,unit);
        offset /= sizePx;
        vec3 a = texture(photo,st+offset).rgb;
        vec3 b = texture(photo,st-offset).rgb;
        vec2 v = vec2(luma(a),luma(b));
        vec2 diff = abs(v-y);
        if (i<2) {
            meanY += .25*(v.x+v.y);
            maxDiff = max(maxDiff,max(diff.x,diff.y));
        }
        // Guide the diffusion by brightness to avoid light/dark rings along
        // silhouettes. Rejected neighbours contribute zero, not a new edge.
        vec2 w = (1.-smoothstep(.12,.38,diff))*(i<2 ? .075 : .175);
        surround += w.x*(base-a)+w.y*(base-b);
        glow += dot(smoothstep(.77,1.,v)*smoothstep(.09,.47,v-y),vec2(.125));
    }
    // Let the emulsion roll off phone edge enhancement. A bounded shoulder
    // only affects fine, strong contrast; no wide blur or mask transfer.
    float detail = y-meanY;
    float edge = smoothstep(.15,.25,maxDiff)*(1.-smoothstep(.33,.46,maxDiff));
    c -= clamp(.19*detail,-.021,.021)*edge*(1.-.70*faceWeight);
    vec3 inc = vec3(.022,.010,.005)*glow*stockResponse.y;
    c += sqrt(c*c+.0036+inc)-sqrt(c*c+.0036);
    vec3 density = expose(c);
    // Approximate the local density difference with a midtone slope. A shared
    // component keeps the change mostly tonal; cross-talk also responds to
    // equal-brightness boundaries. Suppress JPEG noise, skin and highlights.
    float contrast = luma(surround);
    vec3 diffused = .68*contrast + .16*(surround.gbr+surround.brg);
    // Protect warm midtones continuously even if a face is missed. Avoid
    // modulating pore-scale contrast with the tracking confidence.
    float warm = skin*smoothstep(.025,.125,base.r-base.g);
    float strength = smoothstep(.085,.275,y)*(1.-smoothstep(.66,.85,y));
    strength *= 1.-.61*warm-.115*faceWeight;
    vec3 local = .44*diffused/(1.+10.*abs(diffused));
    density += strength*(interlayer(density)+local*smoothstep(.025,.056,length(surround)));
    // Only the stochastic density term is optional, not the print or halation.
    if (stockResponse.x>0.) {
        density += emulsion(px,density,min(whole.x,whole.y))*(1.-.50*faceWeight)*stockResponse.x;
    }
    vec3 film = scanPrint(density);
    float clarity = smoothstep(.47,.8,y)*(1.-smoothstep(.92,1.,y))
                  * smoothstep(.003,.013,abs(detail))*(1.-smoothstep(.06,.16,maxDiff));
    film += clamp(.16*detail*clarity,-.007,.007);
    color = vec4(film,1.);
}
