"""Parametric Airbus A318, A319, A320 and A321, ceo and neo. Units are metres; x runs nose -> tail, z=0 is the ground.
Run: blender -b --factory-startup -P build_a320_family.py -- <variant> [outdir] [draft|final|web] [shot,shot,...]
Variants: a318 a319 a320 a321 a319neo a320neo a321neo a321neoxlr (the A321neoLR looks the same as the A321neo)
"web" writes only airbus-<variant>.glb: fewer segments and Draco compression, for the game.
"""
import bpy, sys, os
import numpy as np
from math import sin, cos, radians, pi, sqrt
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
VARIANT = argv.pop(0)
SIZE, NEO = VARIANT[:4], "neo" in VARIANT
# The A320 is the base. The others add or remove fuselage frames ahead of and behind the wing.
FWD, AFT = {"a318": (-2.39, -3.74), "a319": (-1.60, -2.13), "a320": (0, 0), "a321": (4.27, 2.67)}[SIZE]
TOT = FWD + AFT
FIN = 12.56 if SIZE == "a318" else 11.76        # the A318 has a taller fin to make up for its short tail arm
FAIRING = 1.75 if VARIANT.endswith("xlr") else 0 # the XLR's belly fairing runs on beneath the rear centre tank
PITCH = .5334                                  # one cabin window per fuselage frame
run = lambda x, n: [x + k*PITCH for k in range(n)]
A, Z = 6.15, 27.70 + TOT                       # first and last cabin window
# Cabin windows, overwing exits, and the A321's extra doors by the wing
if SIZE == "a318":   EXITS, MID, CABIN = [12.93], [], run(A, 11) + [12.06] + run(13.58, 16)
elif SIZE == "a319": EXITS, MID, CABIN = [13.72], [], run(A, 12) + [12.85] + run(14.37, 19)
elif SIZE == "a320": EXITS, MID, CABIN = [14.45, 15.32], [], run(A, 15) + run(15.97, 23)
elif NEO:            EXITS, MID, CABIN = [18.72, 19.59], [26.46], run(A, 23) + run(20.24, 10) + run(Z-13*PITCH, 14)
else:                EXITS, MID, CABIN = [], [13.60, 24.33], run(A, 13) + run(14.55, 17) + run(Z-17*PITCH, 18)
OUT = os.path.abspath(argv[0] if argv else os.path.dirname(__file__))
FINAL = len(argv) > 1 and argv[1] == "final"
WEB = len(argv) > 1 and argv[1] == "web"
SHOTS = argv[2].split(",") if len(argv) > 2 else None   # e.g. "side,hero"; "none" only builds

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
root = bpy.data.objects.new("A" + VARIANT[1:], None)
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
PANE  = mat("Cockpit glass", (.018, .025, .032) if NEO else (.012, .016, .022), .08, 0, 1)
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

def revolve(name, prof, cx, cy, cz, material, n=72, **k):
    if WEB: n = 48
    rings = [[(cx+x, cy + r*sin(t), cz + r*cos(t)) for t in np.linspace(0, 2*pi, n, False)] for x, r in prof]
    return loft(name, rings, material, caps=(False, False), **k)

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
#        x     top   bottom half-width
FUS = [(0,    3.36, 3.36, 0),
       (.08,  3.60, 3.09, .31), (.29, 3.80, 2.80, .60), (.55, 3.95, 2.59, .84),
       (.80,  4.06, 2.47, 1.00), (1.15, 4.20, 2.34, 1.18), (1.42, 4.335, 2.26, 1.29),
       (1.65, 4.53, 2.20, 1.38), (1.95, 4.83, 2.13, 1.48), (2.3, 5.09, 2.06, 1.58),
       (2.9,  5.42, 1.96, 1.71), (3.6, 5.65, 1.88, 1.82), (4.4, 5.79, 1.82, 1.91),
       (5.4,  5.86, 1.77, 1.96), (6.6, 5.88, 1.74, 1.975), (24.5+TOT, 5.88, 1.74, 1.975),
       (26+TOT,   5.88, 1.79, 1.965), (28+TOT, 5.88, 2.05, 1.89), (30+TOT, 5.87, 2.48, 1.69),
       (32+TOT,   5.82, 3.03, 1.36), (34+TOT, 5.69, 3.65, .95), (35.8+TOT, 5.48, 4.22, .56),
       (37.0+TOT, 5.24, 4.62, .27)]
sx = [sqrt(r[0]) for r in FUS]
top, bot, wid = (pchip(sx, [r[i] for r in FUS]) for i in (1, 2, 3))
def sec(x):
    s = sqrt(max(x, 0)); t, b = top(s), bot(s)
    return (t+b)/2, (t-b)/2, wid(s)
def fus(x, th, off=0.):
    """Point on the skin; th is measured from the crown, positive to +y."""
    c, h, w = sec(x)
    p = Vector((x, w*sin(th), c + h*cos(th)))
    if off:
        e = .02
        def q(x, th):
            c, h, w = sec(x); return Vector((x, w*sin(th), c + h*cos(th)))
        n = (q(x+e, th)-q(x-e, th)).cross(q(x, th+.01)-q(x, th-.01)).normalized()
        if n.dot(p - Vector((x+.001, 0, c))) < 0: n = -n
        p += n*off
    return p
def side(x, z):
    c, h, _ = sec(x); return x, float(np.arccos(np.clip((z-c)/h, -1, 1)))
def front(x, y):
    _, _, w = sec(x); return x, float(np.arcsin(np.clip(y/w, -1, 1)))

xs = np.concatenate([np.linspace(0.0, sqrt(6.6), 64)[1:]**2, np.linspace(7, 24.5+TOT, 22), np.linspace(25+TOT, 37+TOT, 40)])
xs[0] = .002
if WEB: xs = np.concatenate([xs[:63:2], xs[62:]])
N = 72 if WEB else 96
loft("Fuselage", [[fus(x, t) for t in np.linspace(0, 2*pi, N, False)] for x in xs], WHITE)
c, h, w = sec(37.0+TOT)
loft("APU exhaust", [[(x, k*w*sin(t), c + k*h*cos(t)) for t in np.linspace(0, 2*pi, 32, False)]
     for x, k in ((36.98+TOT, 1.0), (37.12+TOT, .86), (37.12+TOT, .66), (36.95+TOT, .6))], DARK, caps=(False, True))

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
def patch(name, corners, sgn, material, p=6, off=.006, n=40, rings=6):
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
    for a, b in zip(pts, pts[1:] + pts[:1]):
        A, B = fus(*a), fus(*b)
        for t in np.linspace(0, 1, n+1)[:-1]:
            q = A.lerp(B, t)
            if view == "side": out.append(side(q.x, q.z)); continue
            lo, hi = .5, 4.                      # first station whose section reaches (y, z)
            for _ in range(40):
                x = (lo+hi)/2; c, h, w = sec(x)
                if (q.y/w)**2 + ((q.z-c)/h)**2 > 1: lo = x
                else: hi = x
            out.append(front(hi, q.y))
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
        loop_ += [b + (nx-b)*t for t in (.5,)]
    L = np.array(loop_); mid = L.mean(axis=0); m = len(L)
    for tag, grow, off, mt in (("frame", .028 if not NEO else .014, .012, FRAME), ("glass", 0, .016, PANE)):
        d = (L-mid)*k; out = mid + (L-mid)*(1 + grow/np.hypot(d[:, 0], d[:, 1]))[:, None]
        v = [fus(mid[0], sgn*mid[1], off)]; f = []; R = 6
        for j in range(1, R+1):
            for q in mid + (out-mid)*j/R: v.append(fus(q[0], sgn*q[1], off))
        for j in range(m):
            f.append((0, 1+j, 1+(j+1) % m))
            f += [(1+i*m+j, 1+i*m+(j+1) % m, 1+(i+1)*m+(j+1) % m, 1+(i+1)*m+j) for i in range(R-1)]
        outward(mesh(name+" "+tag, v, f, mt, fix=False))
def outward(ob):
    me = ob.data
    if sum((pl.normal.dot(pl.center - Vector((pl.center.x + .3, 0, 3.6))))*pl.area for pl in me.polygons) < 0:
        me.flip_normals()
    return ob
def outline(name, x, z0, z1, w, sgn, line=.03, p=9, n=120):
    if WEB: n = 64
    v, f = [], []
    for k in (0, 1):
        for a, b in loop(p, n):
            X = x + a*(w/2 - k*line); Z = (z0+z1)/2 + b*((z1-z0)/2 - k*line)
            q = side(X, Z); v.append(fus(q[0], sgn*q[1], .005))
    for j in range(n): f.append((j, (j+1) % n, n+(j+1) % n, n+j))
    outward(mesh(name, v, f, LINE, fix=False))
rect = lambda x, z, w, h: [side(x-w/2, z-h/2), side(x+w/2, z-h/2), side(x+w/2, z+h/2), side(x-w/2, z+h/2)]

for s, L in ((-1, "L"), (1, "R")):
    # Six-pane flight deck, laid out from side-on photographs. The bottom edge is almost
    # straight and the last pane is a rectangle with its upper rear corner clipped.
    pane("Windscreen "+L, straight([front(1.47, .045), side(1.90, 4.37), side(2.22, 4.80), front(1.93, .045)], "front"), s)
    pane("Side window A "+L, straight([side(2.00, 4.35), side(2.62, 4.27), side(2.66, 4.80), side(2.31, 4.81)], "side"), s)
    pane("Side window B "+L, straight([side(2.73, 4.26), side(3.10, 4.24), side(3.23, 4.40), side(3.21, 4.66), side(3.04, 4.79), side(2.76, 4.80)], "side"), s)
    for i, x in enumerate(CABIN + EXITS):
        patch(f"Window {L}{i:02d}", rect(x, 4.40, .235, .345), s, GLASS, 3.2, n=20, rings=3)
    for x, zt, w in [(4.95, 5.27, .84), (29.05+TOT, 5.27, .84)] + [(m, 5.05, .78) for m in MID]:
        outline(f"Door {L}{x:.0f}", x, 3.42, zt, w, s, .03)
        patch(f"Door window {L}{x:.0f}", rect(x, 4.50, .15, .24), s, GLASS, 3, n=20, rings=3)
        patch(f"Door handle {L}{x:.0f}", rect(x+.2, 4.05, .2, .07), s, LINE, 5, n=16, rings=2)
    for x in EXITS:
        outline(f"Overwing exit {L}{x:.0f}", x, 3.73, 4.78, .54, s, .028, 5)
    if NEO:
        # The neo's black cockpit mask: a band from the centre post to a rounded end behind the last pane
        def edge(pts, n=12):
            out = []
            for a, b, view in pts:
                q = straight([a, b], view, n)[:n]; out += q
            return out
        end = [side(3.02 + .41*sin(t), 4.51 + .375*cos(t)) for t in np.linspace(0, pi, 37)]
        up = edge([(front(1.99, 0), side(2.24, 4.90), "front"), (side(2.24, 4.90), end[0], "side")]) + end[:19]
        lo = edge([(front(1.415, 0), side(1.87, 4.29), "front"), (side(1.87, 4.29), end[-1], "side")]) + end[:17:-1]
        R = 10; n = len(up); v = []
        for a, b in zip(up, lo):
            for k in np.linspace(0, 1, R): v.append(fus(a[0]+(b[0]-a[0])*k, s*(a[1]+(b[1]-a[1])*k), .008))
        outward(mesh("Cockpit mask "+L, v, [(i*R+k, i*R+k+1, (i+1)*R+k+1, (i+1)*R+k) for i in range(n-1) for k in range(R-1)], MASK, fix=False))
# Cargo doors are on the right only
outline("Cargo door fwd", 8.6 + min(FWD, 0)/2, 2.25, 3.35, 1.82, 1)
outline("Cargo door aft", 22.9+TOT, 2.25, 3.35, 1.82, 1)

# Wing-body fairing
rings = []
for x in np.linspace(10.9, 21.6+FAIRING, 44)+FWD:
    q = x-FWD-16; u = q/5.1 if q < 0 else max(q-FAIRING, 0)/5.6; g = max(1-abs(u)**2.6, 0)**.55
    rings.append([(x, (.6+1.53*g)*super_xy(t, 2.7)[0], 2.42 + (.3+.68*g)*super_xy(t, 2.7)[1])
                  for t in np.linspace(0, 2*pi, 64, False)])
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

DI, SW = radians(5.1), .522                 # dihedral, tan(leading-edge sweep)
Y0, YK, YT = 1.0, 6.4, 16.74                # root, trailing-edge kink, sharklet start
le = lambda y: 12.55 + FWD + (y-1.975)*SW
wz = lambda y: 2.50 + (y-1.975)*np.tan(DI)
def chord(y):
    ck = 18.95 + FWD - le(YK)
    return 18.75 + FWD + (y-1.975)*.045 - le(y) if y <= YK else ck + (1.62-ck)*(y-YK)/(YT-YK)
tcf = lambda y: float(np.interp(y, [1, 6.4, 16.7], [.150, .118, .108]))
st = [((le(y), y, wz(y)), chord(y), tcf(y), .012, DI)
      for y in [*np.linspace(Y0, YK, 9), *np.linspace(YK, YT, 14)[1:]]]
if NEO:
    # Sharklet: blended arc, then a straight canted blade, 2.4 m tall in all
    R, C1 = .9, radians(78); L1 = R*(C1-DI); L2 = (2.4 - R*(cos(DI)-cos(C1)))/sin(C1); LS = L1+L2
    for q in [*np.linspace(0, L1, 13)[1:], *(L1 + L2*np.linspace(0, 1, 10)[1:])]:
        a = min(DI + q/R, C1); r = max(q-L1, 0); u = q/LS
        y = YT + R*(sin(a)-sin(DI)) + r*cos(C1); z = wz(YT) + R*(cos(DI)-cos(a)) + r*sin(C1)
        ch = 1.62 - 1.04*u**.9
        if u > .93: ch *= 1 - .22*((u-.93)/.07)**2
        st.append(((le(YT) + .55*q + .13*q*q*.8, y, z), ch, .10, .008*(1-u), a))
    BLADE = 22 + 7
else:
    TIP = 16.97
    st += [((le(TIP), TIP, wz(TIP)), chord(TIP), tcf(YT), .012, DI)]
    BLADE = len(st)
    def fence(name, s):
        """The ceo's arrow-shaped wingtip fence, above and below the tip."""
        rr = []
        for dz, dx, ch in ((-.52, 1.06, .32), (-.48, .96, .44), (-.24, .52, .92), (0, .06, 1.50), (.26, .52, .98), (.62, 1.12, .48), (.67, 1.24, .34)):
            rr.append([(le(TIP)+dx+a*ch, s*(TIP + .03 + .10*abs(dz) + b*ch), wz(TIP)+dz) for a, b in foil(.05)])
        loft(name, rr, WHITE)
wing = Surface(st)
wing_in = Surface(st[:BLADE])

h_le = lambda y: 32.25 + TOT + y*.655
HT = Surface([((h_le(y), y, 4.93 + y*np.tan(radians(6))), 3.95 + (1.24-3.95)*y/6.225, .10, 0., radians(6))
              for y in np.linspace(0, 6.1, 14)]
             + [((h_le(6.225)+.12, 6.225, 4.93+.654), 1.12, .05, 0., radians(6))])

for s, L in ((-1, "L"), (1, "R")):
    wing_in.build("Wing "+L, s, WING)
    if NEO: Surface(st[BLADE-1:]).build("Sharklet "+L, s, WHITE)
    else: fence("Sharklet "+L, s)
    wing.line("Slat line "+L, (2.3, .13), (16.4, .17), s)
    wing.line("Flap line in "+L, (2.3, .77), (6.35, .70), s, faces=(True, False))
    wing.line("Flap line out "+L, (6.45, .70), (13.1, .70), s)
    wing.line("Aileron line "+L, (13.2, .72), (16.3, .72), s)
    for y in (6.4, 13.15, 16.3): wing.line("Flap split "+L, (y, .71), (y+.001, .985), s, n=6)
    for i, y in enumerate((8.6, 10.6, 12.6, 4.4, 5.5)):
        wing.line("Spoiler "+L, (y-.85 if y > 6 else y-.5, .585), (y+.85 if y > 6 else y+.5, .585), s, .022, 8)
    # Flap-track fairings
    for y, ln in ((6.55, 3.0), (9.6, 2.5), (12.5, 2.1)):
        ch = chord(y); x0 = le(y) + .52*ch; zz = wz(y) - .055*ch
        rr = [[(x0+u*ln, s*y + .15*sin(pi*u**.8)**.6*cos(t) if 0 < u < 1 else s*y,
                zz - .05 + .02*u + (.24*sin(pi*u**.8)**.6*sin(t) if 0 < u < 1 else 0))
               for t in np.linspace(0, 2*pi, 20, False)] for u in np.linspace(.0, 1, 22)]
        loft("Flap track fairing "+L, rr, WING, caps=(False, False))
    HT.build("Tailplane "+L, s, WING)
    HT.line("Elevator line "+L, (1.0, .70), (5.95, .68), s)

# Fin: same lofting, stood upright (no dorsal extension, unlike the 737)
def fin_sec(z):
    u = (z-5.0)/(11.76-5.0)
    return 29.95 + TOT + 4.95*u, 5.95 + (1.88-5.95)*u
fr = []
for z in [*np.linspace(5.0, FIN-.16, 16), FIN-.06, FIN]:
    x, ch = fin_sec(z)
    if z > FIN-.11: x += (z-FIN+.16)*1.6; ch -= (z-FIN+.16)*2.0
    fr.append([(x+a*ch, b*ch, z) for a, b in foil(.10 if z < FIN-.01 else .05)])
loft("Fin", fr, WHITE)
def fin_line(p0, p1, w=.032):
    for s in (-1, 1):
        v = []
        for t in np.linspace(0, 1, 16):
            z = p0[0]+(p1[0]-p0[0])*t; k = p0[1]+(p1[1]-p0[1])*t; x, ch = fin_sec(z)
            q = (w/2, 0) if abs(p1[0]-p0[0]) > .1 else (0, w/2)
            for g in (1, -1):
                v.append((x+k*ch+g*q[0], s*(foil_z(k, .10, 0, True)*ch+.006), z+g*q[1]))
        ob = mesh("Rudder line", v, [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(15)], LINE, fix=False)
        if ob.data.polygons[3].normal.y*s < 0: ob.data.flip_normals()
fin_line((5.80, .70), (FIN-.31, .68)); fin_line((FIN-.31, .68), (FIN-.309, .985))

# ---------------------------------------------------------------- LEAP-1A style engines
EY, EZ, EX = 5.75, 1.80, (10.45 if NEO else 11.0) + FWD
OUTER = [(.0, 1.02), (.02, 1.075), (.07, 1.12), (.18, 1.165), (.45, 1.215), (.9, 1.25), (1.5, 1.262),
         (2.2, 1.24), (2.9, 1.16), (3.5, 1.02), (3.95, .895)]
if not NEO:                                    # CFM56-5B: slimmer and shorter, with a long exposed core
    OUTER = [(.0, .93), (.02, .98), (.07, 1.02), (.18, 1.06), (.45, 1.115), (.9, 1.155), (1.4, 1.165), (1.9, 1.15),
             (2.4, 1.10), (2.9, 1.01), (3.3, .92)]
of = pchip(*zip(*OUTER))
END = OUTER[-1][0]; IN = 1 if NEO else .915   # cowl length, inlet scale
for s, L in ((-1, "L"), (1, "R")):
    cy = s*EY
    R_ = lambda name, prof, m, **k: revolve(name+" "+L, prof, EX, cy, EZ, m, **k)
    R_("Inlet lip", [(.22, .955*IN), (.10, .965*IN), (.03, .985*IN), (0, OUTER[0][1])] + [(x, of(x)) for x in (.01, .02, .045, .07, .12, .18)], METAL)
    R_("Nacelle", [(x, of(x)) for x in np.linspace(.18, END, 40)], WHITE)
    R_("Inlet duct", [(.22, .955*IN), (.5, .965*IN), (.95, .99*IN)], LINER)
    R_("Bypass nozzle", [(END, of(END)), (END, of(END)-.025), (END-.75, of(END)+.055), (END-1.35, of(END)+.085)], DARK)
    for x in ((.92, 2.18) if NEO else (.80, 1.95)): R_("Cowl line", [(x-.012, of(x)+.004), (x+.012, of(x)+.004)], LINE)
    if NEO:
        R_("Core cowl", [(2.6, .74), (3.3, .74), (3.95, .66), (4.55, .50), (4.62, .47), (4.45, .44)], METAL)
        R_("Exhaust plug", [(4.3, .34), (4.6, .31), (4.95, .19), (5.2, .05), (5.22, .001)], DARK)
        R_("Core back", [(4.4, .46), (4.4, .30)], DARK)
    else:
        R_("Core cowl", [(1.95, .66), (2.9, .66), (3.4, .61), (4.1, .49), (4.75, .355), (4.76, .33), (4.5, .33)], DARK)
        R_("Exhaust plug", [(4.4, .22), (4.75, .20), (5.0, .12), (5.15, .001)], DARK)
        R_("Core back", [(4.45, .34), (4.45, .20)], TYRE)
    R_("Fan back", [(.95, .99*IN), (1.25, .99*IN), (1.25, .02)], TYRE)
    R_("Spinner", [(.48, .001), (.50, .05), (.62, .15), (.80, .25), (.98, .31)], FAN)
    BLADES = 18 if NEO else 36                 # wide-chord on the neo, narrow with more blades on the ceo
    v, f = [], []
    for b in range(BLADES):
        t0 = 2*pi*b/BLADES; base = len(v)
        for i, r in enumerate(np.linspace(.28, .975*IN, 9)):
            u = i/8; tw = radians(25+38*u); half = (.15+.055*sin(pi*u))*(1 if NEO else .55)
            for g in (-1, 1):
                t = t0 + .22*sin(u*2.2) + g*half*sin(tw)/r*.9
                v.append((EX+1.0+g*half*cos(tw), cy+r*sin(t), EZ+r*cos(t)))
        f += [(base+2*i, base+2*i+1, base+2*i+3, base+2*i+2) for i in range(8)]
    ob = mesh("Fan "+L, v, f, FAN, fix=False)
    ob.modifiers.new("Thickness", "SOLIDIFY").thickness = .018
    # Pylon: slim body from the cowl crown to beneath the wing
    zw = wz(EY); pr = []
    for x, z0, z1, hw in ((11.75, 2.90, 3.03, .03), (12.3, 2.85, 3.14, .13), (13.0, 2.7, 3.17, .19), (13.9, 2.5, 3.14, .21),
                          (14.7, 2.3, 3.0, .21), (15.4, 2.25, 2.9, .19), (16.2, 2.42, 2.85, .14), (17.1, 2.68, 2.82, .03)):
        pr.append([(x+FWD, cy+hw*super_xy(t, 4)[0], (z0+z1)/2+(z1-z0)/2*super_xy(t, 4)[1]) for t in np.linspace(0, 2*pi, 28, False)])
    loft("Pylon "+L, pr, WHITE)
    # Nacelle strake
    a = radians(48)*(-s)
    vs = [(EX+x, cy+r*sin(a), EZ+r*cos(a)) for x, r in ((.95, of(.95)-.01), (2.0, of(2.0)-.01), (2.0, of(2.0)+.23), (1.65, of(1.65)+.2))]
    mesh("Strake "+L, vs, [(0, 1, 2, 3)], WHITE, fix=False).modifiers.new("T", "SOLIDIFY").thickness = .02

# ---------------------------------------------------------------- landing gear
def wheel(x, y, r, w):
    prof = [(-w/2, r*.55), (-w/2, r*.86), (-w*.36, r*.97), (-w*.15, r), (w*.15, r), (w*.36, r*.97), (w/2, r*.86), (w/2, r*.55)]
    ring = lambda k, q: [(x+q*cos(t), y+k, r+q*sin(t)) for t in np.linspace(0, 2*pi, 40, False)]
    loft("Tyre", [ring(k, q) for k, q in prof], TYRE, caps=(False, False))
    loft("Wheel hub", [ring(k, q) for k, q in ((-w*.42, r*.12), (-w*.36, r*.3), (-w*.4, r*.57), (w*.4, r*.57), (w*.36, r*.3), (w*.42, r*.12))], METAL)
def plate(name, pts, th, m=WHITE):
    mesh(name, pts, [tuple(range(len(pts)))], m, smooth=False, fix=False).modifiers.new("T", "SOLIDIFY").thickness = th
NX, MX, MY = 5.07, 17.71 + FWD, 3.795
for d in (-.25, .25): wheel(NX, d, .38, .22)
tube("Nose axle", (NX, -.3, .38), (NX, .3, .38), .05, STRUT)
tube("Nose oleo", (NX, 0, .36), (NX-.05, 0, 1.15), .065, METAL)
tube("Nose strut", (NX-.05, 0, 1.0), (NX-.12, 0, 2.1), .10, STRUT)
tube("Nose drag brace", (NX-.07, 0, 1.25), (NX-1.0, 0, 1.95), .05, STRUT)
for s in (-1, 1):
    plate("Nose gear door", [(NX-.35, s*.36, 1.80), (NX+.6, s*.36, 1.80), (NX+.55, s*.44, 1.22), (NX-.3, s*.44, 1.22)], .03)
    for d in (-.465, .465): wheel(MX, s*MY+d, .585, .42)
    tube("Main axle", (MX, s*MY-.5, .585), (MX, s*MY+.5, .585), .085, STRUT)
    tube("Main oleo", (MX, s*MY, .56), (MX-.03, s*MY, 1.35), .095, METAL)
    tube("Main strut", (MX-.03, s*MY, 1.2), (MX-.1, s*(MY+.02), 2.62), .15, STRUT)
    tube("Main side stay", (MX-.03, s*MY, 1.55), (MX-.1, s*2.2, 2.2), .07, STRUT)
    plate("Main gear door", [(MX-.42, s*(MY+.24), 2.55), (MX+.42, s*(MY+.24), 2.52), (MX+.34, s*(MY+.2), 1.25), (MX-.34, s*(MY+.2), 1.25)], .035)
# Antennas
def blade(x, up, h=.28, y=0):
    z = fus(x, 0 if up else pi).z; k = 1 if up else -1
    plate("Antenna", [(x, y, z-.05*k), (x+.36, y, z-.05*k), (x+.40, y, z+h*k), (x+.22, y, z+h*k)], .03)
blade(5.3, True); blade(21.8+TOT, True); blade(8.0, False, .26); blade(23.5+TOT, False, .26)

# ---------------------------------------------------------------- checks
bpy.context.view_layer.update()
co = np.array([ob.matrix_world @ v.co for ob in root.children for v in ob.data.vertices])
print("DIM length %.2f span %.2f height %.2f ground %.3f" % (np.ptp(co[:, 0]), np.ptp(co[:, 1]), co[:, 2].max(), co[:, 2].min()))
print("TRIS", sum(len(p.vertices)-2 for ob in root.children for p in ob.data.polygons), "OBJ", len(root.children))

# ---------------------------------------------------------------- join by part so the file stays tidy
def join(name, keys):
    obs = [o for o in root.children if any(o.name.startswith(k) for k in keys)]
    dg = bpy.context.evaluated_depsgraph_get()
    bpy.ops.object.select_all(action="DESELECT")
    for o in obs: o.select_set(True)
    bpy.context.view_layer.objects.active = obs[0]
    bpy.ops.object.convert(target="MESH"); bpy.ops.object.join()
    bpy.context.view_layer.objects.active.name = name
join("Landing gear", ["Tyre", "Wheel hub", "Nose axle", "Nose oleo", "Nose strut", "Nose drag", "Nose gear", "Main "])
for s in "LR":
    join("Engine "+s, [k+" "+s for k in ("Inlet lip", "Nacelle", "Inlet duct", "Bypass nozzle", "Cowl line", "Core cowl", "Exhaust plug", "Core back", "Fan back", "Spinner", "Fan", "Pylon", "Strake")])
    join("Wing assembly "+s, [k+" "+s for k in ("Wing", "Sharklet", "Slat line", "Flap line in", "Flap line out", "Aileron line", "Flap split", "Spoiler", "Flap track fairing")])
    join("Tailplane assembly "+s, ["Tailplane "+s, "Elevator line "+s])
join("Fin assembly", ["Fin", "Rudder line"])
join("Fuselage assembly", ["Fuselage", "APU", "Windscreen", "Cockpit", "Side window", "Window", "Door", "Overwing", "Cargo", "Belly", "Antenna", "Radome"])

if FINAL and (not SHOTS or "none" in SHOTS):
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, VARIANT + ".glb"), use_selection=True, export_apply=True)

if WEB:
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, f"airbus-{VARIANT}.glb"), use_selection=True, export_apply=True,
                              export_draco_mesh_compression_enable=True, export_draco_mesh_compression_level=7,
                              export_draco_position_quantization=15, export_draco_normal_quantization=10,
                              export_texcoords=False)
    sys.exit(0)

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
scene.render.engine = "CYCLES"; scene.cycles.samples = 64 if FINAL else 24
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
    if SHOTS and file.split(".")[0].split("-", 1)[1] not in SHOTS: return
    floor.hide_render = c.data.type == "ORTHO"
    scene.view_settings.exposure = 0 if floor.hide_render else -.3
    scene.camera = c; r = scene.render; r.resolution_x, r.resolution_y, r.resolution_percentage = w, h, pct
    r.filepath = os.path.join(OUT, file); bpy.ops.render.render(write_still=True)
# Same framing as the game's 500x200 previews: nose left, 0.076 m per pixel
SZ = 5.75 + (FIN-11.76)*.6
side_cam = cam("Side", (18.78+TOT/2, -80, SZ), (18.78+TOT/2, 0, SZ), max(38.0+TOT, FIN*2.68))
hero = cam("Hero", (-29-TOT*.35, -35-TOT*.5, 9.5), (17.6+TOT*.45, -2.2, 4.2), None, 50)
rear = cam("Rear", (66+TOT, -36-TOT*.5, 17), (20+TOT/2, 0, 4.4), None, 52)
face = cam("Front", (-60, 0, 5), (0, 0, 5), 38)
plan = cam("Plan", (18.78+TOT/2, .001, 80), (18.78+TOT/2, 0, 0), 39+max(TOT, 0))
nose = cam("Nose", (-9, -13, 5.2), (4.2, -1.2, 3.6), None, 50)
nose_side = cam("Nose side", (8.5, -60, 4), (8.5, 0, 4), 17.5)
nose_front = cam("Nose front", (-40, 0, 4), (0, 0, 4), 7)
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
    shot(face, VARIANT+"-front.png", 1000, 400); shot(plan, VARIANT+"-plan.png", 1000, 1000); shot(nose, VARIANT+"-nose.png", 1000, 700)
    shot(nose_side, VARIANT+"-noseside.png", 1200, 500); shot(nose_front, VARIANT+"-nosefront.png", 600, 500)
