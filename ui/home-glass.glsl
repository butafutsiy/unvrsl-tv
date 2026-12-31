// One renderer for home Dock, cards and settings. Distance, refraction,
// scattering and edge light are measured in 1/9 of the viewport height,
// not in percentages of each rectangle. The optical sample is already an
// image of wallpaper: alpha belongs ONLY to geometric edge coverage.
uniform vec2 material; // material index, intensity index
vec4 homeGlass(vec2 uv, vec4 crop, float aspect, float role) {
    float h = max(.01, crop.w*9.0);
    float r = role>5.5 ? .5 : role>3.5 ? .23/h : role>.5 ? min(.40/h,.24) : min(.56/h,.292);
    float n = role>3.5 ? 2.0 : role>.5 ? 2.54 : 2.32;
    vec2 side = min(uv, 1.0-uv)*vec2(aspect,1.0);
    vec2 q = max(1.0-side/r,0.0);
    float d = min(side.x,side.y);
    vec2 normal = side.x < side.y ? vec2(1.,0.) : vec2(0.,1.);
    if (min(q.x,q.y)>0.) {
        vec2 grad = pow(q,vec2(n-1.0));
        float norm=pow(dot(grad,q),1.0/n);
        normal=grad/max(length(grad),.0001);
        d=r*(1.0-norm)*pow(norm,n-1.0)/max(length(grad),.0001);
    }
    normal *= sign(.5-uv);
    float depth=d*h;
    float coverage=smoothstep(0.,.012,depth);
    float intensity=material.y>1.5 ? .70 : material.y>.5 ? 1.27 : 1.0;
    float refraction=material.x<.5 ? .10 : material.x<1.5 ? .045 : material.x<2.5 ? .065 : .15;
    float bend=clamp(1.0-max(depth,0.)/(.18*intensity),0.,1.);
    vec2 unit=crop.zw/vec2(aspect,1.)/h;
    vec2 pos=crop.xy+uv*crop.zw+normal*unit*(refraction*intensity*bend*bend);
    vec3 clear=HOME_SAMPLE(pos);
    // Material appearance is independent of panel height/position and content.
    float soft=material.y>1.5 ? .82 : material.y>.5 ? 1.14 : 1.0;
    float scatter=material.x<.5 ? .40 : material.x<1.5 ? .88 : material.x<2.5 ? .58 : .19;
    vec2 delta=unit*(.105*soft);
    vec3 blurred=clear*.32+(HOME_SAMPLE(pos+vec2(delta.x,0.))+HOME_SAMPLE(pos-vec2(delta.x,0.))+
        HOME_SAMPLE(pos+vec2(0.,delta.y))+HOME_SAMPLE(pos-vec2(0.,delta.y)))*.17;
    vec3 tonal=material.x<.5 ? vec3(19.,36.,57.)/255. : material.x<1.5 ? vec3(71.,85.,104.)/255. :
        material.x<2.5 ? vec3(16.,20.,27.)/255. : vec3(39.,57.,74.)/255.;
    float density=material.x<.5 ? .40 : material.x<1.5 ? .57 : material.x<2.5 ? .67 : .30;
    density+=material.y>1.5 ? -.06 : material.y>.5 ? .10 : 0.;
    vec3 glass=mix(mix(clear,blurred,scatter*soft),tonal,density);
    // One edge, constant width, lighting anchored to the viewport rather than
    // the focused app. No second white rim from a tint or focus layer.
    float facing=dot(normal,normalize(vec2(.20,.80)));
    float rim=(1.0-smoothstep(.008,.025,depth));
    float sheen=material.x<.5 ? 1.0 : material.x<1.5 ? .58 : material.x<2.5 ? .76 : 1.28;
    float spec=(.15+.12*max(facing,0.))*sheen*intensity;
    glass+=bend*bend*(.028+.018*max(facing,0.))*sheen;
    glass=mix(glass,vec3(.92,.97,1.),rim*spec);
    return vec4(clamp(glass,0.,1.),coverage);
}
