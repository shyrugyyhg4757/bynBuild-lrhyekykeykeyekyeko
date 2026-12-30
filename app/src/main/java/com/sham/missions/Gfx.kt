package com.sham.missions

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30 as G
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

// ما تطلبه اللعبة كل إطار
const val PROP_CUBE = 0
const val PROP_CONE = 1
const val PROP_ROCK = 2

interface Scene3D {
    fun human(body: Body)
    fun car(type: Int, color: Int, x: Float, z: Float, yaw: Float, spin: Float)
    fun prop(kind: Int, x: Float, y: Float, z: Float, yaw: Float, sx: Float, sy: Float, sz: Float, color: Int, layer: Int = WHITE, flags: Int = 0)
    /** ظل دائري تحت الشخص أو السيارة */
    fun blob(x: Float, y: Float, z: Float, w: Float, d: Float, yaw: Float, strength: Float = 1f)
    /** عمود ضو فوق الهدف */
    fun beam(x: Float, z: Float, color: Int)
}

private const val ATTRS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec4 aN; layout(location=2) in vec2 aUV;
layout(location=3) in vec4 aC; layout(location=4) in vec4 aI;
"""

private const val VS = ATTRS + """
uniform mat4 uVP, uModel, uLight; uniform float uTime;
out vec3 vW, vN, vC; out vec2 vUV; out vec4 vS; flat out ivec2 vI;
void main(){
  vec4 w = uModel*vec4(aP,1.0);
  vI = ivec2(int(aI.x+0.5), int(aI.y+0.5));
  vN = mat3(uModel)*aN.xyz; vW = w.xyz; vUV = aUV; vC = aC.rgb;
  vS = uLight*w; gl_Position = uVP*w;
}"""

private const val SKIN_VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aT;
layout(location=3) in vec4 aB; layout(location=4) in vec4 aW; layout(location=5) in float aArm;
uniform vec4 uBones[159]; uniform mat4 uVP, uLight;
out vec3 vW, vN; out vec2 vUV; out vec4 vS; out float vArm;
vec4 blend(int row){ ivec4 i = ivec4(aB)*3+row;
  return aW.x*uBones[i.x] + aW.y*uBones[i.y] + aW.z*uBones[i.z] + aW.w*uBones[i.w]; }
void main(){
  vec4 r0 = blend(0), r1 = blend(1), r2 = blend(2), p = vec4(aP,1.0);
  vec4 w = vec4(dot(r0,p), dot(r1,p), dot(r2,p), 1.0);
  vW = w.xyz; vN = vec3(dot(r0.xyz,aN), dot(r1.xyz,aN), dot(r2.xyz,aN)); vUV = aT; vArm = aArm;
  vS = uLight*w; gl_Position = uVP*w;
}"""

/** الإضاءة المشتركة: شمس ناعمة وظل مخبّأ وضباب خفيف */
private const val LIGHT = """
precision highp float; precision mediump sampler2DShadow; precision mediump sampler2DArray;
uniform vec3 uSun, uSunCol, uSky, uGround, uHorizon, uEye;
uniform float uNight, uTime, uShadowOn;
uniform vec4 uHead; uniform vec3 uHeadDir;
uniform sampler2DShadow uShadow;
float shadow(vec4 s){
  if(uShadowOn<0.5) return 1.0;
  vec3 p = s.xyz/s.w*0.5+0.5;
  if(p.x<0.01||p.x>0.99||p.y<0.01||p.y>0.99||p.z>1.0) return 1.0;
  float z = p.z-0.0012, e = 0.7/2048.0;
  return 0.25*(texture(uShadow, vec3(p.x-e,p.y-e,z)) + texture(uShadow, vec3(p.x+e,p.y-e,z))
             + texture(uShadow, vec3(p.x-e,p.y+e,z)) + texture(uShadow, vec3(p.x+e,p.y+e,z)));
}
vec3 night(vec3 albedo, vec3 p){
  // ضو أعمدة الشوارع (كل 25 متر) وضو السيارة
  vec3 c = vec3(0);
  if(uNight>0.05 && p.y<8.0){
    vec2 a = abs(p.xz);
    vec2 road = min(abs(a-50.0), abs(a-150.0));
    vec2 along = mod(p.xz, 25.0)-12.5;
    vec2 d = road-4.7;
    float g = max(exp(-(d.x*d.x+along.y*along.y)*0.045), exp(-(d.y*d.y+along.x*along.x)*0.045));
    c += albedo*vec3(2.2,1.45,0.65)*g*uNight*exp(-max(p.y-4.0,0.0)*0.6);
  }
  if(uHead.w>0.5){
    vec3 L = p-uHead.xyz; float dl = length(L); L /= dl;
    c += albedo*vec3(5.0,4.4,3.2)*smoothstep(0.84,0.96,dot(L,uHeadDir))/(1.0+dl*dl*0.012);
  }
  return c;
}
vec3 finish(vec3 col, vec3 p){
  float d = length(p-uEye);
  float fog = 1.0-exp(-max(d-30.0,0.0)*0.0034*exp(-max(p.y,0.0)*0.012));
  col = mix(col, uHorizon, fog);
  return sqrt(1.0-exp(-col*1.45));
}
"""

private const val WORLD_FS = """
in vec3 vW, vN, vC; in vec2 vUV; in vec4 vS; flat in ivec2 vI; out vec4 o;
uniform sampler2DArray uTex;
uniform float uAlpha;
void main(){
  int layer = vI.x, f = vI.y;
  vec4 t = texture(uTex, vec3(vUV, float(layer)));
#ifdef CUT
  if(t.a<0.42) discard;
#endif
#ifdef BLEND
  o = vec4(vC, (layer==40 ? t.a : clamp(1.0-vUV.y*-1.6, 0.0, 1.0))*uAlpha); return;
#endif
  vec3 a = t.rgb*vC; a *= a;
  vec3 n = normalize(vN);
#ifdef CUT
  if(!gl_FrontFacing) n = -n;
  if(layer==35||layer==36||layer==42) n = normalize(n*0.4+vec3(uSun.x*0.5,1.0,uSun.z*0.5));
#endif
  float sh = shadow(vS);
  vec3 v = normalize(uEye-vW);
  if((f&4)!=0){ // ماء
    vec2 q = vW.xz*2.3;
    n = normalize(vec3(sin(q.x+uTime*1.7)+sin((q.x+q.y)*1.7-uTime*2.1), 14.0, sin(q.y*1.2-uTime*1.4)+sin((q.x-q.y)*2.1+uTime*1.9)));
  }
  float nl = max(dot(n,uSun),0.0)*sh;
  float ao = abs(n.y)<0.5 ? mix(0.6,1.0,clamp(vW.y*0.65,0.0,1.0)) : 1.0;
  vec3 col = a*(mix(uGround,uSky,n.y*0.5+0.5)*ao + uSunCol*nl);
  if((f&6)!=0){ // دهان وزجاج وماء: انعكاس السما
    vec3 r = reflect(-v,n);
    float fr = pow(1.0-max(dot(n,v),0.0), 3.0);
    vec3 env = mix(uGround*0.6, uHorizon, smoothstep(-0.15,0.05,r.y));
    env = mix(env, uSky*1.15, clamp(r.y*1.6,0.0,1.0));
    float s = pow(max(dot(r,uSun),0.0), 70.0);
    col = mix(col, env, (f&4)!=0 ? 0.3+0.6*fr : 0.07+0.45*fr) + uSunCol*s*sh*1.3;
  }
  col += night(a, vW);
  if((f&8)!=0) col += vec3(1.6,1.05,0.45)*clamp((1.0-t.a)*3.9,0.0,1.0)*uNight*(0.35+t.rgb);
  if((f&16)!=0) col += a*2.2*uNight;
  if((f&1)!=0) col = a*1.5;
  o = vec4(finish(col, vW), 1.0);
}"""

private const val SKIN_FS = """
in vec3 vW, vN; in vec2 vUV; in vec4 vS; in float vArm; out vec4 o;
uniform sampler2D uSkin, uNorm; uniform float uArms, uBump; uniform int uPart;
void main(){
  if(uArms>0.5 && vArm<0.5) discard;
  vec4 t = texture(uSkin, vUV, -0.4);
  if(uPart==2 && t.a<0.35) discard;
  vec3 a = t.rgb*t.rgb*1.08;
  vec3 n = normalize(vN), v = normalize(uEye-vW);
  if(uPart==2 && !gl_FrontFacing) n = -n;
  if(uBump>0.5 && uPart!=2){
    vec3 d1 = dFdx(vW), d2 = dFdy(vW); vec2 t1 = dFdx(vUV), t2 = dFdy(vUV);
    vec3 p2 = cross(d2,n), p1 = cross(n,d1), T = p2*t1.x+p1*t2.x, B = p2*t1.y+p1*t2.y;
    float k = max(dot(T,T), dot(B,B));
    if(k>1e-20){ vec3 m = texture(uNorm, vUV).rgb*2.0-1.0; m.xy *= vec2(0.8,-0.8);
      n = normalize(mat3(T*inversesqrt(k), B*inversesqrt(k), n)*m); }
  }
  float sh = shadow(vS), nl = dot(n,uSun);
  float diff = uPart==1 ? clamp((nl+0.35)/1.35,0.0,1.0) : max(nl,0.0);
  float rim = pow(1.0-max(dot(n,v),0.0), 3.0);
  vec3 col = a*(mix(uGround,uSky,n.y*0.5+0.5)*1.15 + uSunCol*diff*sh) + uSky*rim*0.07;
  col += night(a, vW) + a*0.25*uNight;
  o = vec4(finish(col, vW), 1.0);
}"""

private const val SKY_VS = """#version 300 es
uniform mat4 uInv; uniform vec3 uEye; out vec3 vD;
void main(){
  vec2 p = vec2((gl_VertexID<<1)&2, gl_VertexID&2)*2.0-1.0;
  vec4 f = uInv*vec4(p, 1.0, 1.0);
  vD = f.xyz/f.w - uEye;
  gl_Position = vec4(p, 1.0, 1.0);
}"""

private const val SKY_FS = """#version 300 es
precision highp float; precision mediump sampler2DArray;
in vec3 vD; out vec4 o;
uniform vec3 uSun, uSunCol, uSky, uHorizon; uniform float uTime, uNight; uniform sampler2DArray uTex;
void main(){
  vec3 d = normalize(vD);
  vec3 c = mix(uHorizon, uSky*vec3(0.55,0.75,1.15), pow(clamp(d.y*2.2,0.0,1.0),0.65));
  float sd = max(dot(d,uSun),0.0);
  c += uSunCol*(pow(sd,900.0)*3.0 + pow(sd,12.0)*0.12);
  if(d.y>0.0){
    vec2 p = d.xz/(d.y+0.22)*0.24 + uTime*0.0022;
    vec3 n = texture(uTex, vec3(p, 39.0)).rgb;
    float k = n.r*(0.55+0.9*texture(uTex, vec3(p*3.1, 39.0)).g);
    c = mix(c, uSunCol*0.45+uSky*0.85, clamp(k,0.0,1.0)*smoothstep(0.02,0.25,d.y)*0.85);
    float star = texture(uTex, vec3(p*9.0, 39.0)).g;
    c += smoothstep(0.83,0.9,star)*uNight*smoothstep(0.1,0.3,d.y)*0.35;
  }
  o = vec4(sqrt(1.0-exp(-c*1.45)), 1.0);
}"""

private const val DEPTH_VS = ATTRS + """
uniform mat4 uVP; out vec2 vUV; flat out int vL;
void main(){ vUV = aUV; vL = int(aI.x+0.5); gl_Position = uVP*vec4(aP,1.0); }"""

private const val DEPTH_FS = """#version 300 es
precision mediump float; void main(){}"""

private const val DEPTH_CUT_FS = """#version 300 es
precision mediump float; precision mediump sampler2DArray;
in vec2 vUV; flat in int vL; uniform sampler2DArray uTex;
void main(){ if(texture(uTex, vec3(vUV, float(vL))).a<0.42) discard; }"""

private const val SHADOW_SIZE = 2048
private const val SHADOW_HALF = 55f
private const val ARRAY = 0x8C1A // GL_TEXTURE_2D_ARRAY

private class Mesh(val vao: Int, val count: Int, val min: FloatArray, val max: FloatArray) {
    val cx = (min[0] + max[0]) / 2
    val cz = (min[2] + max[2]) / 2
    val radius = hypot(max[0] - min[0], max[2] - min[2]) / 2
}

private class CarDraw(var type: Int = 0, var color: Int = 0, var x: Float = 0f, var z: Float = 0f, var yaw: Float = 0f, var spin: Float = 0f)
private class PropDraw {
    var kind = 0; val m = FloatArray(16); var color = 0; var layer = 0; var flags = 0
}

class Gfx(private val game: Game, private val assets: AssetManager, private val lowMemory: Boolean,
          private val progress: (Int, String?) -> Unit) : GLSurfaceView.Renderer, Scene3D {
    private var world = 0
    private var cutProg = 0
    private var blend = 0
    private var skin = 0
    private var sky = 0
    private var depth = 0
    private var depthCut = 0
    private val locs = HashMap<Int, HashMap<String, Int>>()
    private var tex = 0
    private var shadowFbo = 0
    private var shadowTex = 0
    private var w = 1
    private var h = 1
    private var failed = false
    private var last = 0L

    private var solid = listOf<Mesh>()
    private var cut = listOf<Mesh>()
    private val always = ArrayList<Mesh>()
    private val alwaysCut = ArrayList<Mesh>()
    private val carMeshes = HashMap<Int, Mesh>()
    private lateinit var wheel: Mesh
    private lateinit var props: Array<Mesh>
    private lateinit var blobMesh: Mesh
    private lateinit var beamMesh: Mesh

    // طلبات الرسم لهالإطار (بتتعاد استخدامها بدون حجز ذاكرة)
    private val bodies = Array(24) { Body() }
    private var bodyCount = 0
    private val cars = Array(24) { CarDraw() }
    private var carCount = 0
    private val propList = Array(48) { PropDraw() }
    private var propCount = 0
    private val blobs = FloatArray(64 * 7)
    private var blobCount = 0
    private val beams = FloatArray(6 * 3)
    private var beamCount = 0

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val light = FloatArray(16)
    private val inv = FloatArray(16)
    private val model = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val planes = Array(6) { FloatArray(4) }
    private val sun = FloatArray(3)
    private var shadowX = 1e9f
    private var shadowZ = 1e9f
    private var shadowTime = -1
    private var frames = 0
    private var clock = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        locs.clear(); failed = false; carMeshes.clear(); always.clear(); alwaysCut.clear()
        shadowX = 1e9f; last = 0L
        try {
            progress(5, null)
            world = program(VS, "#version 300 es\n$LIGHT$WORLD_FS")
            cutProg = program(VS, "#version 300 es\n#define CUT\n$LIGHT$WORLD_FS")
            blend = program(VS, "#version 300 es\n#define BLEND\n$LIGHT$WORLD_FS")
            skin = program(SKIN_VS, "#version 300 es\n$LIGHT$SKIN_FS")
            sky = program(SKY_VS, SKY_FS)
            depth = program(DEPTH_VS, DEPTH_FS)
            depthCut = program(DEPTH_VS, DEPTH_CUT_FS)
            progress(14, null)
            textures()
            progress(42, null)
            val city = City()
            progress(52, null)
            solid = city.solid.filterNotNull().filter { it.indices > 0 }.map { upload(it) }
            cut = city.cut.filterNotNull().filter { it.indices > 0 }.map { upload(it) }
            always.add(upload(city.far)); alwaysCut.add(upload(city.farCut))
            game.blocks = city.blocks
            progress(60, null)
            makeProps()
            Humans.load(assets) { progress(60 + (it * 39).toInt(), null) }
            shadows()
            G.glEnable(G.GL_DEPTH_TEST)
            G.glDepthFunc(G.GL_LEQUAL)
            G.glBlendFunc(G.GL_SRC_ALPHA, G.GL_ONE_MINUS_SRC_ALPHA)
            progress(100, null)
        } catch (e: Exception) {
            failed = true
            Log.e("Sham", "GL init", e)
            progress(0, "جهازك ما قدر يشغّل الرسوميات:\n${e.message}")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height }

    private fun gen(f: (IntArray) -> Unit) = IntArray(1).also(f)[0]

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = G.glCreateShader(type)
            G.glShaderSource(s, src); G.glCompileShader(s)
            if (gen { G.glGetShaderiv(s, G.GL_COMPILE_STATUS, it, 0) } == 0) throw RuntimeException(G.glGetShaderInfoLog(s))
            return s
        }
        val p = G.glCreateProgram()
        G.glAttachShader(p, shader(G.GL_VERTEX_SHADER, vs))
        G.glAttachShader(p, shader(G.GL_FRAGMENT_SHADER, fs))
        G.glLinkProgram(p)
        if (gen { G.glGetProgramiv(p, G.GL_LINK_STATUS, it, 0) } == 0) throw RuntimeException(G.glGetProgramInfoLog(p))
        return p
    }

    private fun loc(p: Int, n: String) = locs.getOrPut(p) { HashMap() }.getOrPut(n) { G.glGetUniformLocation(p, n) }

    private fun textures() {
        val size = if (lowMemory) 256 else 512
        var levels = 1
        while (size shr levels > 0) levels++
        tex = gen { G.glGenTextures(1, it, 0) }
        G.glBindTexture(ARRAY, tex)
        G.glTexStorage3D(ARRAY, levels, G.GL_RGBA8, size, size, LAYERS)
        val pixels = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888; inPremultiplied = false; inSampleSize = 512 / size
        }
        for (i in 0 until LAYERS) {
            val name = "tex/" + (if (i < 10) "0$i" else "$i")
            val stream = try { assets.open("$name.jpg") } catch (e: IOException) { assets.open("$name.png") }
            val b = stream.use { BitmapFactory.decodeStream(it, null, options) } ?: throw RuntimeException(name)
            pixels.position(0)
            b.copyPixelsToBuffer(pixels)
            pixels.position(0)
            G.glTexSubImage3D(ARRAY, 0, 0, 0, i, size, size, 1, G.GL_RGBA, G.GL_UNSIGNED_BYTE, pixels)
            b.recycle()
            progress(14 + i * 28 / LAYERS, null)
        }
        G.glGenerateMipmap(ARRAY)
        G.glTexParameteri(ARRAY, G.GL_TEXTURE_MIN_FILTER, G.GL_LINEAR_MIPMAP_LINEAR)
        G.glTexParameteri(ARRAY, G.GL_TEXTURE_MAG_FILTER, G.GL_LINEAR)
        // فلترة متباينة الاتجاه حتى تبقى الأرض واضحة من بعيد
        if (G.glGetString(G.GL_EXTENSIONS)?.contains("anisotropic") == true) G.glTexParameterf(ARRAY, 0x84FE, 4f)
    }

    private fun shadows() {
        shadowTex = gen { G.glGenTextures(1, it, 0) }
        G.glBindTexture(G.GL_TEXTURE_2D, shadowTex)
        G.glTexStorage2D(G.GL_TEXTURE_2D, 1, G.GL_DEPTH_COMPONENT24, SHADOW_SIZE, SHADOW_SIZE)
        for ((k, v) in listOf(G.GL_TEXTURE_MIN_FILTER to G.GL_LINEAR, G.GL_TEXTURE_MAG_FILTER to G.GL_LINEAR,
            G.GL_TEXTURE_WRAP_S to G.GL_CLAMP_TO_EDGE, G.GL_TEXTURE_WRAP_T to G.GL_CLAMP_TO_EDGE,
            G.GL_TEXTURE_COMPARE_MODE to G.GL_COMPARE_REF_TO_TEXTURE)) G.glTexParameteri(G.GL_TEXTURE_2D, k, v)
        shadowFbo = gen { G.glGenFramebuffers(1, it, 0) }
        G.glBindFramebuffer(G.GL_FRAMEBUFFER, shadowFbo)
        G.glFramebufferTexture2D(G.GL_FRAMEBUFFER, G.GL_DEPTH_ATTACHMENT, G.GL_TEXTURE_2D, shadowTex, 0)
        G.glDrawBuffers(1, intArrayOf(G.GL_NONE), 0)
        G.glReadBuffer(G.GL_NONE)
        G.glBindFramebuffer(G.GL_FRAMEBUFFER, 0)
    }

    private fun upload(g: Geo): Mesh {
        val vb = ByteBuffer.allocateDirect(maxOf(g.verts, 1) * 32).order(ByteOrder.nativeOrder())
        vb.asIntBuffer().put(g.v, 0, g.verts * 8)
        val ib = ByteBuffer.allocateDirect(maxOf(g.indices, 1) * 4).order(ByteOrder.nativeOrder())
        ib.asIntBuffer().put(g.i, 0, g.indices)
        val vao = gen { G.glGenVertexArrays(1, it, 0) }
        G.glBindVertexArray(vao)
        val buf = IntArray(2)
        G.glGenBuffers(2, buf, 0)
        G.glBindBuffer(G.GL_ARRAY_BUFFER, buf[0])
        G.glBufferData(G.GL_ARRAY_BUFFER, g.verts * 32, vb, G.GL_STATIC_DRAW)
        G.glBindBuffer(G.GL_ELEMENT_ARRAY_BUFFER, buf[1])
        G.glBufferData(G.GL_ELEMENT_ARRAY_BUFFER, g.indices * 4, ib, G.GL_STATIC_DRAW)
        for (i in 0..4) G.glEnableVertexAttribArray(i)
        G.glVertexAttribPointer(0, 3, G.GL_FLOAT, false, 32, 0)
        G.glVertexAttribPointer(1, 4, G.GL_BYTE, true, 32, 12)
        G.glVertexAttribPointer(2, 2, G.GL_FLOAT, false, 32, 16)
        G.glVertexAttribPointer(3, 4, G.GL_UNSIGNED_BYTE, true, 32, 24)
        G.glVertexAttribPointer(4, 4, G.GL_UNSIGNED_BYTE, false, 32, 28)
        G.glBindVertexArray(0)
        return Mesh(vao, g.indices, g.min.copyOf(), g.max.copyOf())
    }

    private fun makeProps() {
        props = arrayOf(
            upload(Geo().apply { box(0f, 0f, 0f, 1f, 1f, 1f, 0xFFFFFF, faces = 63, tile = 1f) }),
            upload(Geo().apply { tube(0f, 0f, 0f, 0.02f, 0.5f, 1f, 0xFFFFFF, seg = 12, flags = GLOWS) }),
            upload(Geo().apply { ball(0f, 0f, 0f, 0.5f, 0.42f, 0.5f, 0xFFFFFF, seg = 7, rings = 5) }))
        wheel = upload(Geo().apply { Cars.wheel(this) })
        blobMesh = upload(Geo().apply { floor(0f, 0f, 0f, 1f, 1f, BLOB, 0x000000) })
        beamMesh = upload(Geo().apply { tube(0f, 0f, 0f, 0.55f, 0.55f, 14f, 0xFFFFFF, seg = 14, tile = 14f, cap = false) })
    }

    private fun carMesh(type: Int, color: Int) = carMeshes.getOrPut(type * 0x1000000 + color) {
        upload(Geo().apply { Cars.body(this, type, color) })
    }

    // ---------- طلبات اللعبة ----------
    override fun human(body: Body) {
        if (bodyCount >= bodies.size) return
        val b = bodies[bodyCount++]
        body.palette.copyInto(b.palette); b.model = body.model; b.armsOnly = body.armsOnly
    }

    override fun car(type: Int, color: Int, x: Float, z: Float, yaw: Float, spin: Float) {
        if (carCount >= cars.size) return
        val c = cars[carCount++]
        c.type = type; c.color = color; c.x = x; c.z = z; c.yaw = yaw; c.spin = spin
    }

    override fun prop(kind: Int, x: Float, y: Float, z: Float, yaw: Float, sx: Float, sy: Float, sz: Float, color: Int, layer: Int, flags: Int) {
        if (propCount >= propList.size) return
        val p = propList[propCount++]
        p.kind = kind; p.color = color; p.layer = layer; p.flags = flags
        Matrix.setIdentityM(p.m, 0)
        Matrix.translateM(p.m, 0, x, y, z)
        Matrix.rotateM(p.m, 0, yaw, 0f, 1f, 0f)
        Matrix.scaleM(p.m, 0, sx, sy, sz)
    }

    override fun blob(x: Float, y: Float, z: Float, w: Float, d: Float, yaw: Float, strength: Float) {
        if (blobCount >= 64) return
        val o = blobCount++ * 7
        blobs[o] = x; blobs[o + 1] = y; blobs[o + 2] = z; blobs[o + 3] = w; blobs[o + 4] = d; blobs[o + 5] = yaw; blobs[o + 6] = strength
    }

    override fun beam(x: Float, z: Float, color: Int) {
        if (beamCount >= 6) return
        val o = beamCount++ * 3
        beams[o] = x; beams[o + 1] = z; beams[o + 2] = Float.fromBits(color)
    }

    // ---------- الرسم ----------
    private fun frustum(m: FloatArray) {
        for (i in 0 until 6) {
            val row = i / 2
            val sign = if (i % 2 == 0) 1f else -1f
            val p = planes[i]
            for (k in 0..3) p[k] = m[k * 4 + 3] + sign * m[k * 4 + row]
        }
    }

    private fun visible(m: Mesh): Boolean {
        for (p in planes) {
            val x = if (p[0] > 0) m.max[0] else m.min[0]
            val y = if (p[1] > 0) m.max[1] else m.min[1]
            val z = if (p[2] > 0) m.max[2] else m.min[2]
            if (p[0] * x + p[1] * y + p[2] * z + p[3] < 0) return false
        }
        return true
    }

    private fun draw(m: Mesh) {
        G.glBindVertexArray(m.vao)
        G.glDrawElements(G.GL_TRIANGLES, m.count, G.GL_UNSIGNED_INT, 0)
    }

    private fun drawCells(list: List<Mesh>, x: Float, z: Float, far: Float) {
        for (m in list) if (hypot(m.cx - x, m.cz - z) - m.radius < far && visible(m)) draw(m)
    }

    private fun renderShadow(cx: Float, cz: Float) {
        // نثبت المركز على شبكة البكسلات حتى ما يرجف الظل
        shadowX = floor(cx / 2f) * 2f
        shadowZ = floor(cz / 2f) * 2f
        Matrix.orthoM(proj, 0, -SHADOW_HALF, SHADOW_HALF, -SHADOW_HALF, SHADOW_HALF, 1f, 220f)
        Matrix.setLookAtM(view, 0, shadowX + sun[0] * 100, sun[1] * 100, shadowZ + sun[2] * 100, shadowX, 0f, shadowZ, 0f, 1f, 0f)
        Matrix.multiplyMM(light, 0, proj, 0, view, 0)
        frustum(light)
        G.glBindFramebuffer(G.GL_FRAMEBUFFER, shadowFbo)
        G.glViewport(0, 0, SHADOW_SIZE, SHADOW_SIZE)
        G.glClear(G.GL_DEPTH_BUFFER_BIT)
        G.glUseProgram(depth)
        G.glUniformMatrix4fv(loc(depth, "uVP"), 1, false, light, 0)
        for (m in solid) if (visible(m)) draw(m)
        G.glUseProgram(depthCut)
        G.glUniformMatrix4fv(loc(depthCut, "uVP"), 1, false, light, 0)
        G.glUniform1i(loc(depthCut, "uTex"), 1)
        for (m in cut) if (visible(m)) draw(m)
        G.glBindFramebuffer(G.GL_FRAMEBUFFER, 0)
    }

    private fun setup(p: Int, sunCol: FloatArray, skyCol: FloatArray, ground: FloatArray, horizon: FloatArray,
                      eye: FloatArray, glow: Float, shadowOn: Boolean) {
        G.glUseProgram(p)
        G.glUniformMatrix4fv(loc(p, "uVP"), 1, false, vp, 0)
        G.glUniformMatrix4fv(loc(p, "uLight"), 1, false, light, 0)
        G.glUniform3fv(loc(p, "uSun"), 1, sun, 0)
        G.glUniform3fv(loc(p, "uSunCol"), 1, sunCol, 0)
        G.glUniform3fv(loc(p, "uSky"), 1, skyCol, 0)
        G.glUniform3fv(loc(p, "uGround"), 1, ground, 0)
        G.glUniform3fv(loc(p, "uHorizon"), 1, horizon, 0)
        G.glUniform3f(loc(p, "uEye"), eye[0], eye[1], eye[2])
        G.glUniform1f(loc(p, "uNight"), glow)
        G.glUniform1f(loc(p, "uTime"), game.time)
        G.glUniform1f(loc(p, "uShadowOn"), if (shadowOn) 1f else 0f)
        val c = game.car
        val fx = sin(c.yaw); val fz = cos(c.yaw)
        G.glUniform4f(loc(p, "uHead"), c.x + fx * 2.3f, 0.75f, c.z + fz * 2.3f, if (game.lights && game.mode == Mode.PLAY) 1f else 0f)
        G.glUniform3f(loc(p, "uHeadDir"), fx * 0.985f, -0.17f, fz * 0.985f)
        G.glUniform1i(loc(p, "uShadow"), 0)
        G.glUniform1i(loc(p, "uTex"), 1)
        G.glUniform1i(loc(p, "uSkin"), 2)
        G.glUniform1i(loc(p, "uNorm"), 3)
        G.glUniformMatrix4fv(loc(p, "uModel"), 1, false, identity, 0)
    }

    override fun onDrawFrame(gl: GL10?) {
        // حد الفريمات: منستنى لآخر لحظة قبل موعد الإطار الجاي
        val cap = FPS_CAPS[game.save.fpsCap]
        if (cap > 0 && last != 0L) {
            val wait = (last + 1_000_000_000L / cap - System.nanoTime()) / 1_000_000L - 2
            if (wait > 0) try { Thread.sleep(wait) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        }
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
        frames++
        if (last != 0L) clock += (now - last) / 1e9f
        if (clock >= 1f) { game.frameRate(frames / clock); frames = 0; clock = 0f }
        last = now
        if (failed) return
        game.update(dt)

        val t = game.dayTime
        val dir = when (t) { 0 -> floatArrayOf(0.42f, 0.74f, 0.52f); 1 -> floatArrayOf(0.64f, 0.46f, 0.3f); else -> floatArrayOf(-0.35f, 0.75f, 0.4f) }
        val len = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2])
        for (i in 0..2) sun[i] = dir[i] / len
        // إضاءة ناعمة مريحة للعين
        val sunCol = when (t) { 0 -> floatArrayOf(0.92f, 0.83f, 0.68f); 1 -> floatArrayOf(1.02f, 0.66f, 0.38f); else -> floatArrayOf(0.07f, 0.1f, 0.19f) }
        val skyCol = when (t) { 0 -> floatArrayOf(0.34f, 0.43f, 0.60f); 1 -> floatArrayOf(0.30f, 0.31f, 0.45f); else -> floatArrayOf(0.035f, 0.052f, 0.11f) }
        val ground = when (t) { 0 -> floatArrayOf(0.27f, 0.22f, 0.17f); 1 -> floatArrayOf(0.24f, 0.17f, 0.13f); else -> floatArrayOf(0.035f, 0.03f, 0.033f) }
        val horizon = when (t) { 0 -> floatArrayOf(0.55f, 0.58f, 0.60f); 1 -> floatArrayOf(0.66f, 0.40f, 0.26f); else -> floatArrayOf(0.028f, 0.038f, 0.075f) }
        val glow = floatArrayOf(0f, 0.3f, 1f)[t]
        val shadowOn = game.save.quality > 0 && t != 2

        bodyCount = 0; carCount = 0; propCount = 0; blobCount = 0; beamCount = 0
        val c = game.camera()
        val fx = game.focusX
        val fz = game.focusZ

        G.glActiveTexture(G.GL_TEXTURE1)
        G.glBindTexture(ARRAY, tex)
        G.glActiveTexture(G.GL_TEXTURE0)
        G.glBindTexture(G.GL_TEXTURE_2D, 0)
        G.glEnable(G.GL_DEPTH_TEST)
        G.glDepthMask(true)
        // الظل ما بينحسب إلا لما يبعد اللاعب أو يتغير الوقت
        if (shadowOn && (abs(fx - shadowX) > 14f || abs(fz - shadowZ) > 14f || shadowTime != t)) {
            shadowTime = t
            renderShadow(fx, fz)
        }

        val fov = game.fov()
        Matrix.perspectiveM(proj, 0, fov, w.toFloat() / h, if (game.firstPerson()) 0.07f else 0.14f, 700f)
        Matrix.setLookAtM(view, 0, c[0], c[1], c[2], c[3], c[4], c[5], 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        vp.copyInto(game.vp)
        frustum(vp)
        game.draw(this)

        G.glViewport(0, 0, w, h)
        G.glClear(G.GL_DEPTH_BUFFER_BIT or G.GL_COLOR_BUFFER_BIT)
        G.glActiveTexture(G.GL_TEXTURE0)
        G.glBindTexture(G.GL_TEXTURE_2D, shadowTex)
        for (p in intArrayOf(skin, cutProg, blend, world)) setup(p, sunCol, skyCol, ground, horizon, c, glow, shadowOn)

        // 1) المدينة الثابتة
        G.glEnable(G.GL_CULL_FACE)
        val view3d = if (game.save.quality == 0) 130f else 210f
        drawCells(solid, c[0], c[2], view3d)
        for (m in always) draw(m)

        // 2) السيارات والأغراض
        val uModel = loc(world, "uModel")
        for (i in 0 until carCount) drawCar(cars[i], uModel)
        for (i in 0 until propCount) {
            val p = propList[i]
            tint(p, uModel)
        }
        G.glUniformMatrix4fv(uModel, 1, false, identity, 0)

        // 3) الناس
        G.glDisable(G.GL_CULL_FACE)
        G.glUseProgram(skin)
        G.glUniform1f(loc(skin, "uBump"), if (game.save.quality == 2) 1f else 0f)
        for (i in 0 until bodyCount) drawBody(bodies[i])

        // 4) الشجر والدرابزين
        G.glUseProgram(cutProg)
        drawCells(cut, c[0], c[2], if (game.save.quality == 0) 65f else 105f)
        for (m in alwaysCut) if (visible(m)) draw(m)

        // 5) السما
        G.glUseProgram(sky)
        Matrix.invertM(inv, 0, vp, 0)
        G.glUniformMatrix4fv(loc(sky, "uInv"), 1, false, inv, 0)
        G.glUniform3f(loc(sky, "uEye"), c[0], c[1], c[2])
        G.glUniform3fv(loc(sky, "uSun"), 1, sun, 0)
        G.glUniform3fv(loc(sky, "uSunCol"), 1, sunCol, 0)
        G.glUniform3fv(loc(sky, "uSky"), 1, skyCol, 0)
        G.glUniform3fv(loc(sky, "uHorizon"), 1, horizon, 0)
        G.glUniform1f(loc(sky, "uTime"), game.time)
        G.glUniform1f(loc(sky, "uNight"), if (t == 2) 1f else 0f)
        G.glUniform1i(loc(sky, "uTex"), 1)
        G.glBindVertexArray(0)
        G.glDrawArrays(G.GL_TRIANGLES, 0, 3)

        // 6) الظلال تحت الأجسام وأعمدة الضو
        G.glEnable(G.GL_BLEND)
        G.glDepthMask(false)
        G.glUseProgram(blend)
        val bm = loc(blend, "uModel")
        val alpha = loc(blend, "uAlpha")
        for (i in 0 until blobCount) {
            val o = i * 7
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, blobs[o], blobs[o + 1], blobs[o + 2])
            Matrix.rotateM(model, 0, blobs[o + 5], 0f, 1f, 0f)
            Matrix.scaleM(model, 0, blobs[o + 3], 1f, blobs[o + 4])
            G.glUniformMatrix4fv(bm, 1, false, model, 0)
            G.glUniform1f(alpha, blobs[o + 6] * if (t == 2) 0.6f else 1f)
            draw(blobMesh)
        }
        for (i in 0 until beamCount) {
            val o = i * 3
            val color = beams[o + 2].toRawBits()
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, beams[o], 0f, beams[o + 1])
            G.glUniformMatrix4fv(bm, 1, false, model, 0)
            G.glUniform1f(alpha, 0.22f + sin(game.time * 3) * 0.05f)
            // اللون ثابت لكل رأس في هالمجسم
            G.glVertexAttrib4f(3, (color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f, 1f)
            G.glBindVertexArray(beamMesh.vao)
            G.glDisableVertexAttribArray(3)
            G.glDrawElements(G.GL_TRIANGLES, beamMesh.count, G.GL_UNSIGNED_INT, 0)
            G.glEnableVertexAttribArray(3)
        }
        G.glDepthMask(true)
        G.glDisable(G.GL_BLEND)
        G.glBindVertexArray(0)
    }

    private fun drawCar(car: CarDraw, uModel: Int) {
        val deg = Math.toDegrees(car.yaw.toDouble()).toFloat()
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, car.x, 0f, car.z)
        Matrix.rotateM(model, 0, deg, 0f, 1f, 0f)
        G.glUniformMatrix4fv(uModel, 1, false, model, 0)
        draw(carMesh(car.type, car.color))
        val half = Cars.half(car.type) - 0.14f
        val axle = Cars.axle(car.type)
        for (side in intArrayOf(-1, 1)) for (end in intArrayOf(-1, 1)) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, car.x, 0f, car.z)
            Matrix.rotateM(model, 0, deg, 0f, 1f, 0f)
            Matrix.translateM(model, 0, side * half, Cars.WHEEL_R, end * axle)
            Matrix.rotateM(model, 0, car.spin % 360f, 1f, 0f, 0f)
            if (side < 0) Matrix.rotateM(model, 0, 180f, 0f, 1f, 0f)
            G.glUniformMatrix4fv(uModel, 1, false, model, 0)
            draw(wheel)
        }
    }

    /** غرض متحرك: اللون والخامة ثابتين لكل الرؤوس */
    private fun tint(p: PropDraw, uModel: Int) {
        val m = props[p.kind]
        G.glUniformMatrix4fv(uModel, 1, false, p.m, 0)
        G.glBindVertexArray(m.vao)
        G.glDisableVertexAttribArray(3)
        G.glDisableVertexAttribArray(4)
        G.glVertexAttrib4f(3, (p.color shr 16 and 255) / 255f, (p.color shr 8 and 255) / 255f, (p.color and 255) / 255f, 1f)
        G.glVertexAttrib4f(4, p.layer.toFloat(), p.flags.toFloat(), 0f, 0f)
        G.glDrawElements(G.GL_TRIANGLES, m.count, G.GL_UNSIGNED_INT, 0)
        G.glEnableVertexAttribArray(3)
        G.glEnableVertexAttribArray(4)
    }

    private fun drawBody(body: Body) {
        val av = Humans.avatars[body.model]
        G.glUniform4fv(loc(skin, "uBones"), BONES * 3, body.palette, 0)
        G.glUniform1f(loc(skin, "uArms"), if (body.armsOnly) 1f else 0f)
        for (s in 0..2) {
            // الأذرع من قسم الجسم فقط
            if (av.counts[s] == 0 || (body.armsOnly && s != 0)) continue
            G.glActiveTexture(G.GL_TEXTURE2); G.glBindTexture(G.GL_TEXTURE_2D, av.color[s])
            G.glActiveTexture(G.GL_TEXTURE3); G.glBindTexture(G.GL_TEXTURE_2D, av.normal[s])
            G.glUniform1i(loc(skin, "uPart"), s)
            G.glBindVertexArray(av.vaos[s])
            G.glDrawElements(G.GL_TRIANGLES, av.counts[s], G.GL_UNSIGNED_SHORT, 0)
        }
        G.glActiveTexture(G.GL_TEXTURE0)
    }
}
