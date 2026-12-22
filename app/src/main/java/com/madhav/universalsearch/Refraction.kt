package com.madhav.universalsearch

import android.graphics.RuntimeShader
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
    float x=uv.x;
    float y=uv.y;
    float w=y+.19*sin(4.*x+3.*y)-.12*x;
    float3 c=mix(float3(.075,.09,.24),float3(.24,.21,.65),smoothstep(-.1,.65,y));
    c=mix(c,float3(.08,.78,.92),.9*exp(-abs(w-.34)*12.));
    c=mix(c,float3(.69,.42,.99),exp(-abs(w-.59)*11.));
    c+=float3(.34,.52,.63)*exp(-abs(w-.32)*130.);
    c+=float3(.51,.24,.26)*exp(-abs(w-.56)*70.);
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
    col=mix(col,float3(.07,.1,.24),.43)+.058;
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
    val studio=LocalStudio.current
    var pos by remember { mutableStateOf(Offset.Zero) }
    val shader=remember { if(Build.VERSION.SDK_INT>=33) runCatching { RuntimeShader(scene) }.getOrNull() else null }
    return onGloballyPositioned { pos=it.positionInRoot() }.drawWithCache {
        val fallback=Brush.linearGradient(if(radius.value<0) listOf(Color(0xff112356),Color(0xff504393)) else listOf(Color(0x45345689),Color(0x70142045)))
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
