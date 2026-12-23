"""Parametric Airbus widebodies: A300, A310, A330, A340, A350 and A380. Units are metres; x runs nose -> tail, z=0 is the ground.
Run: blender -b --factory-startup -P build_airbus_widebody.py -- <variant> [outdir] [draft|final|web] [shot,shot,...]
Variants: a300-600 a310-200 a310-300 a330-200 a330-300 a330-800neo a330-900neo a340-200 a340-300 a340-500 a340-600
          a350-800 a350-900 a350-1000 a380-800 (the A350-900ULR looks the same as the A350-900)
"web" writes only airbus-<variant>.glb: fewer segments and Draco compression, for the game.
Dimensions are from Airbus's Aircraft Characteristics - Airport and Maintenance Planning documents. The A350-800 was
never built; it is the A350-900 with five frames less on either side of the wing.
"""
import bpy, sys, os
import numpy as np
from math import sin, cos, radians, pi, sqrt, atan2
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
VARIANT = argv.pop(0)
# family, wing, engine, fuselage length, nose to main gear, main deck doors, emergency exits (narrower), cargo doors, short fin
FAM, WINGS, ENG, LF, MX, DOORS, EXITS, CARGO, FIN_ = {
    "a300-600":    ("A300", "A300", "CF6", 53.30, 25.27, (5.80, 13.10, 41.70), (30.40,), (9.0, 35.6, 38.6), "old"),
    "a310-200":    ("A300", "A310", "CF6", 45.50, 21.88, (5.80, 34.10), (17.70,), (9.0, 28.6, 31.4), "old"),
    "a310-300":    ("A300", "A310", "CF6", 45.50, 21.88, (5.80, 34.10), (17.70,), (9.0, 28.6, 31.4), "old"),
    "a330-200":    ("A330", "A330", "T700", 57.51, 28.85, (5.85, 14.56, 45.63), (32.77,), (9.53, 38.98, 42.01), "tall"),
    "a330-300":    ("A330", "A330", "T700", 62.89, 32.05, (5.85, 17.74, 50.96), (35.96,), (9.53, 44.36, 47.35), "short"),
    "a330-800neo": ("A330", "A330neo", "T7000", 57.51, 28.85, (5.85, 14.56, 45.63), (32.77,), (9.53, 38.98, 42.01), "tall"),
    "a330-900neo": ("A330", "A330neo", "T7000", 62.84, 32.05, (5.85, 17.74, 50.96), (35.96,), (9.53, 44.36, 47.35), "short"),
    "a340-200":    ("A340", "A330", "CFM", 58.57, 29.91, (5.85, 17.74, 46.69), (33.83,), (9.53, 40.09, 43.07), "short"),
    "a340-300":    ("A340", "A330", "CFM", 62.84, 32.05, (5.85, 17.74, 50.96), (35.96,), (9.53, 44.36, 47.35), "short"),
    "a340-500":    ("A345", "A345", "T500", 66.03, 34.16, (5.85, 18.61, 54.14), (37.67,), (9.53, 47.55, 50.53), "tall"),
    "a340-600":    ("A345", "A345", "T500", 73.46, 39.46, (5.85, 23.91, 47.46, 61.58), (34.09,), (9.53, 54.98, 57.96), "tall"),
    "a350-800":    ("A350", "A350", "XWB", 59.05, 30.11, (6.82, 15.68, 46.20), (34.75,), (11.68, 40.95, 43.64), "a350"),
    "a350-900":    ("A350", "A350", "XWB", 65.40, 33.29, (6.82, 18.86, 52.55), (37.93,), (11.68, 47.30, 49.99), "a350"),
    "a350-1000":   ("A350", "A350", "XWB", 72.38, 37.11, (6.82, 23.30, 59.53), (42.38,), (11.68, 54.28, 56.89), "a350"),
    "a380-800":    ("A380", "A380", "T900", 70.40, 33.58, (6.32, 16.50, 32.68, 44.74, 53.63), (), (11.73, 48.07, 51.09), "a380"),
}[VARIANT]
OLD, A350, A380 = FAM == "A300", FAM == "A350", FAM == "A380"
A330 = not (OLD or A350 or A380)               # A330 and A340. The A300 shares their nose and cross-section
NEO = VARIANT.endswith("neo")
BOT = {"A300": 2.03, "A330": 2.35, "A340": 2.35, "A345": 2.45, "A350": 2.79, "A380": 2.22}[FAM]
HIGH, RAD = (8.56, 3.57) if A380 else (6.09, 2.98) if A350 else (5.64, 2.82)
CROWN = BOT + HIGH
PITCH = .635 if A350 or A380 else .533         # one cabin window per fuselage frame
WINZ = BOT + (3.98 if A380 else 3.70 if A350 else 3.62)
UPPER, UPPERZ = ((20.94, 40.30, 49.19), 8.95) if A380 else ((), 0)
DW = 1.07
def cabin(first, last, doors):
    n = int((last-first)/PITCH + 1e-6)
    return [x for x in (first + k*PITCH for k in range(n+1)) if all(abs(x-d) > w/2 + .32 for d, w in doors)]
CABIN = cabin(8.40 if A350 else 7.95 if A380 else 7.20, DOORS[-1] - (1.35 if A350 or A380 else 1.15),
              [(d, DW) for d in DOORS] + [(e, .70) for e in EXITS])
CABIN2 = cabin(13.0, 53.4, [(d, DW) for d in UPPER]) if A380 else []
OUT = os.path.abspath(argv[0] if argv else os.path.dirname(__file__))
FINAL = len(argv) > 1 and argv[1] == "final"
WEB = len(argv) > 1 and argv[1] == "web"
SHOTS = argv[2].split(",") if len(argv) > 2 else None   # e.g. "side,hero"; "none" only builds

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
root = bpy.data.objects.new("Airbus " + VARIANT.upper(), None)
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
#        x    top   bottom half-width; heights are above the belly line, measured from Airbus's side and plan views
if A380:
    FUS = [(0, 2.53, 2.53, 0), (.05, 2.93, 2.26, .27), (.2, 3.23, 1.98, .53), (.4, 3.54, 1.78, .80), (.7, 3.88, 1.56, 1.09), (1.0, 4.15, 1.38, 1.29),
           (1.4, 4.43, 1.20, 1.52), (1.7, 4.62, 1.09, 1.66), (2.1, 4.97, .97, 1.83), (2.6, 5.46, .84, 2.01), (3.0, 5.79, .76, 2.15),
           (3.5, 6.18, .67, 2.29), (4, 6.50, .60, 2.42), (5, 7.03, .47, 2.65), (6, 7.43, .35, 2.85), (7, 7.71, .27, 3.01),
           (8, 7.93, .20, 3.15), (9, 8.11, .14, 3.26), (10, 8.25, .09, 3.36), (12, 8.45, .02, 3.50), (14, 8.55, 0, 3.565), (15.5, 8.56, 0, 3.57)]
    TAIL = [(45.0, 8.56, 0, 3.57), (48, 8.56, .31, 3.51), (50, 8.55, .65, 3.47), (52, 8.53, 1.03, 3.40), (54, 8.46, 1.39, 3.22),
            (56, 8.33, 1.77, 2.95), (58, 8.13, 2.19, 2.60), (60, 7.90, 2.64, 2.21), (62, 7.68, 3.06, 1.83), (64, 7.44, 3.55, 1.47),
            (66, 7.20, 4.10, 1.12), (68, 6.96, 4.69, .80), (70.4, 6.62, 5.36, .40)]
elif A350:
    FUS = [(0, 1.61, 1.61, 0), (.04, 1.80, 1.44, .18), (.1, 1.93, 1.31, .30), (.3, 2.21, 1.11, .55), (.5, 2.41, .97, .73), (.8, 2.68, .82, .95), (1.33, 3.11, .63, 1.28),
           (2.0, 3.61, .41, 1.62), (2.3, 3.95, .34, 1.76), (2.6, 4.23, .28, 1.89), (3, 4.60, .21, 2.05), (3.5, 4.89, .14, 2.22), (4, 5.16, .09, 2.37),
           (5, 5.49, .03, 2.60), (6, 5.74, .01, 2.77), (7, 5.91, 0, 2.88), (8, 6.01, 0, 2.94), (9, 6.08, 0, 2.97), (10, 6.09, 0, 2.98)]
    TAIL = [(x+LF-65.4, t, b, w) for x, t, b, w in
            [(43.5, 6.09, 0, 2.98), (46, 6.09, .10, 2.94), (48, 6.07, .26, 2.86), (50, 6.03, .50, 2.72), (52, 5.96, .84, 2.51), (54, 5.86, 1.25, 2.24),
             (56, 5.71, 1.72, 1.93), (58, 5.54, 2.20, 1.60), (60, 5.36, 2.70, 1.24), (62, 5.18, 3.19, .88), (64, 4.94, 3.67, .53), (65.4, 4.66, 4.01, .27)]]
else:
    FUS = [(0, 2.45, 2.45, 0), (.03, 2.63, 2.29, .15), (.1, 2.80, 2.12, .27), (.25, 2.97, 1.91, .42), (.5, 3.13, 1.71, .61), (.8, 3.27, 1.53, .78), (1.15, 3.44, 1.37, .96),
           (1.35, 3.58, 1.30, 1.06), (1.6, 3.83, 1.21, 1.17), (1.85, 4.06, 1.13, 1.28), (2.1, 4.24, 1.06, 1.38), (2.5, 4.46, .95, 1.53), (3, 4.67, .82, 1.69),
           (4, 4.96, .57, 2.01), (5, 5.18, .38, 2.26), (6, 5.35, .23, 2.45), (7, 5.47, .11, 2.60), (8, 5.56, .05, 2.71), (9, 5.62, .01, 2.79), (10.5, 5.64, 0, 2.82)]
    TAIL = [(LF-x, t, b, w) for x, t, b, w in
            [(20, 5.64, 0, 2.82), (18.9, 5.64, .06, 2.80), (16.9, 5.64, .23, 2.70), (14.9, 5.64, .48, 2.55), (12.9, 5.65, .83, 2.36), (10.9, 5.66, 1.28, 2.11),
             (8.9, 5.65, 1.79, 1.83), (6.9, 5.63, 2.40, 1.51), (4.9, 5.60, 3.03, 1.17), (2.9, 5.53, 3.67, .83), (.9, 5.38, 4.27, .50), (.3, 5.26, 4.47, .38), (0, 5.12, 4.66, .27)]]
NOSE = FUS[-1][0]; CONE = TAIL[0][0]           # the constant section runs between these
FUS = [(x, t+BOT, b+BOT, w) for x, t, b, w in FUS + TAIL]
sx = [sqrt(r[0]) for r in FUS]
top, bot, wid = (pchip(sx, [r[i] for r in FUS]) for i in (1, 2, 3))
# The A380 is widest at the main deck, below mid-height; the others are round
egg = pchip([0, 3, 14, 48, 60, 80], [.5, .5, .425, .425, .5, .5]) if A380 else lambda x: .5
def sec(x):
    """Height of the widest point, half-heights above and below it, half-width."""
    s = sqrt(max(x, 0)); t, b = top(s), bot(s); c = b + (t-b)*egg(x)
    return c, t-c, c-b, wid(s)
def skin(x, th):
    c, u, l, w = sec(x); k = cos(th)
    return Vector((x, w*sin(th), c + (u if k > 0 else l)*k))
def fus(x, th, off=0.):
    """Point on the skin; th is measured from the crown, positive to +y."""
    p = skin(x, th)
    if off:
        e = .02
        n = (skin(x+e, th)-skin(x-e, th)).cross(skin(x, th+.01)-skin(x, th-.01)).normalized()
        if n.dot(p - Vector((x+.001, 0, sec(x)[0]))) < 0: n = -n
        p += n*off
    return p
def side(x, z):
    c, u, l, _ = sec(x); return x, float(np.arccos(np.clip((z-c)/(u if z > c else l), -1, 1)))
def front(x, y):
    w = sec(x)[3]; return x, float(np.arcsin(np.clip(y/w, -1, 1)))

xs = np.concatenate([np.linspace(0.0, sqrt(NOSE), 70)[1:]**2, np.linspace(NOSE+.4, CONE, 24), np.linspace(CONE+.4, LF, 44)])
xs[0] = .002
if WEB: xs = np.concatenate([xs[:69:2], xs[69:]])
N = 72 if WEB else 96
loft("Fuselage", [[skin(x, t) for t in np.linspace(0, 2*pi, N, False)] for x in xs], WHITE)
c, u, l, w = sec(LF)
loft("APU exhaust", [[(x, k*w*sin(t), c + k*u*cos(t)) for t in np.linspace(0, 2*pi, 32, False)]
     for x, k in ((LF-.02, 1.0), (LF, .92), (LF, .66), (LF-.18, .6))], DARK, caps=(False, True))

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
    for a, b in zip(pts, pts[1:] + pts[:1]):
        A, B = fus(*a), fus(*b)
        for t in np.linspace(0, 1, n+1)[:-1]:
            q = A.lerp(B, t)
            if view == "side": out.append(side(q.x, q.z)); continue
            lo, hi = .5, 4.5                     # first station whose section reaches (y, z)
            for _ in range(40):
                x = (lo+hi)/2; c, h, _, w = sec(x)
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
    for tag, grow, off, mt in (("frame", .028, .020, FRAME), ("glass", 0, .026, PANE)):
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

S = lambda x, z: side(x, BOT+z)
# Flight deck: windscreen, then two side panes. (centre bottom x, centre top x), side corners in height above the belly
if A380:
    WS = (1.76, 2.36), ((2.38, 4.55), (2.62, 5.14))
    SA, SB = [(2.50, 4.55), (3.12, 4.47), (3.14, 5.17), (2.73, 5.17)], [(3.24, 4.47), (3.68, 4.52), (3.77, 4.70), (3.75, 5.00), (3.60, 5.17), (3.26, 5.17)]
elif A350:
    WS = (1.90, 2.42), ((2.42, 3.55), (2.66, 4.10))
    SA, SB = [(2.54, 3.54), (3.10, 3.42), (3.13, 4.12), (2.78, 4.12)], [(3.22, 3.42), (3.58, 3.47), (3.76, 3.66), (3.72, 3.93), (3.50, 4.12), (3.24, 4.12)]
else:
    WS = (1.22, 1.76), ((1.80, 3.42), (2.05, 3.90))
    SA, SB = [(1.93, 3.42), (2.54, 3.36), (2.56, 3.91), (2.18, 3.91)], [(2.66, 3.36), (3.10, 3.38), (3.23, 3.50), (3.20, 3.74), (3.00, 3.91), (2.68, 3.91)]
MASKED = NEO or A350                           # black surround on the A330neo and the A350
if MASKED: FRAME = MASK
DZ0, DZ1 = (2.82, 4.98) if A380 else (2.66, 4.76) if A350 else (2.52, 4.45)
for s, L in ((-1, "L"), (1, "R")):
    pane("Windscreen "+L, straight([front(WS[0][0], .05), S(*WS[1][0]), S(*WS[1][1]), front(WS[0][1], .05)], "front"), s)
    pane("Side window A "+L, straight([S(*q) for q in SA], "side"), s)
    pane("Side window B "+L, straight([S(*q) for q in SB], "side"), s)
    if MASKED:                                 # a band from the centre post to a rounded end behind the last pane
        def edge(pts, n=12):
            out = []
            for a, b, view in pts: out += straight([a, b], view, n)[:n]
            return out
        zc = (SB[0][1]+SB[-1][1])/2; rz = (SB[-1][1]-SB[0][1])/2 + .10; xe = SB[2][0] - .22
        end = [S(xe + .42*sin(t), zc + rz*cos(t)) for t in np.linspace(0, pi, 37)]
        a, b = S(WS[1][1][0]+.03, WS[1][1][1]+.10), S(WS[1][0][0]-.03, WS[1][0][1]-.10)
        up = edge([(front(WS[0][1]+.09, 0), a, "front"), (a, end[0], "side")]) + end[:19]
        lo = edge([(front(WS[0][0]-.07, 0), b, "front"), (b, end[-1], "side")]) + end[:17:-1]
        R = 10; n = len(up); v = []
        for a, b in zip(up, lo):
            for k in np.linspace(0, 1, R): v.append(fus(a[0]+(b[0]-a[0])*k, s*(a[1]+(b[1]-a[1])*k), .010))
        outward(mesh("Cockpit mask "+L, v, [(i*R+k, i*R+k+1, (i+1)*R+k+1, (i+1)*R+k) for i in range(n-1) for k in range(R-1)], MASK, fix=False))
    big = (.30, .43) if A350 or A380 else (.25, .36)
    for i, (x, z) in enumerate([(x, WINZ) for x in CABIN] + [(x, UPPERZ) for x in CABIN2]):
        patch(f"Window {L}{i:02d}", rect(x, z, *big), s, GLASS, 3.2, n=20, rings=3)
    for x, z0, z1, w in [(d, BOT+DZ0, BOT+DZ1, DW) for d in DOORS] + [(d, BOT+DZ0+(.1 if A350 else .15), BOT+DZ1-.05, .74) for d in EXITS] \
                        + [(d, UPPERZ-1.15, UPPERZ+.95, DW) for d in UPPER]:
        outline(f"Door {L}{x:.0f}", x, z0, z1, w, s, .035)
        zw = WINZ if z0 < BOT+DZ1 else UPPERZ
        patch(f"Door window {L}{x:.0f}", rect(x, zw+.08, .17, .28), s, GLASS, 3, n=20, rings=3)
        patch(f"Door handle {L}{x:.0f}", rect(x+.24, zw-.42, .24, .08), s, LINE, 5, n=16, rings=2)
    # Nose cone joint
    xr = {"A380": 1.45, "A350": 1.33}.get(FAM, .95)
    v = [fus(xr+d, s*t, .004) for t in np.linspace(0, pi, 49) for d in (-.01, .01)]
    outward(mesh("Radome line "+L, v, [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(48)], LINE, fix=False))
# Lower cargo doors are on the right only: two large ones and the bulk door
for x, w, h in zip(CARGO, (2.70, 2.70 if not OLD else 1.80, .95), (1.70, 1.70, .85)):
    zb = max(BOT + (.62 if not A380 else .80), bot(sqrt(x+w/2)) + .42)
    outline(f"Cargo door {x:.0f}", x, zb, zb+h, w, 1, .035, 7)

# Wing-body fairing: from, to, widest part from and to (all from the main gear), half-width, bottom, top
FA, FB, FC, FD, FW, FZ0, FZ1 = {
    "A300": (-9.6, 6.6, -4.5, 1.0, 2.93, -.16, 1.55), "A330": (-12.7, 6.6, -6.5, 0, 3.18, -.36, 2.50),
    "A350": (-13.8, 9.6, -7.0, 1.5, 3.28, -.54, 2.45), "A380": (-17.9, 13.4, -9.0, 4.0, 4.28, -.56, 3.00)}[FAM if not A330 else "A330"]
if FAM == "A345": FA, FC = FA-1.8, FC-1.8
rings = []
for x in np.linspace(FA, FB, 60):
    q = (FC-x)/(FC-FA) if x < FC else max(x-FD, 0)/(FB-FD); g = max(1-q**2.4, 0)**.55
    zc = BOT + (FZ0+FZ1)/2 + (1-g)*.35; hz = (FZ1-FZ0)/2
    rings.append([(MX+x, FW*(.18+.82*g)*super_xy(t, 2.8)[0], zc + hz*(.12+.88*g)*super_xy(t, 2.8)[1])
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

# Planform: (y, x) of the leading and trailing edges, with x from the main gear, and (y, z) of the wing above the belly line.
# TIP continues it round the wingtip: (y, leading edge, trailing edge, height above the last wing station)
FENCE = None
if WINGS == "A300":
    LEP = (2.82, -7.03), (22.42, 4.51); TEP = (2.82, 2.37), (9.06, 2.37), (22.42, 7.26); ZW = (2.82, 1.62), (9, 2.32), (22.42, 3.75)
    TRACKS, FENCE = (5.8, 10.5, 13.2, 15.4, 17.9), 1.25
elif WINGS == "A310":
    LEP = (2.82, -7.55), (3.4, -6.75), (4.2, -5.71), (21.95, 4.64); TEP = (2.82, 1.75), (8.47, 1.75), (21.95, 6.81); ZW = (2.82, 1.62), (8.5, 2.28), (21.95, 3.75)
    TRACKS, FENCE = (5.5, 10.2, 13.5, 16.9), 1.15 if VARIANT == "a310-300" else None
elif WINGS in ("A330", "A330neo"):
    LEP = (2.82, -9.75), (3.4, -9.0), (4.0, -8.42), (28.6, 6.90)
    TEP = (2.82, 1.35), (6, 1.63), (8, 1.86), (9.4, 2.18), (12, 3.06), (16, 4.48), (28.6, 9.40); ZW = (2.82, 1.52), (9.4, 2.18), (28.6, 4.10)
    TRACKS = 7.46, 10.88, 14.21, 17.65
    if NEO: TIP = [(29.0, 7.23, 9.64, .05), (29.6, 7.83, 9.98, .13), (30.0, 8.32, 10.22, .20), (30.5, 8.98, 10.58, .34), (31.0, 9.77, 10.96, .55), (31.5, 10.67, 11.39, .84), (31.8, 11.28, 11.68, 1.06), (32.0, 11.75, 11.90, 1.22)]
    else: TIP = [(28.80, 7.12, 9.48, .07), (28.95, 7.33, 9.56, .19), (29.30, 7.94, 9.72, .54), (29.70, 8.63, 9.92, .94), (30.0, 9.18, 10.08, 1.25), (30.15, 9.52, 10.17, 1.41)]
elif WINGS == "A345":
    LEP = (2.82, -11.75), (3.4, -10.95), (4.0, -10.45), (30.1, 6.86)
    TEP = (2.82, 1.20), (6, 1.53), (8, 1.73), (9.4, 2.04), (12, 2.94), (16, 4.33), (30.1, 9.79); ZW = (2.82, 1.42), (9.4, 2.18), (30.1, 4.10)
    TRACKS = 7.45, 10.86, 14.18, 17.62
    TIP = [(30.30, 7.12, 9.88, .07), (30.45, 7.36, 9.96, .19), (30.80, 8.02, 10.16, .54), (31.25, 8.88, 10.44, .98), (31.55, 9.52, 10.70, 1.28), (31.72, 9.95, 10.91, 1.46)]
elif WINGS == "A350":
    K = .25 if VARIANT == "a350-1000" else 0   # the -1000 has a longer inboard trailing edge
    LEP = (2.98, -11.45), (3.8, -10.40), (4.5, -9.69), (29.5, 8.11)
    TEP = (2.98, 2.42+K), (6, 2.55+K), (9, 2.75+K), (10.5, 3.03+K*.8), (12.05, 3.50+K*.5), (16, 5.07), (29.5, 10.42); ZW = (2.98, 1.28), (10.5, 2.18), (29.5, 4.32)
    TRACKS = 7.86, 12.75, 17.02
    TIP = [(30.3, 8.77, 10.83, .11), (31.0, 9.52, 11.27, .32), (31.5, 10.20, 11.63, .60), (31.9, 10.95, 12.02, .98), (32.15, 11.62, 12.41, 1.38), (32.30, 12.25, 12.80, 1.80), (32.375, 12.92, 13.17, 2.20)]
else:
    LEP = (3.57, -14.70), (4, -14.15), (5, -13.20), (6, -12.30), (8, -10.60), (12, -7.30), (20, -1.16), (31, 6.95), (39.87, 13.45)
    TEP = (3.57, 2.95), (5, 3.62), (8, 4.49), (12, 5.63), (20, 8.86), (31, 13.44), (39.87, 17.35); ZW = (3.57, 1.45), (8, 2.75), (14.8, 3.85), (25.7, 4.75), (39.87, 5.60)
    TRACKS = 9.36, 13.49, 17.65, 21.87, 25.97
if WINGS in ("A300", "A310", "A380"): TIP = []
edge_ = lambda P: (lambda y: float(np.interp(y, *zip(*P))))
le_, te_, zw_ = edge_(LEP), edge_(TEP), pchip(*zip(*ZW))
Y0, YT = LEP[0][0], LEP[-1][0]
KINK = {"A300": 9.06, "A310": 8.47, "A350": 10.8, "A380": 13.0}.get(WINGS, 9.6)
le = lambda y: MX + le_(y) - max(Y0-y, 0)*.6
te = lambda y: MX + te_(y)
chord = lambda y: te(y) - le(y)
wz = lambda y: BOT + (zw_(y) if y > Y0 else ZW[0][1])
cant = lambda y: atan2(wz(min(y+.2, YT))-wz(y-.2), min(y+.2, YT)-y+.2)
tcf = lambda y: float(np.interp(y, [1, KINK, YT], [.145, .118, .105]))
ys = sorted({*np.linspace(1.2, Y0, 3), *np.linspace(Y0, KINK, 12), *np.linspace(KINK, YT, 20), *[p[0] for p in LEP+TEP]})
st = [((le(y), y, wz(y)), chord(y), tcf(y), .012, cant(y)) for y in ys]
if not TIP:                                    # rounded leading corner
    C = 1.0 if not A380 else 1.6
    st = [q for q in st if q[0][1] < YT-C]
    for y in YT - C*np.linspace(1, 0, 12)**1.6:
        k = (.9 if not A380 else 1.5)*max(1-(YT-y)/C, 0)**2.6
        st.append(((le(y)+k, y, wz(y)), chord(y)-k, tcf(y), .012, cant(y)))
wing = Surface(st)
def wingtip(s, L):
    if TIP:                                    # raked or canted tip, blended out of the last wing station
        P = [(YT, le_(YT), te_(YT), 0.)] + list(TIP); d = [0.]
        for a, b in zip(P, P[1:]): d.append(d[-1] + sqrt((b[0]-a[0])**2 + (b[3]-a[3])**2))
        f = [pchip(d, [p[i] for p in P]) for i in range(4)]; w = [st[-1]]
        for q in np.linspace(0, d[-1], 22 if not WEB else 16)[1:]:
            y, a, b, z = (g(q) for g in f); e = .02
            t = atan2(f[3](min(q+e, d[-1]))-f[3](q-e), f[0](min(q+e, d[-1]))-f[0](q-e))
            w.append(((MX+a, y, wz(YT)+z), b-a, .105-.02*q/d[-1], .01*(1-q/d[-1]), t))
        Surface(w).build("Sharklet "+L, s, WHITE)
    elif A380 or FENCE:                        # arrow-shaped fence above and below the tip
        if A380: F, x0 = ((-1.14, 1.62, .34), (-1.08, 1.50, .55), (-.55, .62, 1.30), (0, .0, 1.98), (.45, .80, 1.35), (1.18, 2.45, .52), (1.26, 2.66, .30)), le(YT)+2.15
        else: F, x0 = [tuple(FENCE*k for k in q) for q in ((-.52, 1.06, .32), (-.48, .96, .44), (-.24, .52, .92), (0, .06, 1.50), (.26, .52, .98), (.62, 1.12, .48), (.67, 1.24, .34))], te(YT)-FENCE*1.62
        loft("Sharklet "+L, [[(x0+dx+a*ch, s*(YT + .02 + .10*abs(dz) + b*ch), wz(YT)+dz) for a, b in foil(.05)] for dz, dx, ch in F], WHITE)

# Tailplane: half-span, then x of (leading, trailing) edge at the centreline and at the tip, height, dihedral
HS, HA, HB, HC, HD, HZ, HG = {
    "A300-600": (8.13, 45.40, 50.87, 51.45, 53.85, 4.42, 6), "A310": (8.13, 37.99, 43.46, 44.04, 46.43, 4.42, 6),
    "A330": (9.70, LF-7.62, LF-2.23, LF-1.19, LF+.84, 4.42, 5.2), "A345": (11.30, LF-8.05, LF-1.86, LF-.53, LF+1.90, 4.42, 5.2),
    "A350": (9.40, LF-8.22, LF-2.01, LF-1.06, LF+1.40, 4.10, 5.2), "A380": (15.18, 57.35, 67.09, 68.85, 72.57, 5.15, 6.2),
}["A300-600" if VARIANT == "a300-600" else "A310" if OLD else FAM if not FAM == "A340" else "A330"]
hl = lambda y: HA + (HC-HA)*y/HS
ht = lambda y: HB + (HD-HB)*y/HS
hz = lambda y: BOT + HZ + y*np.tan(radians(HG))
hs = [((hl(y), y, hz(y)), ht(y)-hl(y), .095, 0., radians(HG)) for y in np.linspace(0, HS-.6, 12)]
for y in HS - .6*np.linspace(1, 0, 8)[1:]**1.6:
    k = .8*max(1-(HS-y)/.6, 0)**2.4
    hs.append(((hl(y)+k, y, hz(y)), ht(y)-hl(y)-k, .09, 0., radians(HG)))
HT = Surface(hs)

for s, L in ((-1, "L"), (1, "R")):
    wing.build("Wing "+L, s, WING); wingtip(s, L)
    E = YT - (1.6 if A380 else .7); AIL = YT*.70; r0 = Y0+.45
    LW = .034
    wing.line("Slat line "+L, (r0+.8, .10), (E, .16), s, LW)
    wing.line("Flap line in "+L, (r0, .82), (KINK-.05, .74), s, LW)
    wing.line("Flap line out "+L, (KINK+.05, .74), (AIL-.05, .72), s, LW)
    wing.line("Aileron line "+L, (AIL+.05, .73), (E, .73), s, LW)
    for y in (KINK, AIL, (AIL+E)/2, E): wing.line("Flap split "+L, (y, .74), (y+.001, .985), s, LW, n=6)
    w = (AIL-.4-KINK-.4)/5
    for a, b in [(r0+.9, KINK-1.0)] + [(KINK+.4+w*i, KINK+.4+w*(i+.94)) for i in range(5)]:
        wing.line("Spoiler "+L, (a, .62), (b, .62), s, .028, 8)
    for i, y in enumerate(TRACKS):             # flap-track fairings, reaching out behind the trailing edge
        q = sqrt(chord(y)/chord(TRACKS[0])); ln = (4.3 if not A380 else 5.6)*q; k = (1 if not OLD else .8)*(1.25 if A380 else 1)*(.6+.4*q)
        x0 = te(y) + (.95 if not A380 else 1.3)*q - ln; ch = chord(y); zz = wz(y) - .050*ch
        rr = [[(x0+u*ln, s*y + .21*k*sin(pi*u**.8)**.6*cos(t) if 0 < u < 1 else s*y,
                zz + .04*ch*max(u-.35, 0) - .08 + (.34*k*sin(pi*u**.8)**.6*sin(t) if 0 < u < 1 else 0))
               for t in np.linspace(0, 2*pi, 20, False)] for u in np.linspace(.0, 1, 22)]
        loft("Flap track fairing "+L, rr, WING, caps=(False, False))
    HT.build("Tailplane "+L, s, WING)
    HT.line("Elevator line "+L, (1.6, .70), (HS-.7, .68), s, LW)

# Fin: (leading, trailing) x from the end of the fuselage at its base and tip, base height above the belly line, height, and
# the dorsal fillet as (height above the base, x)
FL, FT, FB_, FH, DF = {
    "old": ((-10.46, -2.67), (-2.32, .78), 5.64, 8.30, ((0, -13.6), (.25, -12.2), (.60, -11.1), (1.1, -10.15), (1.8, -9.0), (2.6, -7.95), (3.4, -7.12))),
    "short": ((-10.46, -2.67), (-2.32, .78), 5.64, 8.30, ((0, -12.1), (.53, -10.8), (.95, -9.95), (1.5, -9.08), (2.0, -8.50), (2.6, -7.91))),
    "tall": ((-10.42, -1.84), (-1.79, 1.31), 5.64, 8.80, ((0, -12.1), (.53, -10.8), (.95, -9.95), (1.5, -9.05), (2.0, -8.46), (2.6, -7.87))),
    "a350": ((-10.85, -2.98), (-1.76, 1.28), 5.18, 9.42, ((0, -11.4), (.70, -10.75), (.98, -10.0), (1.30, -9.59), (1.8, -9.11))),
    "a380": ((-16.46, -4.40), (-2.38, 2.33), 7.23, 14.59, ((0, -18.4), (1.25, -17.1), (1.45, -16.2), (1.75, -15.2), (2.4, -14.14), (3.2, -13.37))),
}[FIN_]
FZ = BOT + FB_; dorsal = pchip(*zip(*DF)); RC = 1.4 if A380 else .7
def fin_base(h): return LF + FL[0] + (FT[0]-FL[0])*h/FH, LF + FL[1] + (FT[1]-FL[1])*h/FH
def fin_sec(z):
    a, b = fin_base(z-FZ); return a, b-a
fr = []; top_h = DF[-1][0]
for h in [-.8, -.02, *np.linspace(.03, top_h, 14), *np.linspace(top_h, FH-RC, 14)[1:], *(FH - RC*np.linspace(1, 0, 9)[1:]**1.5)]:
    a, b = fin_base(h); ch = b-a; x = a
    if h < top_h: x = min(a, LF + dorsal(max(h, 0)))
    if h > FH-RC: x += RC*max(1-(FH-h)/RC, 0)**2.6
    pts = []
    for q, t in foil(.10 if h < FH-.01 else .05):   # the dorsal is a thin blade that swells into the fin
        X = x + q*(b-x); cf = (X-a)/ch
        thick = abs(foil_z(min(max(cf, 0), 1), .10, 0, True))*ch if cf > 0 else 0
        thin = .14*(1-np.exp(-(X-x)/.35)) if x < a else 0
        lim = max(thick, thin*(1 if cf < .3 else 0)) if x < a else abs(t)*(b-x)
        pts.append((X, np.sign(t)*lim, FZ+h))
    fr.append(pts)
loft("Fin", fr, WHITE)
def fin_line(p0, p1, w=.036):
    for s in (-1, 1):
        v = []
        for t in np.linspace(0, 1, 16):
            z = p0[0]+(p1[0]-p0[0])*t; k = p0[1]+(p1[1]-p0[1])*t; x, ch = fin_sec(z)
            q = (w/2, 0) if abs(p1[0]-p0[0]) > .1 else (0, w/2)
            for g in (1, -1):
                v.append((x+k*ch+g*q[0], s*(foil_z(k, .10, 0, True)*ch+.006), z+g*q[1]))
        ob = mesh("Rudder line", v, [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(15)], LINE, fix=False)
        if ob.data.polygons[3].normal.y*s < 0: ob.data.flip_normals()
R0, R1 = (FZ + (.35 if not A380 else .75), .69), (FZ+FH-(.30 if not A380 else .5), .67)
fin_line(R0, R1)
if A380: fin_line((FZ+5.0, .685), (FZ+5.001, .985))   # its rudder is split in two

# ---------------------------------------------------------------- engines
# position (y, z, intake x from the main gear), cowl profile, exhaust core and plug from the cowl's end, fan blades and chord, scarf
lip = lambda r: [(0, r), (.02, r+.05), (.08, r+.095), (.20, r+.14)]
POS, OUTER, CORE, PLUG, BLADES, CW, SCARF = {
    "CF6": (((7.94, 2.38, -9.49 if VARIANT == "a300-600" else -9.23),), lip(1.17) + [(.5, 1.38), (1.0, 1.425), (1.8, 1.44), (2.7, 1.40), (3.5, 1.29), (4.21, 1.14)],
            [(-1.3, .92), (-.2, .93), (.5, .84), (1.84, .52), (1.86, .49), (1.5, .47)], [(1.4, .36), (1.9, .32), (2.5, .14), (2.92, .001)], 38, .8, .14),
    "T700": (((9.37, 2.42, -10.77),), lip(1.28) + [(.6, 1.48), (1.37, 1.54), (2.3, 1.57), (3.1, 1.55), (4.5, 1.43), (5.6, 1.265), (7.32, .945)], None, None, 26, 1.35, .22),
    "T7000": (((9.47, 2.66, -11.0),), lip(1.50) + [(.6, 1.75), (1.4, 1.84), (2.3, 1.86), (3.6, 1.80), (4.7, 1.63), (5.57, 1.45)],
              [(-1.4, 1.02), (-.1, 1.02), (.30, .89), (.95, .75), (.97, .71), (.6, .69)], [(.5, .60), (.97, .58), (1.9, .27), (2.72, .001)], 20, 1.75, .22),
    "CFM": (((9.37, 2.45, -9.66), (19.27, 3.72, -3.09)), lip(.98) + [(.5, 1.165), (.94, 1.205), (1.8, 1.225), (2.7, 1.18), (3.94, 1.015), (5.69, .705)], None, None, 36, .72, .14),
    "T500": (((9.37, 2.44, -12.14), (19.27, 3.60, -5.51)), lip(1.29) + [(.6, 1.49), (1.64, 1.56), (2.5, 1.58), (3.31, 1.555), (4.2, 1.47), (5.0, 1.33)],
             [(-1.2, .98), (0, .98), (.6, .90), (1.41, .69), (1.43, .66), (1.0, .64)], [(.9, .54), (1.43, .50), (2.0, .27), (2.56, .001)], 26, 1.35, .20),
    "XWB": (((10.5, 2.74, -11.33),), lip(1.62) + [(.6, 1.86), (1.4, 1.95), (2.4, 1.97), (3.6, 1.91), (5.0, 1.70), (6.06, 1.47)],
            [(-1.5, 1.00), (-.1, 1.00), (.35, .88), (1.05, .68), (1.07, .64), (.7, .62)], [(.6, .56), (1.07, .54), (1.7, .29), (2.25, .001)], 22, 1.75, .24),
    "T900": (((14.8, 3.10, -11.35), (25.7, 4.30, -3.64)), lip(1.57) + [(.6, 1.80), (1.5, 1.91), (2.6, 1.94), (3.8, 1.88), (5.0, 1.70), (6.10, 1.49)],
             [(-1.5, 1.02), (-.1, 1.02), (.35, .92), (.95, .72), (.97, .68), (.6, .66)], [(.5, .60), (.97, .56), (1.7, .26), (2.27, .001)], 24, 1.65, .24),
}[ENG]
if WINGS == "A310": POS = ((7.685, *POS[0][1:]),)
of = pchip(*zip(*OUTER)); END = OUTER[-1][0]; IN = OUTER[0][1] - .06; RM = max(r for _, r in OUTER); GE = RM/1.25
NB = 5 if WEB else 9                           # points along a fan blade
def engine(EY, EZ, EX, s, L):
    cy = s*EY
    def e(name, prof, m, scarf=True, n=72):
        if WEB: n = 48
        rings = []
        for x, r in prof:                      # the intake leans forward at the top
            k = SCARF*max(1 - x/(END*.35), 0) if scarf else 0
            rings.append([(EX + SCARF + x - k*cos(t), cy + r*sin(t), EZ + r*cos(t)) for t in np.linspace(0, 2*pi, n, False)])
        return loft(name+" "+L, rings, m, caps=(False, False))
    F0 = .95*GE                                # fan face
    e("Inlet lip", [(.30, IN-.055), (.14, IN-.045), (.04, IN), (0, OUTER[0][1])] + [(x, of(x)) for x in (.01, .02, .045, .08, .13, .20)], METAL)
    e("Nacelle", [(x, of(x)) for x in np.linspace(.20, END, 40)], WHITE)
    e("Inlet duct", [(.30, IN-.055), (.6*GE, IN-.03), (F0, IN)], LINER)
    for x in ((1.37, 3.07, 5.6) if ENG == "T700" else (.94, 2.34, 3.94) if ENG == "CFM" else (END*.25, END*.58)):
        e("Cowl line", [(x-.016, of(x)+.005), (x+.016, of(x)+.005)], LINE)
    if CORE:
        e("Bypass nozzle", [(END, of(END)), (END, of(END)-.03), (END-.9, of(END)+.04), (END-1.5, of(END)+.03)], DARK)
        e("Core cowl", [(END+x, r) for x, r in CORE], METAL if ENG != "CF6" else DARK)
        e("Exhaust plug", [(END+x, r) for x, r in PLUG], DARK)
        e("Core back", [(END+CORE[-1][0], CORE[-1][1]), (END+CORE[-1][0], PLUG[0][1]-.05)], TYRE)
        e("Core back", [(END-1.1, of(END)+.02), (END-1.1, CORE[0][1]-.05)], TYRE)
    else:                                      # long cowl: core and bypass flows mix inside a single nozzle
        r = of(END)
        e("Bypass nozzle", [(END, r), (END, r-.03), (END-.9, r-.02), (END-1.4, r-.02), (END-1.4, .02)], DARK)
        e("Exhaust plug", [(END-1.4, r*.42), (END-.8, r*.34), (END-.25, .001)], DARK)
    e("Fan back", [(F0, IN), (F0+.35, IN), (F0+.35, .02)], TYRE)
    e("Spinner", [(x*GE, r*GE) for x, r in ((.45, .001), (.47, .05), (.60, .15), (.80, .25), (.98, .31))], FAN)
    v, f = [], []
    for b in range(BLADES):
        t0 = 2*pi*b/BLADES; base = len(v)
        for i, r in enumerate(np.linspace(.28*GE, IN-.015, NB)):
            u = i/(NB-1); tw = radians(25+38*u); half = (.15+.055*sin(pi*u))*CW
            for g in (-1, 1):
                t = t0 + .22*sin(u*2.2) + g*half*sin(tw)/r*.9
                v.append((EX+SCARF+F0+.05+g*min(half*cos(tw), .24), cy+r*sin(t), EZ+r*cos(t)))
        f += [(base+2*i, base+2*i+1, base+2*i+3, base+2*i+2) for i in range(NB-1)]
    mesh("Fan "+L, v, f, FAN, fix=False).modifiers.new("Thickness", "SOLIDIFY").thickness = .024
    # Pylon: a slim body from the cowl crown to beneath the wing
    xl, ch, W_ = le(EY), chord(EY), wz(EY); X0 = EX+SCARF; hw = .24*GE**.5
    low = W_ - .052*ch                         # lower surface of the wing
    Tz = lambda x: EZ + of(min(max(x-X0, .2), END))
    xe = X0 + END; core = EZ + (CORE[2][1]*.8 if CORE else of(END)*.6)
    P = [(X0+END*.20, -.12, .0, .10), (X0+END*.34, -.25, .13, .7)]
    P = [(x, Tz(x)+a, Tz(x)+b, hw*k) for x, a, b, k in P]
    zf = max(Tz(xl)+.12, W_-.02)           # top of the pylon where it meets the leading edge
    xm = (P[-1][0]+xl)/2
    P.append((xm, Tz(xm)-.4, max((P[-1][2]+zf)/2, Tz(xm)+.16), hw))
    P.append((xl+.02*ch, min(Tz(xl)-.4, low-.1), max(zf, W_), hw))
    xk = max(xe, xl+.10*ch)
    P.append((xk, core, W_, hw))
    P.append(((xk+xl+.72*ch)/2, (core+low)/2 - .05, low+.25, hw*.8))
    P.append((max(xl+.72*ch, xk+1.2), low-.02, low+.12, .03))
    x_, a_, b_, h_ = zip(*P); fa, fb, fh = pchip(x_, a_), pchip(x_, b_), pchip(x_, h_)
    pr = [[(x, cy+fh(x)*super_xy(t, 4)[0], (fa(x)+fb(x))/2+(fb(x)-fa(x))/2*super_xy(t, 4)[1]) for t in np.linspace(0, 2*pi, 28, False)]
          for x in np.linspace(x_[0], x_[-1], 26)]
    loft("Pylon "+L, pr, WHITE)
    for g in ((-1,) if not A380 else (-1, 1)): # nacelle strakes
        a = radians(48)*s*g
        vs = [(X0+x, cy+r*sin(a), EZ+r*cos(a)) for x, r in ((1.2*GE, of(1.2*GE)-.02), (2.3*GE, of(2.3*GE)-.02), (2.3*GE, of(2.3*GE)+.27*GE), (1.95*GE, of(1.95*GE)+.24*GE))]
        mesh("Strake "+L, vs, [(0, 1, 2, 3)], WHITE, fix=False).modifiers.new("T", "SOLIDIFY").thickness = .025
for i, (y, z, x) in enumerate(POS):
    for s, L in ((-1, "L"), (1, "R")): engine(y, z, MX+x, s, L+str(i+1))

# ---------------------------------------------------------------- landing gear
def wheel(x, y, r, w):
    prof = [(-w/2, r*.55), (-w/2, r*.86), (-w*.36, r*.97), (-w*.15, r), (w*.15, r), (w*.36, r*.97), (w/2, r*.86), (w/2, r*.55)]
    ring = lambda k, q: [(x+q*cos(t), y+k, r+q*sin(t)) for t in np.linspace(0, 2*pi, 28 if WEB else 40, False)]
    loft("Tyre", [ring(k, q) for k, q in prof], TYRE, caps=(False, False))
    loft("Wheel hub", [ring(k, q) for k, q in ((-w*.42, r*.12), (-w*.36, r*.3), (-w*.4, r*.57), (w*.4, r*.57), (w*.36, r*.3), (w*.42, r*.12))], METAL)
def plate(name, pts, th, m=WHITE):
    mesh(name, pts, [tuple(range(len(pts)))], m, smooth=False, fix=False).modifiers.new("T", "SOLIDIFY").thickness = th
B = BOT
def bogie(x, y, r, w, pair, axles, gap, ztop, lean=0., stay=None):
    """Bogie with pairs of wheels at y +- pair/2 on each axle, and its leg."""
    s = 1 if y >= 0 else -1; xa = [x + gap*(i-(axles-1)/2) for i in range(axles)]
    for a in xa:
        for d in (-pair/2, pair/2): wheel(a, y+d, r, w)
        tube("Main axle", (a, y-pair/2, r), (a, y+pair/2, r), .10, STRUT)
    if axles > 1: tube("Main beam", (xa[0], y, r), (xa[-1], y, r), .15, STRUT)
    zm = r + (ztop-r)*.45
    tube("Main oleo", (x, y, r), (x-.03, y, zm+.1), .13, METAL)
    tube("Main strut", (x-.03, y, zm), (x-.12, y+lean, ztop), .22, STRUT)
    if stay: tube("Main side stay", (x-.03, y, zm+.15), (x-.1, stay, ztop-.1), .09, STRUT)
NX, NR, NP = {"A345": (6.58, .53, .81), "A350": (4.63, .53, .75), "A380": (4.97, .64, 1.05)}.get(FAM, (6.67, .53, .71))
zb = bot(sqrt(NX))
for d in (-NP/2, NP/2): wheel(NX, d, NR, .30 if not A380 else .44)
tube("Nose axle", (NX, -NP/2, NR), (NX, NP/2, NR), .07, STRUT)
tube("Nose oleo", (NX, 0, NR), (NX-.04, 0, zb-.35), .09, METAL)
tube("Nose strut", (NX-.04, 0, zb-.55), (NX-.10, 0, zb+.4), .145, STRUT)
tube("Nose drag brace", (NX-.07, 0, zb-.4), (NX-1.3, 0, zb+.35), .07, STRUT)
for s in (-1, 1):
    plate("Nose gear door", [(NX-1.0, s*.46, zb+.35), (NX+.5, s*.46, zb+.25), (NX+.45, s*.54, zb-.55), (NX-.95, s*.54, zb-.45)], .035)
    if A380:
        bogie(MX, s*6.23, .71, .52, 1.55, 2, 1.70, wz(6.2)-.2, stay=s*4.0)            # wing gear
        bogie(36.85, s*2.63, .71, .52, 1.55, 3, 1.70, B+.3)                          # body gear
        plate("Main gear door", [(MX-.8, s*7.25, wz(7)-.10), (MX+.8, s*7.25, wz(7)-.10), (MX+.65, s*7.15, 1.75), (MX-.65, s*7.15, 1.75)], .05)
        for d in (-1, 1): plate("Main gear door", [(36.85-1.6, s*2.63+d*1.15, B-.35), (36.85+1.6, s*2.63+d*1.15, B-.35), (36.85+1.5, s*2.63+d*1.2, B-1.05), (36.85-1.5, s*2.63+d*1.2, B-1.05)], .04)
        continue
    MY = 4.80 if OLD else 5.30 if A350 else 5.34
    AX, GAP, PAIR, R = (2, 1.40, .93, .62) if OLD else (3, 1.45, 1.42, .67) if VARIANT == "a350-1000" else (2, 2.04, 1.74, .71) if A350 else (2, 1.98, 1.40, .69)
    zt = wz(MY) - .25
    bogie(MX, s*MY, R, .42 if OLD else .50, PAIR, AX, GAP, zt, stay=s*2.6)
    o = PAIR/2 - .28
    plate("Main gear door", [(MX-.55, s*(MY+.38), zt+.05), (MX+.60, s*(MY+.38), zt+.02), (MX+.50, s*(MY+.32), zt-1.55), (MX-.45, s*(MY+.32), zt-1.55)], .045)
if FAM == "A340": bogie(MX+.99, 0, .56, .42, .97, 1, 0, B+.2)                           # centre gear
if FAM == "A345": bogie(MX+.75, 0, .66, .48, 1.18, 2, 1.55, B+.2)
# Antennas
def blade(x, up, h=.30, y=0):
    z = fus(x, 0 if up else pi).z; k = 1 if up else -1
    plate("Antenna", [(x, y, z-.05*k), (x+.40, y, z-.05*k), (x+.44, y, z+h*k), (x+.24, y, z+h*k)], .035)
blade(8.6, True); blade(LF*.40, True); blade(9.2, False, .28); blade(CONE-.5, False, .26)
if A350 or VARIANT in ("a330-900neo", "a330-800neo", "a380-800"):                       # satellite antenna hump
    x0 = LF*.52; rr = []
    for u in np.linspace(0, 1, 16):
        g = max(1-abs(2*u-1)**3, 0)**.6
        rr.append([(x0+3.2*u, .62*(.1+.9*g)*super_xy(t, 2.4)[0], CROWN - .06 + .26*g*super_xy(t, 2.4)[1]) for t in np.linspace(0, 2*pi, 24, False)])
    loft("Antenna hump", rr, WHITE)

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
for s in [a+str(i+1) for i in range(len(POS)) for a in "LR"]:
    join("Engine "+s, [k+" "+s for k in ("Inlet lip", "Nacelle", "Inlet duct", "Bypass nozzle", "Cowl line", "Core cowl", "Exhaust plug", "Core back", "Fan back", "Spinner", "Fan", "Pylon", "Strake")])
for s in "LR":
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
SIZE = np.ptp(co[:, 0]); HT_ = co[:, 2].max(); SZ = HT_*.489; q = SIZE/37.57; XM = (co[:, 0].max()+co[:, 0].min())/2
side_cam = cam("Side", (XM, -150, SZ), (XM, 0, SZ), max(SIZE*1.012, HT_*2.62))
hero = cam("Hero", (-29*q, -35*q, 9.5*q), (17.6*q, -2.2*q, 4.2*q), None, 50)
rear = cam("Rear", (66*q, -36*q, 17*q), (20*q, 0, 4.4*q), None, 52)
face = cam("Front", (-90, 0, HT_*.55), (0, 0, HT_*.55), YT*2.25)
plan = cam("Plan", (XM, .001, 150), (XM, 0, 0), max(SIZE, YT*2)*1.05)
nose = cam("Nose", (-9*1.5, -13*1.5, CROWN), (4.2*1.5, -1.2, BOT+2.8), None, 50)
nose_side = cam("Nose side", (10, -60, BOT+HIGH/2), (10, 0, BOT+HIGH/2), 22)
nose_front = cam("Nose front", (-40, 0, BOT+HIGH/2), (0, 0, BOT+HIGH/2), HIGH*1.5)
EX, EY, EZ = MX+POS[0][2], POS[0][0], POS[0][1]
eng = cam("Engine", (EX-10, -EY-10, EZ+1.8), (EX+3.5, -EY, EZ+.3), None, 55)
tip = cam("Wingtip", (MX+4, -YT-15, wz(YT)+3), (MX+te_(YT)-1, -YT, wz(YT)+.4), None, 60)
gear_ = cam("Gear", (MX+17, -13, 2.4), (MX+.5, -.5, 2.6), None, 50)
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
