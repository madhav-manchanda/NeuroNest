package com.madhav.universalsearch

import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.*

private const val scene = """
uniform float2 screen;
uniform float2 origin;
uniform float2 extent;
uniform float2 light;
uniform float radius;
float3 sky(float2 p) {
    float2 uv=p/screen;
    float3 c=float3(.058,.052,.048);
    c+=float3(.17,.012,.025)*exp(-length((uv-float2(.24,.14))*float2(3.,12.)));
    c+=float3(.005,.115,.04)*exp(-length((uv-float2(.85,.91))*float2(3.,12.)));
    c+=float3(.10,.015,.025)*exp(-length((uv-float2(.15,.93))*float2(3.,12.)));
    return c;
}
float sdf(float2 p,float r) {
    float2 q=abs(p)-extent*.5+r;
    return length(max(q,0.))+min(max(q.x,q.y),0.)-r;
}
half4 main(float2 p) {
    if(radius<0.) return half4(half3(sky(p)),1.);
    float2 q=p-extent*.5;
    float d=sdf(q,radius);
    float r=min(radius+7.,min(extent.x,extent.y)*.5);
    float2 a=float2(1.,0.);
    float2 n=normalize(float2(sdf(q+a,r)-sdf(q-a,r),sdf(q+a.yx,r)-sdf(q-a.yx,r))+.0001);
    float v=1.-clamp(-d/38.,0.,1.);
    float2 off=-n*(1.-sqrt(max(0.,1.-v*v)))*38.*1.4;
    float2 src=origin+extent*.5+q/1.06;
    float3 col=float3(sky(src+off*.78).r,sky(src+off).g,sky(src+off*1.22).b);
    col-=max(col-.58,0.)*.7;
    col=mix(col,float3(.11,.095,.082),.22)+.033;
    float l=dot(n,normalize(light-origin-p+.001));
    col+=(.15+.9*pow(max(l,0.),5.)+.25*pow(max(-l,0.),5.))*exp(min(d,0.)*.56);
    col+=.08*exp(min(d,0.)*.09);
    float alpha=1.-smoothstep(-.5,.5,d);
    return half4(half3(min(col,1.)*alpha),alpha);
}
"""
class Studio {
    var size by mutableStateOf(IntSize(1,1))
    var light by mutableStateOf(Offset.Zero)
}
val LocalStudio = staticCompositionLocalOf { Studio() }

@Composable
fun Modifier.glass(radius: Dp): Modifier {
    if(lightMode.current)return this.then(Modifier.background(Brush.verticalGradient(listOf(Color(0xfffffcf8),Color(0xffefe8e3)))))
    val studio=LocalStudio.current
    var pos by remember { mutableStateOf(Offset.Zero) }
    val shader=remember { if(Build.VERSION.SDK_INT>=33) runCatching { RuntimeShader(scene) }.getOrNull() else null }
    return onGloballyPositioned { pos=it.positionInRoot() }.drawWithCache {
        val fallback=Brush.linearGradient(if(radius.value<0) listOf(Color(0xff161412),Color(0xff332420)) else listOf(Color(0xff332a27),Color(0xff151311)))
        val fill=if(Build.VERSION.SDK_INT>=33 && shader!=null) runCatching {
            shader.setFloatUniform("screen",studio.size.width.toFloat(),studio.size.height.toFloat())
            shader.setFloatUniform("origin",pos.x,pos.y)
            shader.setFloatUniform("extent",size.width,size.height)
            shader.setFloatUniform("radius",minOf(radius.toPx(),size.minDimension/2))
            shader.setFloatUniform("light",studio.light.x,studio.light.y)
            ShaderBrush(shader)
        }.getOrNull() else null
        onDrawBehind { drawRect(fill?:fallback) }
    }
}
private const val dockShader="""
uniform shader content;
uniform float2 middle;
uniform float2 halfSize;
uniform float boost;
uniform float vel;
half4 main(float2 p) {
    float2 q=p-middle;
    float radius=min(halfSize.x,halfSize.y);
    float2 stem=clamp(q,-halfSize+radius,halfSize-radius);
    float2 delta=q-stem;
    float d=length(delta)-radius;
    if(d>1.5) return content.eval(p);
    float2 n=normalize(delta+float2(.001));
    // Smooth spherical meniscus curve: sharp bend near the edge, crystal-clear center
    float rimT=clamp(1.+d/(radius*.82),0.,1.);
    float meniscus=rimT*rimT*smoothstep(0.,.22,-d/radius);
    float bend=meniscus*radius*(.18+.22*boost);
    // Dome magnification inside the pill (intensifies while swiping)
    float interior=1.-smoothstep(.38,1.,length(delta)/radius);
    float mag=1.+(.13+.10*boost)*interior;
    float2 sampleAt=middle+q/mag;
    // Directional chromatic dispersion along normal + swipe velocity
    float split=.13+.16*boost;
    float2 skew=float2(vel*radius*(.045*boost),0.);
    half4 r=content.eval(sampleAt-n*bend*(1.-split)-skew);
    half4 g=content.eval(sampleAt-n*bend);
    half4 b=content.eval(sampleAt-n*bend*(1.+split)+skew);
    half4 lens=half4(r.r,g.g,b.b,max(g.a,max(r.a,b.a)));
    // Subtle optical Fresnel rim catch-light + gentle dual-tone NeuroNest glass edge tint
    float edgeBand=exp(-pow((d+1.2)/2.2,2.))*step(d,0.8);
    float topLight=clamp(-n.y*.7+.3,0.,1.);
    half3 spec=half3(1.,1.,1.)*half(edgeBand*(.16+.16*boost)*topLight);
    float sideMix=clamp(n.x*.5+.5,0.,1.);
    half3 tint=mix(half3(.85,.12,.16),half3(.13,.96,.40),half(sideMix))*half(edgeBand*(.10+.18*boost));
    lens.rgb=min(lens.rgb+spec*lens.a+tint*lens.a,half3(1.));
    // Slight luminous clarity lift inside the glass dome
    lens.rgb=min(lens.rgb+half3(.035*boost*interior)*lens.a,half3(1.));
    float alpha=1.-smoothstep(-2.2,0.8,d);
    return mix(content.eval(p),lens,half(alpha));
}
"""
@Composable fun Modifier.navLens(position:Dp,width:Dp,boost:Float=0f,velocity:Float=0f):Modifier{
    if(Build.VERSION.SDK_INT<33)return this
    val lens=remember{runCatching{RuntimeShader(dockShader)}.getOrNull()}?:return this
    return graphicsLayer {
        val sx=1f+boost*.14f
        val sy=1f-boost*.06f
        lens.setFloatUniform("middle",position.toPx()+width.toPx()/2,size.height/2)
        lens.setFloatUniform("halfSize",width.toPx()/2*sx,size.height/2*sy)
        lens.setFloatUniform("boost",boost.coerceIn(0f,1f))
        lens.setFloatUniform("vel",velocity.coerceIn(-1f,1f))
        renderEffect=android.graphics.RenderEffect.createRuntimeShaderEffect(lens,"content").asComposeRenderEffect()
    }
}
