"""Builds the airliners described in specs.py and specs_more.py: every airplane in the game except the A300-A380 and the 737.
Units are metres; x runs nose -> tail, z=0 is the ground.
Run: blender -b --factory-startup -P build_airliner.py -- <variant> [outdir] [draft|final|web] [shot,shot,...]
Variants are the names in the two specs files, which are also the game's file names, e.g. boeing-777-300er.
"web" writes only <variant>.glb: fewer segments and Draco compression, for the game.
"""
import bpy, sys, os
import numpy as np
from math import sin, cos, radians, pi, sqrt, atan2, asin
from functools import lru_cache
from mathutils import Vector
sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import specs, specs_more

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
VARIANT = argv.pop(0)
D = {**specs.P, **specs_more.P}[VARIANT]
LF, BOT, DX, HIGHWING, WG = D["L"], D["bot"], D.get("dx", 0), D.get("high", False), D["wing"]
OUT = os.path.abspath(argv[0] if argv else os.path.dirname(__file__))
FINAL = len(argv) > 1 and argv[1] == "final"
WEB = len(argv) > 1 and argv[1] == "web"
SHOTS = argv[2].split(",") if len(argv) > 2 else None   # e.g. "side,hero"; "none" only builds

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
root = bpy.data.objects.new(VARIANT, None)
scene.collection.objects.link(root)

# ---------------------------------------------------------------- materials
def mat(name, rgb, rough=.4, metal=0., coat=0.):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*rgb, 1)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    b.inputs["Clearcoat"].default_value = coat
    return m
WHITE = mat("Paint white", (.83, .84, .85), .32, 0, .5)
WING  = mat("Wing grey", (.50, .52, .55), .38, 0, .2)
METAL = mat("Bare metal", (.72, .73, .75), .22, 1)
DARK  = mat("Exhaust metal", (.20, .19, .18), .38, 1)
FAN   = mat("Fan blades", (.10, .105, .12), .35, .7)
LINER = mat("Inlet liner", (.33, .34, .36), .6)
GLASS = mat("Glass", (.012, .016, .022), .12, 0, 1)
PANE  = mat("Cockpit glass", (.012, .016, .022), .08, 0, 1)
MASK  = mat("Cockpit mask", (.006, .006, .007), .45)
FRAME = mat("Window frame", (.34, .36, .39), .5)
LINE  = mat("Panel line", (.23, .25, .28), .6)
TYRE  = mat("Tyre", (.018, .018, .02), .8)
STRUT = mat("Gear", (.55, .57, .6), .4, .3)

# ---------------------------------------------------------------- mesh helpers
def mesh(name, verts, faces, material, smooth=True, angle=40, fix=True):
    me = bpy.data.meshes.new(name)
    me.from_pydata([tuple(map(float, v)) for v in verts], [], faces)
    me.validate()
    if fix:
        import bmesh
        bm = bmesh.new(); bm.from_mesh(me)
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
        bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        bm.to_mesh(me); bm.free()
    me.materials.append(material)
    for p in me.polygons: p.use_smooth = smooth
    me.use_auto_smooth = True; me.auto_smooth_angle = radians(angle)
    ob = bpy.data.objects.new(name, me); ob.parent = root
    scene.collection.objects.link(ob)
    return ob

def loft(name, rings, material, caps=(True, True), **k):
    n = len(rings[0]); v = [p for r in rings for p in r]; f = []
    for i in range(len(rings) - 1):
        for j in range(n):
            a, b = i*n + j, i*n + (j+1) % n
            f.append((a, b, b+n, a+n))
    if caps[0]: f.append(tuple(range(n)))
    if caps[1]: f.append(tuple(range(len(v)-n, len(v))))
    return mesh(name, v, f, material, **k)

def tube(name, a, b, r, material, r2=None, n=20):
    a, b = Vector(a), Vector(b); d = (b-a).normalized()
    u = d.orthogonal().normalized(); w = d.cross(u); r2 = r2 or r
    ring = lambda c, q: [c + q*(cos(t)*u + sin(t)*w) for t in np.linspace(0, 2*pi, n, False)]
    return loft(name, [ring(a, r), ring(b, r2)], material)

def pchip(xs, ys):
    """Monotone cubic: smooth, with no overshoot on the constant section."""
    xs, ys = np.array(xs, float), np.array(ys, float)
    h = np.diff(xs); d = np.diff(ys)/h; m = np.zeros_like(ys)
    for i in range(1, len(xs)-1):
        if d[i-1]*d[i] > 0:
            a, b = 2*h[i]+h[i-1], h[i]+2*h[i-1]
            m[i] = (a+b)/(a/d[i-1] + b/d[i])
    m[0], m[-1] = d[0], d[-1]
    def f(x):
        i = int(np.clip(np.searchsorted(xs, x)-1, 0, len(h)-1)); t = (x-xs[i])/h[i]
        return ((1+2*t)*(1-t)**2*ys[i] + t*(1-t)**2*h[i]*m[i]
                + t*t*(3-2*t)*ys[i+1] + t*t*(t-1)*h[i]*m[i+1])
    return f

# ---------------------------------------------------------------- fuselage
_o = D["nose"] + [(LF+x, t, b, w) for x, t, b, w in D["tail"]]
H0, W0 = max(r[1] for r in _o), max(r[3] for r in _o)
HIGH, WIDE = D.get("size", (H0, 2*W0)); ZS, WS_ = HIGH/H0, WIDE/2/W0      # drawings are scaled to the published section
FUS = [(x, BOT+t*ZS, BOT+b*ZS, w*WS_) for x, t, b, w in _o]
CROWN = BOT + HIGH; RAD = WIDE/2; SC = HIGH/5.64                          # SC: size relative to an A330, for details
NOSE, CONE = D["nose"][-1][0], LF + D["tail"][0][0]                       # the constant section runs between these
sx = [sqrt(r[0]) for r in FUS]
top, bot, wid = (pchip(sx, [r[i] for r in FUS]) for i in (1, 2, 3))
LOBE = D.get("lobe"); SQ = D.get("square")
if LOBE: lobe_c, lobe_h = pchip(*zip(*LOBE["crown"])), pchip(*zip(*LOBE["half"]))
@lru_cache(maxsize=60000)
def sec(x):
    """Height of the widest point, half-heights above and below it, half-width, and the upper lobe (centre, radius) if any."""
    s = sqrt(max(x, 0)); t, b, w = top(s), bot(s), wid(s); lobe = None; m = t
    if LOBE and x < NOSE:
        m = min(t, BOT + lobe_c(min(x, 16))*ZS); r = min(lobe_h(min(x, 11))*WS_, w)
    c = (m+b)/2; u = m-c
    if LOBE and x < NOSE and t > m + 1e-4:
        d = (t-c)*w/u - r                                                 # in the frame where the main lobe is a circle
        if d > w-r + 1e-6: lobe = (d, r)
    return c, u, c-b, w, lobe
def swell(x, th):
    """How far the skin lies outside the plain ellipse: the 747's upper deck, or the Twin Otter's boxy section."""
    c, u, l, w, lobe = sec(x)
    if SQ:
        p = float(np.interp(x, *(zip(*D["sq"]) if "sq" in D else ([1, 3.6, CONE, LF], [2.1, SQ, SQ, 2.4])))); return (abs(sin(th))**p + abs(cos(th))**p)**(-1/p)
    if not lobe: return 1.
    d, r = lobe; el = atan2(cos(th), abs(sin(th))); a = asin((w-r)/d)      # hull of the two circles
    if el <= a: return 1.
    if el < atan2(d + r*sin(a), r*cos(a)): return 1/cos(el-a)
    return (d*sin(el) + sqrt(max(r*r - (d*cos(el))**2, 0)))/w
def skin(x, th):
    c, u, l, w, _ = sec(x); k = cos(th); q = swell(x, th)
    return Vector((x, w*sin(th)*q, c + (u if k > 0 else l)*k*q))
def fus(x, th, off=0.):
    """Point on the skin; th is measured from the crown, positive to +y."""
    p = skin(x, th)
    if off:
        e = .02
        n = (skin(x+e, th)-skin(x-e, th)).cross(skin(x, th+.01)-skin(x, th-.01)).normalized()
        if n.dot(p - Vector((x+.001, 0, sec(x)[0]))) < 0: n = -n
        p += n*off
    return p
def bis(f, lo, hi, n=26):
    for _ in range(n):
        m = (lo+hi)/2
        if f(m): lo = m
        else: hi = m
    return (lo+hi)/2
def side(x, z):
    c, u, l, w, lobe = sec(x)
    if lobe or SQ: return x, bis(lambda t: skin(x, t).z > z, 0, pi)
    return x, float(np.arccos(np.clip((z-c)/(u if z > c else l), -1, 1)))
def front(x, y):
    c, u, l, w, lobe = sec(x)
    if lobe or SQ: return x, bis(lambda t: skin(x, t).y < y, 0, pi/2)
    return x, float(np.arcsin(np.clip(y/w, -1, 1)))

WSC = D["ws"]
xs = np.concatenate([np.linspace(0.0, sqrt(NOSE), 100 if LOBE else 70)[1:]**2, np.linspace(NOSE+.4, CONE, max(6, int((CONE-NOSE)/1.8))), np.linspace(CONE+.4, LF, 40)])
nn = 99 if LOBE else 69
xs[0] = .002
if WEB: xs = np.concatenate([xs[:nn:2], xs[nn:]])
N = 72 if WEB else 96
loft("Fuselage", [[skin(x, t) for t in np.linspace(0, 2*pi, N, False)] for x in xs], WHITE, caps=(True, bool(D.get("noapu"))))
c, u, l, w, _ = sec(LF)
if not D.get("noapu"): loft("APU exhaust", [[(x, k*w*sin(t), c + k*u*cos(t)) for t in np.linspace(0, 2*pi, 32, False)]
     for x, k in ((LF-.02, 1.0), (LF, .92), *(((LF, .88), (LF-1.2*SC, .70)) if "sduct" in D else ((LF, .72), (LF-.18*SC, .66))))], DARK, caps=(False, "sduct" not in D))
if "sduct" in D: loft("APU exhaust", [[(LF-1.15*SC, k*w*sin(t), c + k*u*cos(t)) for t in np.linspace(0, 2*pi, 32, False)] for k in (.8, .02)], TYRE, caps=(False, False))

def quad(corners, u, v):
    """Bilinear map of (-1..1)^2 onto corners ordered BL, BR, TR, TL."""
    a, b = (u+1)/2, (v+1)/2
    k = ((1-a)*(1-b), a*(1-b), a*b, (1-a)*b)
    return [sum(k[i]*corners[i][j] for i in range(4)) for j in (0, 1)]
def super_xy(t, p):
    g = lambda q: np.sign(q)*abs(q)**(2/p)
    return g(cos(t)), g(sin(t))
def loop(p, n):
    """Superellipse points evenly spaced by arc length, so straight sides follow the skin."""
    q = np.array([super_xy(t, p) for t in np.linspace(0, 2*pi, 4001)])
    d = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(q, axis=0).T))])
    k = np.linspace(0, d[-1], n, False)
    return list(zip(np.interp(k, d, q[:, 0]), np.interp(k, d, q[:, 1])))
def patch(name, corners, sgn, material, p=6, off=.012, n=40, rings=6):
    """Rounded, filled decal that hugs the skin."""
    if WEB: n, rings = 12, 2
    v = [fus(*(lambda q: (q[0], sgn*q[1]))(quad(corners, 0, 0)), off)]; f = []
    for i in range(1, rings+1):
        for a, b in loop(p, n):
            q = quad(corners, a*i/rings, b*i/rings)
            v.append(fus(q[0], sgn*q[1], off))
    for j in range(n):
        f.append((0, 1+j, 1+(j+1) % n))
        for i in range(rings-1):
            a, b = 1+i*n+j, 1+i*n+(j+1) % n
            f.append((a, b, b+n, a+n))
    ob = mesh(name, v, f, material, fix=False)
    return outward(ob)
def straight(pts, view, n=5):
    """Subdivide a polygon so its edges stay straight in the front (y, z) or side (x, z) view."""
    out = []
    def outside(x, y, z):
        t = side(x, z)[1]; return z > fus(x, 0).z or y > skin(x, t).y
    for a, b in zip(pts, pts[1:] + pts[:1]):
        A, B = fus(*a), fus(*b)
        for t in np.linspace(0, 1, n+1)[:-1]:
            q = A.lerp(B, t)
            if view == "side": out.append(side(q.x, q.z)); continue
            x = bis(lambda x: outside(x, q.y, q.z), .3, WSC[1][1][0]+1.2, 40)   # first station whose section reaches (y, z)
            out.append(front(x, q.y))
    return out
def pane(name, pts, sgn, cut=.05):
    """Glass pane from an (x, theta) polygon with rounded corners, over a slim grey frame."""
    P = [np.array(q, float) for q in pts]; k = np.array([1, 1.5]); path = []
    for i, q in enumerate(P):
        for o in (P[i-1], P[(i+1) % len(P)]):
            e = o-q; d = np.hypot(*(e*k)); path.append(q + e*min(cut/d, .45))
    n = len(P); loop_ = []
    for i in range(n):
        a, c, b = path[2*i], P[i], path[2*i+1]
        loop_ += [(1-t)**2*a + 2*t*(1-t)*c + t*t*b for t in np.linspace(0, 1, 3)]
        nx = path[(2*i+2) % (2*n)]
        loop_ += [b + (nx-b)*t for t in ((.5,) if not (D.get("finepane") or POST) else (.2, .4, .6, .8))]
    L = np.array(loop_); mid = L.mean(axis=0); m = len(L)
    for tag, grow, off, mt in (("frame", .028, .020, FRAME), ("glass", 0, .026, PANE)):
        d = (L-mid)*k; out = mid + (L-mid)*(1 + grow/np.hypot(d[:, 0], d[:, 1]))[:, None]
        off += .010*D.get("finepane", 0) + (.004 if POST else 0); v = [fus(mid[0], sgn*mid[1], off)]; f = []; R = 16 if D.get("finepane") else 10 if POST else 6
        for j in range(1, R+1):
            for q in mid + (out-mid)*j/R: v.append(fus(q[0], sgn*q[1], off))
        for j in range(m):
            f.append((0, 1+j, 1+(j+1) % m))
            f += [(1+i*m+j, 1+i*m+(j+1) % m, 1+(i+1)*m+(j+1) % m, 1+(i+1)*m+j) for i in range(R-1)]
        outward(mesh(name+" "+tag, v, f, mt, fix=False))
def outward(ob):
    me = ob.data
    if sum((pl.normal.dot(pl.center - Vector((pl.center.x + .3, 0, BOT+HIGH/2))))*pl.area for pl in me.polygons) < 0:
        me.flip_normals()
    return ob
def outline(name, x, z0, z1, w, sgn, line=.03, p=9, n=120):
    if WEB: n = 64
    v, f = [], []
    for k in (0, 1):
        for a, b in loop(p, n):
            X = x + a*(w/2 - k*line); Z = (z0+z1)/2 + b*((z1-z0)/2 - k*line)
            q = side(X, Z); v.append(fus(q[0], sgn*q[1], .010))
    for j in range(n): f.append((j, (j+1) % n, n+(j+1) % n, n+j))
    outward(mesh(name, v, f, LINE, fix=False))
rect = lambda x, z, w, h: [side(x-w/2, z-h/2), side(x+w/2, z-h/2), side(x+w/2, z+h/2), side(x-w/2, z+h/2)]

S = lambda x, z: side(x, BOT+z*ZS)
# Flight deck: windscreen, then the side panes, with heights above the belly
WS, PANES = WSC, D["panes"]; MASKED = D.get("masked")
if MASKED: FRAME = MASK
cut = .05*min(1, SC*1.15)
WIN = [(a, b, p, BOT+z*ZS, w, h) for a, b, p, z, w, h in D["win"]]
DOORS = [(x, BOT+a*ZS, BOT+b*ZS, w, k) for x, a, b, w, k in D["doors"]]
# The windscreen's outer edge runs along the first side pane, a slim post away from it. Boeings, whose corners were
# measured from Boeing's own drawings, keep them (post 0), as do cockpits behind a mask.
POST = 0 if MASKED or not PANES else D.get("post", 0 if VARIANT.startswith("boeing") else .13*max(min(SC, 1), .65))
def beside(a, b, n=7):
    """Points on the skin, POST in front of the pane edge a-b (straight in the side view)."""
    A, B = fus(*a), fus(*b); q = [side(*A.lerp(B, t).xz) for t in np.linspace(0, 1, n)]; out = []
    for k, (x, t) in enumerate(q):
        e = (fus(*q[min(k+1, n-1)]) - fus(*q[max(k-1, 0)])).normalized()
        nrm = (skin(x+.02, t)-skin(x-.02, t)).cross(skin(x, t+.01)-skin(x, t-.01)).normalized()
        d = nrm.cross(e).normalized(); d = d if d.x < 0 else -d
        g = fus(x, t) + d*POST; out.append(front(g.x, g.y) if t < pi/4 else side(g.x, g.z))
    return out
lo_, hi_ = front(WS[0][0], .04), front(WS[0][1], .04)
if POST:
    edge = beside(S(*PANES[0][0]), S(*PANES[0][-1]))
    zt = fus(*edge[-1]).z + .03*HIGH           # the top edge rises towards the middle, never dips
    if fus(hi_[0], 0).z < zt: hi_ = front(bis(lambda x: fus(x, 0).z < zt, hi_[0], hi_[0]+2), .04)
    screen = straight([lo_, edge[0]], "front")[:5] + edge + straight([edge[-1], hi_], "front")[:5][1:] + straight([hi_, lo_], "front")[:5]
elif D.get("swept"):                           # edges sweep back around a flat-sided body instead of following its nose
    q = [lo_, S(*WS[1][0]), S(*WS[1][1]), hi_]
    screen = [(a[0]+(b[0]-a[0])*(t**D["swept"] if i == 0 else t), a[1]+(b[1]-a[1])*t) for i, (a, b) in enumerate(zip(q, q[1:]+q[:1])) for t in np.linspace(0, 1, 9)[:-1]]
else: screen = straight([lo_, S(*WS[1][0]), S(*WS[1][1]), hi_], "front")
for s, L in ((-1, "L"), (1, "R")):
    pane("Windscreen "+L, screen, s, cut)
    for i, q in enumerate(PANES): pane(f"Side window {i} "+L, straight([S(*k) for k in q], "side"), s, cut)
    if MASKED:                                 # a band from the centre post to a rounded end behind the last pane
        def edge(pts, n=12):
            out = []
            for a, b, view in pts: out += straight([a, b], view, n)[:n]
            return out
        zz = [q[1] for q in PANES[-1]]; zc = (max(zz)+min(zz))/2; rz = (max(zz)-min(zz))/2 + .08; xe = max(q[0] for q in PANES[-1]) - .22
        end = [S(xe + .36*sin(t), zc + rz*cos(t)) for t in np.linspace(0, pi, 37)]
        a, b = S(WS[1][1][0]+.03, WS[1][1][1]+.08), S(WS[1][0][0]-.03, WS[1][0][1]-.08)
        up = edge([(front(WS[0][1]+.09, 0), a, "front"), (a, end[0], "side")]) + end[:19]
        lo = edge([(front(WS[0][0]-.07, 0), b, "front"), (b, end[-1], "side")]) + end[:17:-1]
        R = 10; n = len(up); v = []
        for a, b in zip(up, lo):
            for k in np.linspace(0, 1, R): v.append(fus(a[0]+(b[0]-a[0])*k, s*(a[1]+(b[1]-a[1])*k), .010))
        outward(mesh("Cockpit mask "+L, v, [(i*R+k, i*R+k+1, (i+1)*R+k+1, (i+1)*R+k) for i in range(n-1) for k in range(R-1)], MASK, fix=False))
    mine = [d for d in DOORS if L in d[4]]
    for a, b, p, z, w, h in WIN:
        for i in range(int((b-a)/p + 1e-6) + 1):
            x = a + i*p
            if D.get("doorwin") or all(abs(x-d[0]) > d[3]/2 + w/2 + .10 or not d[1] < z < d[2] for d in mine):
                patch(f"Window {L}{i:02d}", rect(x, z, w, h), s, GLASS, D.get("winp", 3.2), n=20, rings=3)
    for x, z0, z1, w, _ in mine:
        ln = .035*max(min(SC, 1), .62)
        outline(f"Door {L}{x:.0f}", x, z0, z1, w, s, ln)
        zw = min((q[3] for q in WIN), key=lambda q: abs(q-(z0+z1)/2-.2))
        if z0 < zw < z1:
            if not D.get("doorwin"): patch(f"Door window {L}{x:.0f}", rect(x, zw+.04, .17, .26), s, GLASS, 3, n=20, rings=3)
            patch(f"Door handle {L}{x:.0f}", rect(x+w*.22, z0+(z1-z0)*.40, .22*w, .07), s, LINE, 5, n=16, rings=2)
    if "pdoor" in D:                           # cockpit door with a slanted front: corners (x, z), rounded
        P = [np.array((x, BOT+z*ZS)) for x, z in D["pdoor"]]; m = len(P); mid = sum(P)/m; ln = .022; v = []
        lp = [(1-t)**2*(c+(a-c)*.16) + 2*t*(1-t)*c + t*t*(c+(b-c)*.16) for a, c, b in zip(P[-1:]+P, P, P[1:]+P[:1]) for t in np.linspace(0, 1, 6)]
        lp = [a+(b-a)*t for a, b in zip(lp, lp[1:]+lp[:1]) for t in (0, .2, .4, .6, .8)]; m = len(lp)
        for k in (0, ln):
            for q in lp:
                i_ = min(range(m), key=lambda i: abs(lp[i]-q).sum()); e = lp[(i_+1) % m]-lp[i_-1]; e = np.array((-e[1], e[0]))/np.hypot(*e)
                u = q + e*k*(1 if e.dot(mid-q) > 0 else -1); a = side(*u); v.append(fus(a[0], s*a[1], .014))
        outward(mesh("Cockpit door "+L, v, [(j, (j+1) % m, m+(j+1) % m, m+j) for j in range(m)], LINE, fix=False))
        hx, hz = D["pdoor"][2]; patch("Cockpit door handle "+L, rect(hx-.17, BOT+(hz*.5+D["pdoor"][3][1]*.5)*ZS, .15, .06), s, LINE, 5, n=16, rings=2)
    # Nose cone joint
    xr = D.get("radome", .185*HIGH)
    v = [fus(xr+d, s*t, .004) for t in np.linspace(0, pi, 49) for d in (-.01, .01)]
    outward(mesh("Radome line "+L, v, [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(48)], LINE, fix=False))
for sg, key in ((1, "cargo"), (-1, "cargol")): # lower and baggage doors
    for x, z0, z1, w in D.get(key, ()):
        lift = max(BOT + z0*ZS, bot(sqrt(x+w/2)) + .16*SC) - BOT - z0*ZS
        outline(f"Cargo door {x:.0f}", x, BOT+z0*ZS+lift, BOT+z1*ZS+lift, w, sg, .035*max(min(SC, 1), .62), 7)

# Wing-body fairing: from, to, widest part from and to, half-width, bottom, top
if D["fairing"]:
    FA, FB, FC, FD, FW, FZ0, FZ1 = D["fairing"]; rings = []
    for x in np.linspace(FA, FB, 60):
        q = (FC-x)/(FC-FA) if x < FC else max(x-FD, 0)/(FB-FD); g = max(1-q**2.4, 0)**.55
        zc = BOT + (FZ0+FZ1)/2 + (1-g)*.35*SC*(-1 if HIGHWING else 1); hz = (FZ1-FZ0)/2
        rings.append([(DX+x, FW*(.18+.82*g)*super_xy(t, 2.8)[0], zc + hz*(.12+.88*g)*super_xy(t, 2.8)[1]) for t in np.linspace(0, 2*pi, 64, False)])
    loft("Belly fairing", rings, WHITE)

# ---------------------------------------------------------------- flying surfaces
def foil(tc, camber=0., n=26):
    """Closed section, trailing edge -> upper -> nose -> lower."""
    c = (1-np.cos(np.linspace(0, pi, n)))/2
    y = 5*tc*(.2969*np.sqrt(c) - .126*c - .3516*c**2 + .2843*c**3 - .1015*c**4)
    m = camber*4*c*(1-c)
    up, lo = list(zip(c, m+y)), list(zip(c, m-y))
    return up[::-1] + lo[1:]
def foil_z(cx, tc, camber, upper):
    y = 5*tc*(.2969*sqrt(cx) - .126*cx - .3516*cx**2 + .2843*cx**3 - .1015*cx**4)
    return camber*4*cx*(1-cx) + (y if upper else -y)

class Surface:
    """Stations: (LE point, chord, t/c, camber, cant) in the +y half."""
    def __init__(self, st): self.st = st
    def at(self, i, cx, cz, s):
        (x, y, z), ch, tc, cam, cant = self.st[i]
        return Vector((x+cx*ch, s*(y - sin(cant)*cz*ch), z + cos(cant)*cz*ch))
    def build(self, name, s, material):
        return loft(name, [[self.at(i, a, b, s) for a, b in foil(st[2], st[3])] for i, st in enumerate(self.st)], material)
    def pt(self, y, cx, upper, s, off=.006):
        k = [q[0][1] for q in self.st]
        i = int(np.clip(np.searchsorted(k, y)-1, 0, len(k)-2)); t = (y-k[i])/(k[i+1]-k[i])
        def P(j):
            return self.at(j, cx, foil_z(cx, self.st[j][2], self.st[j][3], upper) + (off if upper else -off)/self.st[j][1], s)
        return P(i).lerp(P(i+1), t)
    def line(self, name, a, b, s, w=.028, n=24, faces=(True, False)):
        """Panel line from (y, chord fraction) a to b."""
        for up in faces:
            pts = [self.pt(a[0]+(b[0]-a[0])*t, a[1]+(b[1]-a[1])*t, up, s) for t in np.linspace(0, 1, n)]
            v = []
            for i, p in enumerate(pts):
                d = (pts[min(i+1, n-1)]-pts[max(i-1, 0)]).normalized()
                q = d.cross(Vector((0, 0, 1))).normalized()*w/2
                v += [p+q, p-q]
            ob = mesh(name, v, [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(n-1)], LINE, fix=False)
            if sum(pl.normal.z for pl in ob.data.polygons)*(1 if up else -1) < 0: ob.data.flip_normals()

# Planform: (y, x) of the leading and trailing edges and (y, z) of the wing above the belly line. The tip rows continue it round
# the wingtip: (y, leading edge, trailing edge, height above the last wing station)
LEP, TEP, ZW, KINK, TRACKS, TIP, TK = WG["le"], WG["te"], WG["z"], WG["kink"], WG["tracks"], WG.get("tip"), WG["tk"]
edge_ = lambda P: (lambda y: float(np.interp(y, *zip(*P))))
le_, te_, zw_ = edge_(LEP), edge_(TEP), pchip(*zip(*ZW)) if len(ZW) > 2 else edge_(ZW)
Y0, YT = LEP[0][0], LEP[-1][0]
le = lambda y: DX + le_(y) - max(Y0-y, 0)*.6
te = lambda y: DX + te_(y)
chord = lambda y: te(y) - le(y)
wz = lambda y: BOT + (zw_(y) if y > Y0 else ZW[0][1])
cant = lambda y: atan2(wz(min(y+.2, YT))-wz(max(y-.2, 0)), min(y+.2, YT)-max(y-.2, 0))
tcf = lambda y: float(np.interp(y, [Y0, KINK, YT], WG.get("tc", (.140, .116, .104))))
ys = sorted({*np.linspace(Y0*.45, Y0, 3), *np.linspace(Y0, KINK, 12), *np.linspace(KINK, YT, 20), *[p[0] for p in LEP+TEP]})
st = [((le(y), y, wz(y)), chord(y), tcf(y), .012, cant(y)) for y in ys]
if not TIP:                                    # rounded leading corner
    C = WG["c"]; ct = chord(YT)
    st = [q for q in st if q[0][1] < YT-C]
    for y in YT - C*np.linspace(1, 0, 12)**1.6:
        k = .32*ct*max(1-(YT-y)/C, 0)**2.6; j = .12*ct*max(1-(YT-y)/C, 0)**3
        st.append(((le(y)+k, y, wz(y)), chord(y)-k-j, tcf(y), .012, cant(y)))
wing = Surface(st)
def wingtip(s, L):
    if not TIP: return                         # raked or canted tip, blended out of the last wing station
    P = [(YT, le_(YT), te_(YT), 0.)] + list(TIP); d = [0.]
    for a, b in zip(P, P[1:]): d.append(d[-1] + sqrt((b[0]-a[0])**2 + (b[3]-a[3])**2))
    f = [pchip(d, [p[i] for p in P]) for i in range(4)]; w = [st[-1]]
    for q in np.linspace(0, d[-1], 22 if not WEB else 16)[1:]:
        y, a, b, z = (g(q) for g in f); e = .02
        t = atan2(f[3](min(q+e, d[-1]))-f[3](q-e), f[0](min(q+e, d[-1]))-f[0](q-e))
        w.append(((DX+a, y, wz(YT)+z), b-a, tcf(YT)-.02*q/d[-1], .01*(1-q/d[-1]), t))
    T = Surface(w); T.build("Sharklet "+L, s, WHITE)
    if WG.get("fold"): T.line("Flap split "+L, (WG["fold"], .02), (WG["fold"]+.001, .985), s, .05, n=10, faces=(True, True))

# Tailplane: half-span, then x of the (leading, trailing) edge at the centreline and at the tip, height, dihedral
HS, (HA, HB), (HC, HD), HZ, HG = D["ht"] or (1, (0, 1), (0, 1), 0, 0); HA, HB, HC, HD = (LF+q for q in (HA, HB, HC, HD))
hl = lambda y: HA + (HC-HA)*y/HS
ht = lambda y: HB + (HD-HB)*y/HS
hz = lambda y: BOT + HZ + y*np.tan(radians(HG))
RH = min(.6, HS*.09)
hs = [((hl(y), y, hz(y)), ht(y)-hl(y), .095, 0., radians(HG)) for y in np.linspace(0, HS-RH, 12)]
for y in HS - RH*np.linspace(1, 0, 8)[1:]**1.6:
    k = .36*(HD-HC)*max(1-(HS-y)/RH, 0)**2.4
    hs.append(((hl(y)+k, y, hz(y)), ht(y)-hl(y)-k, .09, 0., radians(HG)))
HT = Surface(hs)

JET = "engines" in D
for s, L in ((-1, "L"), (1, "R")):
    wing.build("Wing "+L, s, WING); wingtip(s, L)
    if WG.get("delta"):                        # Concorde and Tu-144: elevons along the whole trailing edge
        d = WG["delta"]; q = [float(k) for k in np.linspace(LEP[0][0]+.3, YT-.6, 14)]; cf = lambda y: 1-d/chord(y)
        for a, b in zip(q, q[1:]): wing.line("Aileron line "+L, (a, cf(a)), (b, cf(b)), s, .034, n=4)
        for y in WG["splits"]: wing.line("Flap split "+L, (y, cf(y)), (y+.001, .985), s, .034, n=6)
        continue
    E = YT - YT*.03; AIL = YT*.70; r0 = max(Y0, RAD)+.02*YT; LW = .034*max(min(SC, 1), .6)
    if JET: wing.line("Slat line "+L, (r0+.03*YT, .10), (E, .16), s, LW)
    wing.line("Flap line in "+L, (r0, .82 if JET else .76), (KINK-.05, .74), s, LW)
    wing.line("Flap line out "+L, (KINK+.05, .74), (AIL-.05, .72), s, LW)
    wing.line("Aileron line "+L, (AIL+.05, .73), (E, .73), s, LW)
    for y in (KINK, AIL, *(((AIL+E)/2,) if SC > .8 else ()), E): wing.line("Flap split "+L, (y, .74), (y+.001, .985), s, LW, n=6)
    if JET:
        m = 5 if SC > .8 else 3; w = (AIL-KINK-.03*YT)/m
        for a, b in [(r0+.1*(KINK-r0), KINK-.12*(KINK-r0))] + [(KINK+.015*YT+w*i, KINK+.015*YT+w*(i+.94)) for i in range(m)]:
            wing.line("Spoiler "+L, (a, .62), (b, .62), s, LW*.8, 8)
    for i, y in enumerate(TRACKS):             # flap-track fairings, reaching out behind the trailing edge
        q = sqrt(chord(y)/chord(TRACKS[0])); ln = 4.3*TK*q; k = TK*(.6+.4*q)
        x0 = te(y) + .95*TK*q - ln; ch = chord(y); zz = wz(y) - .050*ch
        rr = [[(x0+u*ln, s*y + .21*k*sin(pi*u**.8)**.6*cos(t) if 0 < u < 1 else s*y,
                zz + .04*ch*max(u-.35, 0) - .08*TK + (.34*k*sin(pi*u**.8)**.6*sin(t) if 0 < u < 1 else 0))
               for t in np.linspace(0, 2*pi, 20, False)] for u in np.linspace(.0, 1, 22)]
        loft("Flap track fairing "+L, rr, WING, caps=(False, False))
    if not D["ht"]: continue
    HT.build("Tailplane "+L, s, WING)
    HT.line("Elevator line "+L, (HS*.12 if HZ > HIGH else HS*.17, .70), (HS*.93, .68), s, LW)

# Fin: base height, height, (leading, trailing) x at its base and top, dorsal fillet as (height above the base, x), corner radius
FB_, FH, FL, FT, DF, RC = D["fin"]
FZ = BOT + FB_; dorsal = pchip(*zip(*DF))
def fin_base(h): return LF + FL[0] + (FT[0]-FL[0])*h/FH, LF + FL[1] + (FT[1]-FL[1])*h/FH
def fin_sec(z):
    a, b = fin_base(z-FZ); return a, b-a
TW = .14*min(1, max(SC, .55)); top_h = DF[-1][0]
def fin(fy):
    fr = []
    for h in [-(D["finroot"] if "finroot" in D else .8*min(SC, 1)), -.02, *np.linspace(.03, top_h, 14), *np.linspace(top_h, FH-RC, 14)[1:], *(FH - RC*np.linspace(1, 0, 9)[1:]**1.5)]:
        a, b = fin_base(h); ch = b-a; x = a
        if h < top_h: x = min(a, LF + dorsal(max(h, 0)))
        if h > FH-RC: x += RC*max(1-(FH-h)/RC, 0)**2.6
        pts = []
        for q, t in foil(.10 if h < FH-.01 else .05):   # the dorsal is a thin blade that swells into the fin
            X = x + q*(b-x); cf = (X-a)/ch
            thick = abs(foil_z(min(max(cf, 0), 1), .10, 0, True))*ch if cf > 0 else 0
            thin = TW*(1-np.exp(-(X-x)/.35)) if x < a else 0
            lim = max(thick, thin*(1 if cf < .3 else 0)) if x < a else abs(t)*(b-x)
            pts.append((X, fy + np.sign(t)*lim, FZ+h))
        fr.append(pts)
    loft("Fin", fr, WHITE)
    w = .036*max(min(SC, 1), .6)
    for s in (-1, 1):                          # rudder hinge
        v = []
        for t in np.linspace(0, 1, 16):
            z = FZ + FH*(.06 + .89*t); k = .69-.02*t; x, ch = fin_sec(z)
            for g in (1, -1): v.append((x+k*ch+g*w/2, fy + s*(foil_z(k, .10, 0, True)*ch+.006), z))
        ob = mesh("Rudder line", v, [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(15)], LINE, fix=False)
        if ob.data.polygons[3].normal.y*s < 0: ob.data.flip_normals()
for fy in ((-D["twinfin"], D["twinfin"]) if "twinfin" in D else (0,)): fin(fy)
if "bullet" in D:                              # fairing where a T-tail meets the fin
    a, b, z, w, h = D["bullet"]; rr = []
    for u in (1-np.cos(np.linspace(0, pi, 24)))/2:
        g = max(min((u/.22)**.5, 1), .02) if u < .22 else max(1-((u-.22)/.78)**1.8, .02)
        rr.append([(LF+a+(b-a)*u, w*g*sin(t), BOT+z+h*g*cos(t)) for t in np.linspace(0, 2*pi, 24, False)])
    loft("Fin bullet", rr, WHITE)

# ---------------------------------------------------------------- jet engines
NB = 5 if WEB else 9                           # points along a fan blade
def engine(mount, EY, EZ, EX, q, s, L):
    cy = s*EY; r_, END, re, SCARF = q["r"], q["l"], q["re"], q["sc"]; g_ = r_/1.4; r0 = q["ri"]*r_
    OUTER = [(0, r0), (.02*g_, r0+.05*g_), (.08*g_, r0+.095*g_), (.20*g_, r0+.14*g_), (.13*END, .968*r_), (.27*END, .998*r_), (.42*END, r_), (.62*END, .972*r_), (.82*END, .45*r_+.5*re), (END, re)]
    of = pchip(*zip(*OUTER)); IN = r0 - .06*g_; GE = r_/1.25; BLADES = q["blades"]
    def e(name, prof, m, scarf=True, n=72):
        if WEB: n = 48
        rings = []
        for x, r in prof:                      # the intake leans forward at the top
            k = SCARF*max(1 - x/(END*.35), 0) if scarf else 0
            rings.append([(EX + SCARF + x - k*cos(t), cy + r*sin(t), EZ + r*cos(t)) for t in np.linspace(0, 2*pi, n, False)])
        return loft(name+" "+L, rings, m, caps=(False, False))
    F0 = .95*GE                                # fan face
    e("Inlet lip", [(.30*g_, IN-.055*g_), (.14*g_, IN-.045*g_), (.04*g_, IN), (0, r0)] + [(x*g_, of(x*g_)) for x in (.01, .02, .045, .08, .13, .20)], METAL)
    e("Nacelle", [(x, of(x)) for x in np.linspace(.20*g_, END, 40)], WHITE)
    e("Inlet duct", [(.30*g_, IN-.055*g_), (.6*GE, IN-.03*g_), (F0, IN)], LINER)
    for x in (END*.25, END*.58): e("Cowl line", [(x-.016*g_, of(x)+.005), (x+.016*g_, of(x)+.005)], LINE)
    if q["core"]:
        cl, c0, c1 = q["core"]; pl = q["plug"]
        e("Bypass nozzle", [(END, re), (END, re-.03*g_), (END*.8, re+.02*g_), (END*.66, re)], DARK)
        e("Core cowl", [(END*.68, c0), (END*.97, c0), (END+.35*cl, .86*c0+.14*c1), (END+.99*cl, c1), (END+cl, c1-.03*g_), (END+.72*cl, c1-.05*g_)], METAL)
        e("Exhaust plug", [(END+.66*cl, c1*.74), (END+cl, c1*.68), (END+cl+pl*.55, c1*.32), (END+cl+pl, .001)], DARK)
        e("Core back", [(END+.72*cl, c1-.05*g_), (END+.72*cl, c1*.5)], TYRE)
        e("Core back", [(END*.72, re+.01), (END*.72, c0-.05)], TYRE)
    else:                                      # long cowl: core and bypass flows mix inside a single nozzle
        e("Bypass nozzle", [(END, re), (END, re-.03*g_), (END-.65*g_, re-.02*g_), (END-1.0*g_, re-.02*g_), (END-1.0*g_, .02)], DARK)
        e("Exhaust plug", [(END-1.0*g_, re*.42), (END-.55*g_, re*.34), (END-.15*g_, .001)], DARK)
    if D.get("chevrons"):                      # sawtooth trailing edge of the fan nozzle
        n = 18; v, f = [], []
        for i in range(n):
            for a, dx in ((0, 0), (1, 0), (.5, .17*r_)):
                t = 2*pi*(i+a)/n; r = re - dx*.12; v.append((EX+SCARF+END-.01+dx, cy+r*sin(t), EZ+r*cos(t)))
            f.append((3*i, 3*i+1, 3*i+2))
        mesh("Nacelle chevrons "+L, v, f, WHITE, fix=False).modifiers.new("T", "SOLIDIFY").thickness = .03
    e("Fan back", [(F0, IN), (F0+.35*g_, IN), (F0+.35*g_, .02)], TYRE)
    e("Spinner", [(x*GE, r*GE) for x, r in ((.45, .001), (.47, .05), (.60, .15), (.80, .25), (.98, .31))], FAN)
    v, f = [], []
    for b in range(BLADES):
        t0 = 2*pi*b/BLADES; base = len(v)
        for i, r in enumerate(np.linspace(.28*GE, IN-.015*g_, NB)):
            u = i/(NB-1); tw = radians(25+38*u); half = (.15+.055*sin(pi*u))*q["cw"]
            for g in (-1, 1):
                t = t0 + .22*sin(u*2.2) + g*half*sin(tw)/r*.9
                v.append((EX+SCARF+F0+.05*g_+g*min(half*cos(tw), .24*g_), cy+r*sin(t), EZ+r*cos(t)))
        f += [(base+2*i, base+2*i+1, base+2*i+3, base+2*i+2) for i in range(NB-1)]
    mesh("Fan "+L, v, f, FAN, fix=False).modifiers.new("Thickness", "SOLIDIFY").thickness = .024*g_
    X0 = EX+SCARF
    if mount == "fin":                         # DC-10 and MD-11: the middle engine stands on a pillar over the tail
        z0, z1 = fus(X0+.45*END, 0).z - .5, EZ - .7*r_; rr = []
        for k in np.linspace(0, 1, 5):
            z = z0+(z1-z0)*k; a, b = X0+END*(.22-.10*k), X0+END*(1.02+.02*k)
            rr.append([(a+u*(b-a), t*(b-a)*.9, z) for u, t in foil(.13)])
        loft("Pylon "+L, rr, WHITE); return
    if mount == "aft":                         # stub wing from the cowl into the rear fuselage
        a, b = X0+.20*END, X0+END*(.99 if not q["core"] else 1.25); y1 = EY-.80*of(.5*END); rr = []
        for k in np.linspace(0, 1, 6):
            y = y1*(1-k) + .42*sec(X0+.5*END)[3]*k; c = b-a-.10*(b-a)*(1-k)
            rr.append([(b-c+u*c, s*y, EZ - .10*k*r_ + t*c) for u, t in foil(.105)])
        loft("Pylon "+L, rr, WHITE); return
    # Pylon: a slim body from the cowl crown to beneath the wing
    xl, ch, W_ = le(EY), chord(EY), wz(EY); hw = .24*GE**.5*min(1, .55+.45*g_); m_ = min(g_, 1)
    low = W_ - .052*ch                         # lower surface of the wing
    Tz = lambda x: EZ + of(min(max(x-X0, .2*g_), END))
    core = EZ + (q["core"][1]*.8 if q["core"] else re*.6); xe = X0+END
    P = [(X0+END*.20, -.12*m_, .0, .10), (X0+END*.34, -.25*m_, .13*m_, .7)]
    P = [(x, Tz(x)+a, Tz(x)+b, hw*k) for x, a, b, k in P]
    zf = max(Tz(xl)+.12*m_, W_-.02)            # top of the pylon where it meets the leading edge
    if xl > P[-1][0] + .3*m_:
        xm = (P[-1][0]+xl)/2
        P.append((xm, Tz(xm)-.4*m_, max((P[-1][2]+zf)/2, Tz(xm)+.16*m_), hw))
        P.append((xl+.02*ch, min(Tz(xl)-.4*m_, low-.1*m_), max(zf, W_), hw))
    xk = max(xe, xl+.10*ch, P[-1][0]+.3)
    P.append((xk, core, W_, hw))
    P.append(((xk+xl+.72*ch)/2 if xl+.72*ch > xk+.8 else xk+.5, (core+low)/2 - .05, low+.08*ch*.5, hw*.8))
    P.append((max(xl+.72*ch, P[-1][0]+.5), low-.02, low+.04*ch*.5, .03))
    x_, a_, b_, h_ = zip(*P); fa, fb, fh = pchip(x_, a_), pchip(x_, b_), pchip(x_, h_)
    pr = [[(x, cy+fh(x)*super_xy(t, 4)[0], (fa(x)+fb(x))/2+(fb(x)-fa(x))/2*super_xy(t, 4)[1]) for t in np.linspace(0, 2*pi, 28, False)]
          for x in np.linspace(x_[0], x_[-1], 26)]
    loft("Pylon "+L, pr, WHITE)
    a = radians(-48)*s                         # nacelle strake on the inner side
    vs = [(X0+x, cy+r*sin(a), EZ+r*cos(a)) for x, r in ((.22*END, of(.22*END)-.02), (.42*END, of(.42*END)-.02), (.42*END, of(.42*END)+.2*r_), (.36*END, of(.36*END)+.18*r_))]
    mesh("Strake "+L, vs, [(0, 1, 2, 3)], WHITE, fix=False).modifiers.new("T", "SOLIDIFY").thickness = .025
ENG = [(m, y, BOT+z, (DX if m == "wing" else LF)+x, q) for m, y, z, x, q in D.get("engines", ())]
for i, q in enumerate(ENG):
    for s, L in ((-1, "L"), (1, "R")): engine(*q, s, L+str(i+1))
if "finjet" in D:
    y, z, x, q = D["finjet"]; engine("fin", 0, BOT+z, LF+x, q, 1, "C1")

if "sduct" in D:                               # the middle engine breathes through an intake at the foot of the fin: x, z, radius, length
    x, z, r, ln = (*D["sduct"], 8.)[:4]; x += LF; z += BOT; T = np.linspace(0, 2*pi, 48, False); m = r/.76; n = ln/8
    crown = lambda X: fus(min(X, LF), 0).z - .12*min(m, 1)
    def ring(X, k, hw=1., foot=0.):            # foot 0..1 stretches the lower half down into the fuselage
        q = k*r + foot*max(z - crown(X) - k*r, 0)
        return [(X-.10*m*cos(t), k*r*hw*sin(t), z + (k*r if cos(t) > 0 else q)*cos(t)) for t in T]
    loft("Duct lip", [ring(x+.22*m, .86), ring(x+.05*m, .89), ring(x, .93), ring(x+.03*m, .97), ring(x+.14*m, 1.0)], METAL, caps=(False, False))
    f0 = D.get("ductfoot", 0)                  # 1 when the intake sits right on the fuselage
    loft("Duct body", [ring(x+.14*m, 1.0), ring(x+.07*ln, 1.02, 1.0, f0*.5), ring(x+.175*ln, 1.04, 1.0, max(.7, f0)), ring(x+.3*ln, 1.03, .94, 1), ring(x+.525*ln, .99, .72, 1), ring(x+.75*ln, .95, .44, 1), ring(x+ln, .88, .16, 1)], WHITE, caps=(False, True))
    loft("Duct throat", [ring(x+.22*m, .86), ring(x+1.4*m, .82)], LINER, caps=(False, False))
    loft("Duct back", [ring(x+1.4*m, .83), ring(x+1.45*m, .01)], TYRE, caps=(False, False))

# Streamlined bodies in pairs: undercarriage pods, gear bulges on the fuselage, tip tanks. y, z, x from and to, half-width,
# half-height, then where along the length the nose ends and the tail begins, and how square the section is
for y, z, x0, x1, hw, hh, a, b, p in D.get("bodies", ()):
    for s, L in ((-1, "L"), (1, "R")):
        rr = []
        for u in (1-np.cos(np.linspace(0, pi, 30)))/2:
            g = max(1-((a-u)/a)**2, 0)**.5 if u < a else 1 if u < b else max(1-((u-b)/(1-b))**1.9, 0)**.8
            g = max(g, .015); rr.append([(DX+x0+u*(x1-x0), s*y + hw*g*super_xy(t, p)[0], BOT+z + hh*g*super_xy(t, p)[1]) for t in np.linspace(0, 2*pi, 36, False)])
        loft("Pod "+L, rr, WHITE)

# Small extra fins and plates, mirrored: a polygon of (x from the tail, y, z) and its thickness
for pts, th in D.get("plates", ()):
    for s, L in ((-1, "L"), (1, "R")):
        mesh("Pod "+L, [(LF+x, s*y, BOT+z) for x, y, z in pts], [tuple(range(len(pts)))], WHITE, smooth=False, fix=False).modifiers.new("T", "SOLIDIFY").thickness = th

# Supersonic airliners: two engines side by side in a box under each wing. y, half-width, x from and to, z of the bottom, nozzle radius
if "boxes" in D:
    y, hw, x0, x1, z0, nr = D["boxes"]
    for s, L in ((-1, "L1"), (1, "R1")):
        top_ = lambda x: wz(y) + .004*chord(y) if x < te(y)-.3 else BOT+z0+2.15*nr
        rr = []
        for x, k in ((x0, .0), (x0+.02, .0), (x0+(x1-x0)*.30, -.10), (x0+(x1-x0)*.7, -.06), (x1, .12)):
            zb_, zt_ = BOT+z0-k, top_(x); zt_ -= .1 if x < x0+.03 else 0
            rr.append([(x + (.9*(zt_-z)/max(zt_-zb_, .1)*-1 + .9 if x < x0+.03 else 0), s*y+yy, z) for yy, z in ((-hw, zb_), (-hw, zt_), (hw, zt_), (hw, zb_))])
        loft("Nacelle "+L, rr, WHITE, smooth=False)
        for d in (-1, 1):
            c = s*y + d*hw*.5; z = (BOT+z0+top_(x0))/2; h = (top_(x0)-BOT-z0)/2
            mesh("Intake "+L, [(x0-.02+(.9 if k < 0 else 0), c+j*hw*.42, z+k*h*.80-.04) for j, k in ((-1, -1), (1, -1), (1, 1), (-1, 1))], [(0, 1, 2, 3)], TYRE, fix=False)
            zc = BOT+z0+nr*1.05; ring = lambda x, r: [(x, c+r*cos(t), zc+r*sin(t)) for t in np.linspace(0, 2*pi, 36, False)]
            loft("Exhaust "+L, [ring(x1-.6, nr*1.03), ring(x1+.55, nr*.97), ring(x1+.55, nr*.88), ring(x1-.3, nr*.7)], DARK, caps=(False, False))
            loft("Core back "+L, [ring(x1+.03, nr*.92), ring(x1+.04, .02)], TYRE, caps=(False, False))

# ---------------------------------------------------------------- turboprops
def nacelle(EY, XP, R, blades, xtip, body, s, L):
    cy = s*EY; X_ = [b[0] for b in body]; f = [pchip(X_, [b[i] for b in body]) for i in (1, 2, 3)]
    xx = np.concatenate([np.linspace(X_[0], X_[-1], 34)])
    loft("Nacelle "+L, [[(DX+x, cy+f[1](x)*super_xy(t, 2.5)[0], BOT+f[0](x)+f[2](x)*super_xy(t, 2.5)[1]) for t in np.linspace(0, 2*pi, 40, False)] for x in xx], WHITE)
    prop(DX+XP, cy, BOT + body[0][1] + .15*body[0][3], R, blades, DX+xtip, DX+body[0][0], min(body[0][2], body[0][3])*.86, L)
    k = body[1]                                # chin intake under the spinner, and the exhaust pipe on the outside
    zb = f[0](X_[0]+.06)-f[2](X_[0]+.06)
    loft("Intake "+L, [[(DX+X_[0]-.05+d, cy+w*k[2]*cos(t), BOT+zb-.02+h*k[3]*sin(t)-.10*k[3]) for t in np.linspace(0, 2*pi, 20, False)] for d, w, h in ((.45, .5, .20), (0, .52, .24), (0, .42, .17), (.10, .40, .15))], TYRE, caps=(False, True))
    xm = X_[0] + .34*(X_[-1]-X_[0]); w = f[1](xm); hh = f[2](xm)
    tube("Exhaust "+L, (DX+xm-.2, cy+s*w*.80, BOT+f[0](xm)+hh*.30), (DX+xm+.38, cy+s*(w+.10*k[2]/.4), BOT+f[0](xm)+hh*.36), .11*k[2]/.4, DARK)
def prop(XP, cy, zc, R, blades, xtip, xback, rs, L):
    ln = xback-xtip
    loft("Spinner "+L, [[(xtip+u*ln, cy+max(rs*sqrt(u)*(1.25-.25*u), .002)*sin(t), zc+max(rs*sqrt(u)*(1.25-.25*u), .002)*cos(t)) for t in np.linspace(0, 2*pi, 28, False)] for u in np.linspace(0, 1, 12)**1.6], WHITE)
    c0 = R*(.155 if blades < 5 else .135)
    for b in range(blades):                    # each blade is a thin twisted aerofoil
        a = 2*pi*b/blades + .35; rad = Vector((0, sin(a), cos(a))); tan_ = Vector((0, cos(a), -sin(a))); rr = []
        for u in np.linspace(0, 1, 6 if WEB else 12):
            r = rs*.8 + (R-rs*.8)*u; ch = c0*(.55 + .55*sin(pi*min(u*.95+.1, 1))**.8)*(1 if u < .97 else .7); pit = radians(68-46*u)
            fwd = Vector((-sin(pit), 0, 0)) + tan_*cos(pit); nrm = Vector((cos(pit), 0, 0)) + tan_*sin(pit)
            o = Vector((XP, cy, zc)) + rad*r
            rr.append([o + fwd*(.5-q)*ch + nrm*t*ch for q, t in foil(.16-.10*u, 0, 7)])
        loft("Propeller "+L, rr, FAN)
for i, q in enumerate(D.get("nacelles", ())):
    for s, L in ((-1, "L"), (1, "R")): nacelle(*q, s, L+str(i+1))
if "midnac" in D: nacelle(0, *D["midnac"], 1, "C1")     # Trislander: the third engine sits in the fin
if "noseprop" in D:                            # single-engined types: x, z, radius, blades, spinner tip x, spinner back x, spinner radius
    x, z, R, n, a, b, r = D["noseprop"]; prop(x, 0, BOT+z, R, n, a, b, r, "C1")

# ---------------------------------------------------------------- landing gear
def wheel(x, y, r, w):
    prof = [(-w/2, r*.55), (-w/2, r*.86), (-w*.36, r*.97), (-w*.15, r), (w*.15, r), (w*.36, r*.97), (w/2, r*.86), (w/2, r*.55)]
    ring = lambda k, q: [(x+q*cos(t), y+k, r+q*sin(t)) for t in np.linspace(0, 2*pi, 28 if WEB else 40, False)]
    loft("Tyre", [ring(k, q) for k, q in prof], TYRE, caps=(False, False))
    loft("Wheel hub", [ring(k, q) for k, q in ((-w*.42, r*.12), (-w*.36, r*.3), (-w*.4, r*.57), (w*.4, r*.57), (w*.36, r*.3), (w*.42, r*.12))], METAL)
def plate(name, pts, th, m=WHITE):
    mesh(name, pts, [tuple(range(len(pts)))], m, smooth=False, fix=False).modifiers.new("T", "SOLIDIFY").thickness = th
def bogie(x, y, r, w, pair, axles, gap, ztop, lean=0., stay=None):
    """Bogie with pairs of wheels at y +- pair/2 on each axle, and its leg."""
    xa = [x + gap*(i-(axles-1)/2) for i in range(axles)]; k = r/.69
    for a in xa:
        for d in ((-pair/2, pair/2) if pair else (0,)): wheel(a, y+d, r, w)
        tube("Main axle", (a, y-pair/2-w*.2, r), (a, y+pair/2+w*.2, r), .10*k, STRUT)
    if axles > 1: tube("Main beam", (xa[0], y, r), (xa[-1], y, r), .15*k, STRUT)
    zm = r + (ztop-r)*.45
    tube("Main oleo", (x, y, r), (x-.03, y, zm+.1*k), .13*k, METAL)
    tube("Main strut", (x-.03, y, zm), (x-.12*k, y+lean, ztop), .20*k, STRUT)
    if stay: tube("Main side stay", (x-.03, y, zm+.15*k), (x-.1, stay, ztop-.1*k), .085*k, STRUT)
NX, NR, NW, NP = D["ngear"]; zb = bot(sqrt(NX)); k = NR/.53
for d in ((-NP/2, NP/2) if NP else (0,)): wheel(NX, d, NR, NW)
if NP:
    tube("Nose axle", (NX, -NP/2, NR), (NX, NP/2, NR), .07*k, STRUT)
    zm = NR + (zb-NR)*.55
    tube("Nose oleo", (NX, 0, NR), (NX-.04, 0, zm+.05), .09*k, METAL)
    tube("Nose strut", (NX-.04, 0, zm), (NX-.10, 0, zb+.3*k), .14*k, STRUT)
    tube("Nose drag brace", (NX-.07, 0, zm+.1*k), (NX-1.2*k, 0, zb+.25*k), .06*k, STRUT)
    dh = min(.62*k, (zb-NR)*.75)
    for s in (-1, 1):
        o = max(.42*k, NP/2+.02)
        plate("Nose gear door", [(NX-1.0*k, s*o, zb+.22*k), (NX+.45*k, s*o, zb+.16*k), (NX+.40*k, s*(o+.05), zb-dh), (NX-.95*k, s*(o+.05), zb-dh*.85)], .035*min(1, k))
else:                                          # Twin Otter: a fork on a fixed leg
    for d in (-1, 1): tube("Nose axle", (NX, d*.15, NR), (NX-.05, d*.13, NR*2+.08), .035, STRUT)
    tube("Nose oleo", (NX-.05, -.15, NR*2+.08), (NX-.05, .15, NR*2+.08), .04, STRUT); tube("Nose strut", (NX-.05, 0, NR*2+.05), (NX-.08, 0, zb+.25), .07, STRUT)
for s in (-1, 1):
    for m in D["mgear"]:
        x, y, r, w, pair, axles, gap = m[:7]; x += DX; k = r/.69
        if y == 0 and s < 0: continue          # a single middle leg
        if D.get("fixed"):                     # fixed gear on faired legs, with fat tyres
            wheel(x, s*y, r, w); hz_ = BOT + m[7]
            tube("Main axle", (x, s*(y-.24), r), (x, s*(y+.14), r), .05, STRUT)
            loft("Main leg", [[(x+(u-.35)*c, s*Y, z+t*c) for u, t in foil(.16)] for Y, z, c in ((D["fixed"][0]-.1, hz_+.10, 1.05), (D["fixed"][0]+.35, hz_-.12, .80), (y-.17, r+.02, .42))], WHITE)
            continue
        body = y < RAD*.8 and axles > 1 and len(m) < 8        # gear under the belly, as on the 747
        zt = BOT + m[7] if len(m) > 7 else BOT+.25 if body else wz(y) - .05*chord(y) + .15*k
        bogie(x, s*y, r, w, pair, axles, gap, zt, stay=None if body or len(m) > 7 else s*(y*.55))
        if body:
            for d in (-1, 1): plate("Main gear door", [(x-1.2, s*y+d*1.0, BOT-.3), (x+1.2, s*y+d*1.0, BOT-.3), (x+1.1, s*y+d*1.05, BOT-.95), (x-1.1, s*y+d*1.05, BOT-.95)], .04)
        elif len(m) > 7 and ("nacelles" not in D or D.get("nodoors")): pass      # the leg folds into a pod or bulge
        elif len(m) > 7:                       # doors on both sides of the bay under the engine
            q = min(D["nacelles"], key=lambda q: abs(q[0]-y))[5][3]; zl = BOT + q[1] - q[3]*.90
            for d in (-1, 1): plate("Main gear door", [(x-.75*k*1.6, s*y+d*.36, zl), (x+.2, s*y+d*.36, zl), (x+.15, s*y+d*.44, zl-.42), (x-.7*k*1.6, s*y+d*.44, zl-.42)], .03)
        else:
            dl = min(1.5*k, (zt-r)*.72); o = .36*k
            plate("Main gear door", [(x-.50*k, s*(y+o), zt+.02), (x+.55*k, s*(y+o), zt), (x+.45*k, s*(y+o-.05), zt-dl), (x-.40*k, s*(y+o-.05), zt-dl)], .045*min(1, k*1.2))
    for a, b in D.get("struts", ()):           # braces from the undercarriage stub to the wing
        a, b = Vector((DX+a[0], s*a[1], BOT+a[2])), Vector((DX+b[0], s*b[1], BOT+b[2]))
        up = abs(b.z-a.z) > abs(b.y-a.y)
        loft("Wing strut "+("R" if s > 0 else "L"), [[p + Vector(((u-.4)*.30, t*.30*up, t*.30*(not up))) for u, t in foil(.30)] for p in (a, b)], WHITE)
# Antennas
def blade(x, up, h=.30, y=0):
    z = fus(x, 0 if up else pi).z; k = 1 if up else -1; q = max(min(SC, 1), .62)
    plate("Antenna", [(x, y, z-.05*k), (x+.40*q, y, z-.05*k), (x+.44*q, y, z+h*k*q), (x+.24*q, y, z+h*k*q)], .035*q)
blade(max(.145*LF, WS[0][1]+.5), True); blade(LF*(.40 if not HIGHWING else .62), True); blade(.16*LF, False, .28); blade(CONE-.5, False, .26)
if "hump" in D or HIGH > 5.9 and not LOBE:     # satellite antenna hump
    x0 = DX + D["hump"][0] if "hump" in D else LF*.52; rr = []
    for u in np.linspace(0, 1, 16):
        g = max(1-abs(2*u-1)**3, 0)**.6
        rr.append([(x0+3.0*u, .58*(.1+.9*g)*super_xy(t, 2.4)[0], fus(x0+1.5, 0).z - .06 + .22*g*super_xy(t, 2.4)[1]) for t in np.linspace(0, 2*pi, 24, False)])
    loft("Antenna hump", rr, WHITE)

# ---------------------------------------------------------------- checks
bpy.context.view_layer.update()
co = np.array([ob.matrix_world @ v.co for ob in root.children for v in ob.data.vertices])
print("DIM length %.2f span %.2f height %.2f ground %.3f" % (np.ptp(co[:, 0]), np.ptp(co[:, 1]), co[:, 2].max(), co[:, 2].min()))
print("TRIS", sum(len(p.vertices)-2 for ob in root.children for p in ob.data.polygons), "OBJ", len(root.children))

# ---------------------------------------------------------------- join by part so the file stays tidy
def join(name, keys):
    obs = [o for o in root.children if any(o.name.startswith(k) for k in keys)]
    if not obs: return
    bpy.ops.object.select_all(action="DESELECT")
    for o in obs: o.select_set(True)
    bpy.context.view_layer.objects.active = obs[0]
    bpy.ops.object.convert(target="MESH"); bpy.ops.object.join()
    bpy.context.view_layer.objects.active.name = name
join("Landing gear", ["Tyre", "Wheel hub", "Nose axle", "Nose oleo", "Nose strut", "Nose drag", "Nose gear", "Main "])
for s in [a+str(i+1) for i in range(4) for a in "LRC"]:
    join("Engine "+s, [k+" "+s for k in ("Inlet lip", "Nacelle", "Nacelle chevrons", "Inlet duct", "Bypass nozzle", "Cowl line", "Core cowl", "Exhaust plug", "Core back", "Fan back", "Spinner", "Fan", "Pylon", "Strake", "Propeller", "Intake", "Exhaust")])
for s in "LR":
    join("Wing assembly "+s, [k+" "+s for k in ("Wing", "Sharklet", "Slat line", "Flap line in", "Flap line out", "Aileron line", "Flap split", "Spoiler", "Flap track fairing", "Wing strut", "Pod")])
    if D["ht"]: join("Tailplane assembly "+s, ["Tailplane "+s, "Elevator line "+s])
join("Fin assembly", ["Fin", "Rudder line", "Duct"])
join("Fuselage assembly", ["Fuselage", "APU", "Windscreen", "Cockpit", "Side window", "Window", "Door", "Overwing", "Cargo", "Belly", "Antenna", "Radome"])

if FINAL and (not SHOTS or "none" in SHOTS):
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, VARIANT + ".glb"), use_selection=True, export_apply=True)

if WEB:
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, VARIANT + ".glb"), use_selection=True, export_apply=True,
                              export_draco_mesh_compression_enable=True, export_draco_mesh_compression_level=7,
                              export_draco_position_quantization=15, export_draco_normal_quantization=10,
                              export_texcoords=False)
    sys.stdout.flush(); os._exit(0)

# ---------------------------------------------------------------- lighting and cameras
def sun(rot, e, ang=20):
    d = bpy.data.lights.new("Sun", "SUN"); d.energy = e; d.angle = radians(ang)
    o = bpy.data.objects.new("Sun", d); o.rotation_euler = [radians(a) for a in rot]; scene.collection.objects.link(o)
sun((42, 0, -22), 1.75, 12); sun((70, 0, 35), .35, 40)
wd = bpy.data.worlds.new("World"); scene.world = wd; wd.use_nodes = True
nt = wd.node_tree; bg = nt.nodes["Background"]; bg.inputs[1].default_value = .62
tc, sp, mr, rp = (nt.nodes.new("ShaderNode"+k) for k in ("TexCoord", "SeparateXYZ", "MapRange", "ValToRGB"))
mr.inputs[1].default_value = -1
nt.links.new(tc.outputs["Generated"], sp.inputs[0]); nt.links.new(sp.outputs[2], mr.inputs[0])
nt.links.new(mr.outputs[0], rp.inputs[0]); nt.links.new(rp.outputs[0], bg.inputs[0])
e = rp.color_ramp.elements                     # dark below, bright above: gives the belly its shading
e[0].position, e[0].color = .30, (.10, .105, .115, 1)
e[1].position, e[1].color = .62, (.86, .90, .96, 1)
# Studio floor, for the perspective shots only
fm = mat("Studio floor", (.50, .54, .59), .7)
floor = mesh("Studio floor", [(-600, -600, 0), (600, -600, 0), (600, 600, 0), (-600, 600, 0)], [(0, 1, 2, 3)], fm)
floor.parent = None; floor.is_shadow_catcher = True
scene.render.engine = "CYCLES"; scene.cycles.samples = 64 if FINAL else 12
scene.cycles.use_denoising = True
if os.environ.get("GPU"):                      # GPU=1 renders on Metal
    pr = bpy.context.preferences.addons["cycles"].preferences
    pr.compute_device_type = "METAL"; pr.get_devices()
    for d in pr.devices: d.use = d.type == "METAL"
    scene.cycles.device = "GPU"
scene.render.film_transparent = True
scene.view_settings.view_transform = "Standard"

def cam(name, loc, target, ortho=None, lens=70):
    d = bpy.data.cameras.new(name); o = bpy.data.objects.new(name, d); scene.collection.objects.link(o)
    o.location = loc; o.rotation_euler = (Vector(target)-Vector(loc)).to_track_quat("-Z", "Y").to_euler()
    d.clip_end = 500; d.lens = lens
    if ortho: d.type = "ORTHO"; d.ortho_scale = ortho
    return o
def shot(c, file, w, h, pct=100):
    if SHOTS and file[len(VARIANT)+1:-4] not in SHOTS: return
    floor.hide_render = c.data.type == "ORTHO"
    scene.view_settings.exposure = 0 if floor.hide_render else -.3
    scene.camera = c; r = scene.render; r.resolution_x, r.resolution_y, r.resolution_percentage = w, h, pct
    r.filepath = os.path.join(OUT, file); bpy.ops.render.render(write_still=True)
# Same framing as the game's 500x200 previews: nose left, wheels near the bottom edge
SPAN = np.ptp(co[:, 1]); SIZE = np.ptp(co[:, 0]); HT_ = co[:, 2].max(); SZ = HT_*.489; q = max(SIZE, SPAN*.95)/37.57; XM = (co[:, 0].max()+co[:, 0].min())/2
side_cam = cam("Side", (XM, -150, SZ), (XM, 0, SZ), max(SIZE*1.012, HT_*2.62))
hero = cam("Hero", (-29*q, -35*q, 9.5*q), (17.6*q, -2.2*q, 4.2*q), None, 50)
rear = cam("Rear", (66*q, -36*q, 17*q), (20*q, 0, 4.4*q), None, 52)
face = cam("Front", (-90, 0, HT_*.55), (0, 0, HT_*.55), SPAN*1.1)
plan = cam("Plan", (XM, .001, 150), (XM, 0, 0), max(SIZE, SPAN)*1.05)
h = HIGH/5.64
nose = cam("Nose", (-13.5*h, -19.5*h, CROWN+.4*h), (6.3*h, -1.2*h, BOT+2.8*h), None, 50)
nose_side = cam("Nose side", (9.5*h, -60, BOT+HIGH/2), (9.5*h, 0, BOT+HIGH/2), 21*h)
nose_front = cam("Nose front", (-40, 0, BOT+HIGH/2), (0, 0, BOT+HIGH/2), HIGH*1.5)
if ENG: _, EY, EZ, EX, k = ENG[0]; k = k["r"]/1.4
elif "nacelles" in D: EY, EX = D["nacelles"][0][0], DX+D["nacelles"][0][4]; EZ = BOT+2; k = 1
elif "boxes" in D: EY, _, EX, _, EZ, _ = D["boxes"]; EZ += BOT; k = 1.6
else: EY, EX, EZ, k = 0, -.6, BOT+1, 1
eng = cam("Engine", (EX-9*k, -EY-9*k, EZ+1.8*k), (EX+2.6*k, -EY, EZ+.2*k), None, 50)
yt = SPAN/2
tip = cam("Wingtip", (te(YT)-6*h, -yt-15*h, wz(YT)+3*h), (te(YT)-1*h, -yt+1*h, wz(YT)+.4*h), None, 55)
g = D["mgear"][0]; gear_ = cam("Gear", (DX+g[0]+17*h, -13*h, 2.4*h), (DX+g[0]+.5, -.5, 2.6*h), None, 50)
scene.camera = hero
if FINAL:
    if not SHOTS or "none" in SHOTS: bpy.ops.wm.save_as_mainfile(filepath=os.path.join(OUT, VARIANT + ".blend"))
    shot(side_cam, VARIANT+"-preview.png", 500, 200)
    shot(side_cam, VARIANT+"-side-large.png", 2000, 800)
    shot(hero, VARIANT+"-hero.png", 1920, 1080)
    shot(rear, VARIANT+"-rear.png", 1920, 1080)
else:
    shot(side_cam, VARIANT+"-side.png", 1500, 600)
    shot(hero, VARIANT+"-hero.png", 1280, 720); shot(rear, VARIANT+"-rear.png", 1280, 720)
    shot(face, VARIANT+"-front.png", 1000, 400); shot(plan, VARIANT+"-plan.png", 1000, 1000); shot(nose, VARIANT+"-nose.png", 720, 500)
    shot(nose_side, VARIANT+"-noseside.png", 1200, 500); shot(nose_front, VARIANT+"-nosefront.png", 600, 500)
    shot(eng, VARIANT+"-engine.png", 720, 500); shot(tip, VARIANT+"-tip.png", 720, 500); shot(gear_, VARIANT+"-gear.png", 720, 500)
sys.stdout.flush(); os._exit(0)                # Blender can hang for minutes while closing down Metal
