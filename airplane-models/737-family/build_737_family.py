"""Parametric Boeing 737, all generations. Units are metres; x runs nose -> tail, z=0 is the ground.
Run: blender -b --factory-startup -P build_737_family.py -- <variant> [outdir] [draft|final|web] [shot,shot,...]
Variants: 737-100 737-200 737-300 737-400 737-500 737-600 737-700 737-700c 737-800 737-900 737-900er
          737-max-7 737-max-8 737-max-9 737-max-10 (the 737-700ER looks the same as the 737-700)
"web" writes only boeing-<variant>.glb: fewer segments and Draco compression, for the game.
Dimensions are from Boeing's Airplane Characteristics for Airport Planning (D6-58325-6, D6-58325-7, D6-38A004).
"""
import bpy, sys, os
import numpy as np
from math import sin, cos, radians, pi, sqrt
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
VARIANT = argv.pop(0)
# generation, overall length, fuselage length, nose gear to main gear, height, overwing exits, wingtip
GEN, LEN, LF, WB, HT_, NEXIT, TIPS = {
    "737-100":    ("JT8D", 28.65, 27.61, 10.46, 11.23, 1, "plain"),
    "737-200":    ("JT8D", 30.53, 29.54, 11.38, 11.23, 1, "plain"),
    "737-300":    ("CL", 33.40, 32.18, 12.45, 11.13, 1, "plain"),
    "737-400":    ("CL", 36.40, 35.23, 14.27, 11.13, 2, "plain"),
    "737-500":    ("CL", 31.01, 29.79, 11.07, 11.13, 1, "plain"),
    "737-600":    ("NG", 31.24, 29.79, 11.23, 12.57, 1, "plain"),
    "737-700":    ("NG", 33.63, 32.18, 12.60, 12.57, 1, "blended"),
    "737-700c":   ("NG", 33.63, 32.18, 12.60, 12.57, 1, "plain"),
    "737-800":    ("NG", 39.47, 38.02, 15.60, 12.55, 2, "blended"),
    "737-900":    ("NG", 42.11, 40.67, 17.17, 12.55, 2, "plain"),
    "737-900er":  ("NG", 42.11, 40.67, 17.17, 12.55, 2, "blended"),
    "737-max-7":  ("MAX", 35.56, 35.20, 13.36, 12.30, 2, "split"),
    "737-max-8":  ("MAX", 39.47, 39.12, 15.60, 12.30, 2, "split"),
    "737-max-9":  ("MAX", 42.11, 41.76, 17.17, 12.30, 2, "split"),
    "737-max-10": ("MAX", 43.79, 43.43, 18.34, 12.30, 2, "split"),
}[VARIANT]
pick = lambda jt, cl, ng, mx: {"JT8D": jt, "CL": cl, "NG": ng, "MAX": mx}[GEN]
NX = pick(3.96, 4.01, 4.09, 4.09)
MX = NX + WB                                   # the wing, engines and exits are placed from the main gear
BOT = pick(1.12, 1.10, 1.26, 1.36)             # belly height; shapes below are measured up from it
CROWN = BOT + 4.01
PITCH = .508                                   # one cabin window per 20 in fuselage frame
AFTDOOR = LEN - pick(7.28, 7.35, 7.60, 7.60)
EXITS = [MX-3.00, MX-1.98] if NEXIT == 2 else [MX - pick(1.74, 1.86, 2.09, 0)]
MID = {"737-900er": [(MX+5.55, .68)], "737-max-9": [(MX+5.55, .68)], "737-max-10": [(MX+5.60, .80)]}.get(VARIANT, [])
# Windows left out where the air conditioning ducts rise to the ceiling
BLANK = {"JT8D": [], 1: [MX-4.75]}.get(GEN if GEN == "JT8D" else NEXIT, [MX-6.05, MX-5.03])
def cabin():
    first, last, a = 6.0, AFTDOOR - pick(.80, 1.0, 1.6, 1.6), EXITS[0]
    out = []
    for k in range(-60, 80):
        x = a + k*PITCH
        if not first <= x <= last or any(abs(x-e) < .30 for e in EXITS+BLANK): continue
        if any(abs(x-m) < w/2+.2 for m, w in MID): continue
        out.append(x)
    return out
CABIN = cabin()
OUT = os.path.abspath(argv[0] if argv else os.path.dirname(__file__))
FINAL = len(argv) > 1 and argv[1] == "final"
WEB = len(argv) > 1 and argv[1] == "web"
SHOTS = argv[2].split(",") if len(argv) > 2 else None   # e.g. "side,hero"; "none" only builds

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
root = bpy.data.objects.new("Boeing " + VARIANT.upper(), None)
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
#        x    top   bottom half-width, heights above the belly line
FUS = [(0,   1.42, 1.42, 0), (.03, 1.55, 1.27, .17), (.08, 1.61, 1.17, .28), (.30, 1.79, .95, .52), (.80, 2.09, .67, .84),
       (1.30, 2.375, .45, 1.07), (1.50, 2.56, .385, 1.15), (1.80, 2.86, .29, 1.265), (2.1, 3.09, .21, 1.365),
       (2.6, 3.35, .11, 1.50), (3.3, 3.57, .03, 1.635), (4.2, 3.73, 0, 1.755), (5.2, 3.84, 0, 1.83),
       (6.5, 3.94, 0, 1.87), (8.0, 4.01, 0, 1.88), (LF-12.7, 4.01, 0, 1.88)]
if GEN == "MAX":                               # longer, more pointed tail cone
    FUS += [(LF-10.5, 4.01, .13, 1.87), (LF-7, 4.0, .76, 1.68), (LF-5, 3.97, 1.35, 1.36), (LF-3, 3.89, 2.05, .93),
            (LF-1, 3.71, 2.72, .44), (LF, 3.52, 3.06, .20)]
else:
    FUS += [(LF-10.2, 4.01, .15, 1.865), (LF-7.2, 4.0, .69, 1.67), (LF-5.2, 3.98, 1.13, 1.38), (LF-3.2, 3.92, 1.64, 1.0),
            (LF-1.2, 3.76, 2.21, .56), (LF-.25, 3.52, 2.51, .33), (LF, 3.38, 2.62, .26)]
FUS = [(x, t+BOT, b+BOT, w) for x, t, b, w in FUS]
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

xs = np.concatenate([np.linspace(0.0, sqrt(8.0), 70)[1:]**2, np.linspace(8.4, LF-12.7, 20), np.linspace(LF-12.4, LF, 42)])
xs[0] = .002
if WEB: xs = np.concatenate([xs[:69:2], xs[69:]])
N = 72 if WEB else 96
loft("Fuselage", [[fus(x, t) for t in np.linspace(0, 2*pi, N, False)] for x in xs], WHITE)
c, h, w = sec(LF)
loft("APU exhaust", [[(x, k*w*sin(t), c + k*h*cos(t)) for t in np.linspace(0, 2*pi, 32, False)]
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
    if sum((pl.normal.dot(pl.center - Vector((pl.center.x + .3, 0, BOT+2))))*pl.area for pl in me.polygons) < 0:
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

S = lambda x, z: side(x, BOT+z)
for s, L in ((-1, "L"), (1, "R")):
    # The 737's six panes: a level upper edge and a lower edge that dips to a V behind the windscreen
    pane("Windscreen "+L, straight([front(1.33, .045), S(2.00, 2.33), S(2.19, 2.68), front(1.70, .045)], "front"), s)
    pane("Side window A "+L, straight([S(2.09, 2.31), S(2.53, 2.20), S(2.63, 2.665), S(2.28, 2.675)], "side"), s)
    pane("Side window B "+L, straight([S(2.63, 2.21), S(3.15, 2.39), S(3.13, 2.65), S(2.73, 2.665)], "side"), s)
    if GEN in ("JT8D", "CL"):                  # "eyebrow" windows, dropped from later aircraft
        pane("Eyebrow A "+L, straight([S(2.24, 2.80), S(2.50, 2.80), S(2.50, 2.99), S(2.36, 2.99)], "side"), s, .03)
        pane("Eyebrow B "+L, straight([S(2.57, 2.80), S(2.86, 2.80), S(2.78, 2.99), S(2.57, 2.99)], "side"), s, .03)
    for i, x in enumerate(CABIN + EXITS):
        patch(f"Window {L}{i:02d}", rect(x, BOT+2.47, .235, .345), s, GLASS, 3.2, n=20, rings=3)
    for x, z0, z1, w in [(5.0, 1.48, 3.31, .86), (AFTDOOR, 1.48, 3.31, .80)] + [(m, 1.50, 2.86, w) for m, w in MID]:
        outline(f"Door {L}{x:.0f}", x, BOT+z0, BOT+z1, w, s, .03)
        patch(f"Door window {L}{x:.0f}", rect(x, BOT+2.62, .15, .22), s, GLASS, 3, n=20, rings=3)
        patch(f"Door handle {L}{x:.0f}", rect(x+.1, BOT+2.25, .24, .07), s, LINE, 5, n=16, rings=2)
    for x in EXITS:
        outline(f"Overwing exit {L}{x:.0f}", x, BOT+1.93, BOT+2.88, .52, s, .028, 5)
    # Nose cone joint
    v = [fus(1.12+d, s*t, .004) for t in np.linspace(0, pi, 49) for d in (-.008, .008)]
    outward(mesh("Radome line "+L, v, [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(48)], LINE, fix=False))
if VARIANT == "737-700c":
    outline("Main deck cargo door", 7.75, BOT+1.50, BOT+3.62, 3.40, -1, .035)
# Lower cargo doors are on the right only
outline("Cargo door fwd", 8.5, BOT+.20, BOT+1.10, 1.22, 1)
outline("Cargo door aft", LEN-11.35, BOT+.36, BOT+1.18, 1.22, 1)

# Wing-body fairing
rings = []
for x in np.linspace(MX-5.6, MX+3.6, 44):
    u = (x-MX+1.4)/(4.2 if x < MX-1.4 else 5.0); g = max(1-abs(u)**2.8, 0)**.55
    rings.append([(x, (.6+1.36*g)*super_xy(t, 2.8)[0], BOT + .68 + (.25+.62*g)*super_xy(t, 2.8)[1])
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

# Planform from Boeing's three-views, x measured from the main gear: leading edge with a glove inboard of
# the engine, straight trailing edge out to the kink
LEP, TEP, ZR = pick(
    (((1.88, 4.90, 14.17), (-4.44, -2.28, 2.54)), ((1.88, 4.90, 14.17), (1.41, 1.41, 3.96)), .85),
    (((1.88, 4.90, 14.44), (-4.24, -1.70, 2.91)), ((1.88, 5.50, 14.44), (1.87, 1.87, 4.48)), .85),
    (((1.88, 4.95, 17.16), (-4.65, -2.16, 3.78)), ((1.88, 5.60, 17.16), (1.69, 1.69, 5.30)), .92),
    (((1.88, 4.95, 17.16), (-4.65, -2.16, 3.78)), ((1.88, 5.60, 17.16), (1.69, 1.69, 5.30)), .92))
DI = radians(6)
YT = {"plain": LEP[0][2], "blended": 16.52, "split": 16.55}[TIPS]
le = lambda y: MX + (float(np.interp(y, *LEP)) if y > 1.88 else LEP[1][0] - (1.88-y)*.82)
te = lambda y: MX + float(np.interp(y, *TEP))
chord = lambda y: te(y) - le(y)
wz = lambda y: BOT + ZR + (y-1.88)*np.tan(DI)
tcf = lambda y: float(np.interp(y, [1, 5.5, YT], [.145, .118, .105]))
ys = sorted({*np.linspace(1.0, LEP[0][1], 8), *np.linspace(LEP[0][1], YT, 18), TEP[0][1]})
st = [((le(y), y, wz(y)), chord(y), tcf(y), .012, DI) for y in ys]
if TIPS == "plain":                            # rounded leading corner
    st = [q for q in st if q[0][1] < YT-.75]
    for y in YT - .75*np.linspace(1, 0, 12)**1.6:
        k = .95*(1-(YT-y)/.75)**2.6
        st.append(((le(y)+k, y, wz(y)), chord(y)-k, tcf(y), .012, DI))
BLADE = len(st)
def winglets(s, L):
    root_ = st[-1]; x0, y0, z0 = root_[0]; c0 = root_[1]
    if TIPS == "blended":
        R, C1 = 1.25, radians(80); L1 = R*(C1-DI); L2 = (2.45 - R*(cos(DI)-cos(C1)))/sin(C1); LS = L1+L2; w = [root_]
        for q in [*np.linspace(0, L1, 13)[1:], *(L1 + L2*np.linspace(0, 1, 10)[1:])]:
            a = min(DI + q/R, C1); r = max(q-L1, 0); u = q/LS
            ch = c0 + (.62-c0)*u**.8
            if u > .93: ch *= 1 - .22*((u-.93)/.07)**2
            w.append(((x0 + .36*q + .115*q*q, y0 + R*(sin(a)-sin(DI)) + r*cos(C1), z0 + R*(cos(DI)-cos(a)) + r*sin(C1)), ch, .10, .008*(1-u), a))
        Surface(w).build("Winglet "+L, s, WHITE)
    elif TIPS == "split":
        up, lo = [root_], []
        for u in np.linspace(0, 1, 15)[1:]:
            a = DI + (radians(66)-DI)*min(u/.3, 1)**.7
            y = y0 + 1.41*(1-(1-u)**1.35); z = z0 + 2.10*u**1.3
            up.append(((x0 + 1.72*u, y, z), c0 + (.44-c0)*u**.72, .10, .006, a))
        for u in np.linspace(0, 1, 10):
            lo.append(((x0 + .42 + 1.10*u, y0 - .06 + 1.02*u, z0 + .01 - .80*u), 1.05 + (.36-1.05)*u**.8, .09, 0, radians(-38)))
        Surface(up).build("Winglet "+L, s, WHITE); Surface(lo).build("Winglet lower "+L, s, WHITE)
wing = Surface(st)

# Tailplane, x measured from the overall length: (leading, trailing) at the root and at the tip
HS, HA, HB, HC, HD = pick((5.485, -4.5, -1.50, -1.55, 0), (6.35, -5.4, -1.95, -1.95, 0), (7.175, -5.65, -2.30, -1.45, 0), (7.175, -5.65, -2.30, -1.45, 0))
hl = lambda y: LEN + HA + (HC-HA)*(y-1.2)/(HS-1.2)
ht = lambda y: LEN + HB + (HD-HB)*(y-.8)/(HS-.8)
hz = lambda y: BOT + 3.40 + y*np.tan(radians(7))
hs = [((hl(y), y, hz(y)), ht(y)-hl(y), .095, 0., radians(7)) for y in np.linspace(0, HS-.45, 12)]
for y in HS - .45*np.linspace(1, 0, 8)[1:]**1.6:
    k = .75*(1-(HS-y)/.45)**2.4
    hs.append(((hl(y)+k, y, hz(y)), ht(y)-hl(y)-k, .09, 0., radians(7)))
HT = Surface(hs)

for s, L in ((-1, "L"), (1, "R")):
    wing.build("Wing "+L, s, WING); winglets(s, L)
    K = TEP[0][1]; E = YT-.9
    wing.line("Slat line "+L, (5.6, .13), (E, .16), s)
    wing.line("Flap line in "+L, (2.1, .76), (K-.05, .70), s)
    wing.line("Flap line out "+L, (K+.05, .70), (YT*.745, .70), s)
    wing.line("Aileron line "+L, (YT*.755, .73), (E, .73), s)
    for y in (K, YT*.75, E): wing.line("Flap split "+L, (y, .71), (y+.001, .985), s, n=6)
    for a, b in ((2.9, 3.9), (K+.5, K+2.1), (K+2.2, K+3.8), (K+3.9, YT*.73)):
        wing.line("Spoiler "+L, (a, .585), (b, .585), s, .022, 8)
    # Flap-track fairings
    for y, ln in ((K+.15, 2.7), (YT*.50, 2.4), (YT*.665, 2.0)):
        ch = chord(y); x0 = le(y) + .52*ch; zz = wz(y) - .055*ch
        rr = [[(x0+u*ln, s*y + .14*sin(pi*u**.8)**.6*cos(t) if 0 < u < 1 else s*y,
                zz - .05 + .02*u + (.23*sin(pi*u**.8)**.6*sin(t) if 0 < u < 1 else 0))
               for t in np.linspace(0, 2*pi, 20, False)] for u in np.linspace(.0, 1, 22)]
        loft("Flap track fairing "+L, rr, WING, caps=(False, False))
    HT.build("Tailplane "+L, s, WING)
    HT.line("Elevator line "+L, (1.1, .70), (HS-.5, .68), s)

# Fin with the 737's dorsal fin ahead of it. Heights are above the crown
FH = HT_ - CROWN
FL, FT, DF = pick(
    ((-6.80, -1.95), (-1.85, -.30), ((0, -8.6), (.12, -8.0), (.35, -7.35), (.75, -6.6), (1.4, -5.85), (2.1, -5.12))),
    ((-7.45, -2.15), (-2.30, -.70), ((0, -10.0), (1.35, -6.55), (1.75, -5.92))),
    ((-7.67, -2.05), (-2.45, -.92), ((0, -10.6), (1.40, -6.95), (1.85, -6.22))),
    ((-7.72, -1.75), (-2.22, -.37), ((0, -10.8), (1.00, -7.60), (1.40, -6.92), (1.80, -6.34), (2.20, -5.86))))
dorsal = pchip(*zip(*DF))
def fin_base(h): return LEN + FL[0] + (FL[1]-FL[0])*h/FH, LEN + FT[0] + (FT[1]-FT[0])*h/FH
def fin_sec(z):
    h = z-CROWN; a, b = fin_base(h)
    return a, b-a
fr = []
top_h = DF[-1][0]
for h in [-.65, -.02, *np.linspace(.03, top_h, 14), *np.linspace(top_h, FH-.45, 14)[1:], *(FH - .45*np.linspace(1, 0, 9)[1:]**1.5)]:
    a, b = fin_base(h); ch = b-a; x = a
    if h < top_h: x = min(a, LEN + dorsal(max(h, 0)))
    if h > FH-.45: x += .52*(1-(FH-h)/.45)**2.6
    k = min((a-x)/1.6, 1) if x < a else 0      # the dorsal is a thin blade that swells into the fin
    pts = []
    for q, t in foil(.10 if h < FH-.01 else .05):
        X = x + q*(b-x)
        cf = (X-a)/ch
        thick = abs(foil_z(min(max(cf, 0), 1), .10, 0, True))*ch if cf > 0 else 0
        thin = .10*(1-np.exp(-(X-x)/.25)) if x < a else 0
        lim = max(thick, thin*(1 if cf < .3 else 0)) if x < a else abs(t)*(b-x)
        pts.append((X, np.sign(t)*lim, CROWN+h))
    fr.append(pts)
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
fin_line((CROWN+.35, .70), (HT_-.55, .67)); fin_line((HT_-.55, .67), (HT_-.549, .985))

# ---------------------------------------------------------------- engines
EY = 4.83
EX = MX - pick(3.90, 5.90, 6.35, 6.69)
EZ = pick(1.40, 1.45, 1.49, 1.65)
OUTER = pick(
    # JT8D: a slim tube slung straight under the wing, ending behind the trailing edge
    [(0, .585), (.02, .625), (.08, .665), (.25, .70), (.9, .74), (2.0, .76), (3.5, .74), (4.6, .65), (5.3, .55), (5.7, .48)],
    *[[(0, .87), (.02, .915), (.07, .955), (.18, .995), (.45, 1.045), (.9, 1.08), (1.5, 1.09), (2.2, 1.05), (2.8, .96), (3.2, .87)]]*2,
    [(0, .99), (.02, 1.035), (.07, 1.075), (.18, 1.115), (.45, 1.16), (.9, 1.19), (1.5, 1.20), (2.2, 1.165), (2.9, 1.07), (3.5, .95)])
SQUASH = pick(0, 1, 1, .35)                    # flat-bottomed cowls: the engine accessories sit at the sides
FLAT = pick(0, 1.45, 1.45, 1.3)
of = pchip(*zip(*OUTER)); END = OUTER[-1][0]; IN = (OUTER[0][1]-.055)/.955
CHEV = 18 if GEN == "MAX" else 0
def R_(name, prof, m, cy, sq=lambda x: 0, chev=False, L="", n=72, **k):
    if WEB and not chev: n = 48
    rings = []
    for i, (x, r) in enumerate(prof):
        q = SQUASH*sq(x); ring = []
        for j, t in enumerate(np.linspace(0, 2*pi, n, False)):
            a, b = sin(t), cos(t); X = x
            if b < 0: a, b = a*(1 + .45*q*b*b*abs(a)), b*(1 - .135*q)
            if chev: X -= .17*abs((j*CHEV/n) % 1 - .5)*2*max(0, (x-(END-.35))/.35)
            ring.append((EX+X, cy+r*a, EZ+r*b))
        rings.append(ring)
    return loft(name+" "+L, rings, m, caps=(False, False), **k)
outer_q = lambda x: float(np.interp(x, [0, FLAT, END], [1, 1, .12]))
inner_q = lambda x: float(np.interp(x, [0, .15, .85], [1, .9, 0]))
for s, L in ((-1, "L"), (1, "R")):
    cy = s*EY
    e = lambda name, prof, m, **k: R_(name, prof, m, cy, L=L, **k)
    e("Inlet lip", [(.22, .955*IN), (.10, .965*IN), (.03, .985*IN)], METAL, sq=inner_q)
    e("Inlet lip outer", [(.03, .985*IN), (0, OUTER[0][1])] + [(x, of(x)) for x in (.01, .02, .045, .07, .12, .18)], METAL, sq=lambda x: 1)
    e("Nacelle", [(x, of(x)) for x in np.linspace(.18, END, 40)], WHITE, sq=outer_q, chev=bool(CHEV))
    e("Inlet duct", [(.22, .955*IN), (.5, .965*IN), (.95, .99*IN)], LINER, sq=inner_q)
    for x in pick((.9, 4.55), (.75, 1.75), (.75, 1.75), (.85, 2.0)):
        e("Cowl line", [(x-.012, of(x)+.004), (x+.012, of(x)+.004)], LINE, sq=outer_q)
    if GEN == "JT8D":
        e("Bypass nozzle", [(END, of(END)), (END, of(END)-.02), (END-1.1, of(END)-.03), (END-1.1, .02)], DARK)
        e("Exhaust plug", [(END-1.1, .26), (END-.7, .20), (END-.35, .001)], DARK)
    else:
        G = pick(0, 0, 0, .3)
        e("Bypass nozzle", [(END, of(END)), (END, of(END)-.022), (END-.7, of(END)+.03), (END-1.2, of(END)+.04)], DARK, sq=lambda x: .12, chev=bool(CHEV))
        e("Core cowl", [(END-1.3, .62), (END-.3, .64), (END+.25+G/2, .57), (END+.80+G/2, .45), (END+.82+G/2, .42), (END+.6, .40)], METAL)
        e("Exhaust plug", [(END+.45, .30), (END+.9, .27), (END+1.35, .13), (END+1.62, .001)], DARK)
        e("Core back", [(END+.62, .42), (END+.62, .24)], TYRE)
    e("Fan back", [(.95, .99*IN), (1.25, .99*IN), (1.25, .02)], TYRE)
    e("Spinner", [(.52, .001), (.54, .04), (.66, .13), (.84, .21), (.98, .27)] if GEN != "JT8D" else [(.62, .001), (.64, .05), (.74, .11), (.98, .15)], FAN)
    BLADES = pick(30, 38, 24, 18); W = pick(.38, .5, .8, .95)
    v, f = [], []; r0 = pick(.13, .24, .24, .25)
    for b in range(BLADES):
        t0 = 2*pi*b/BLADES; base = len(v)
        for i, r in enumerate(np.linspace(r0, .975*IN, 9)):
            u = i/8; tw = radians(25+38*u); half = (.15+.055*sin(pi*u))*W
            for g in (-1, 1):
                t = t0 + .22*sin(u*2.2) + g*half*sin(tw)/r*.9
                v.append((EX+1.0+g*half*cos(tw), cy+r*sin(t), EZ+r*cos(t)))
        f += [(base+2*i, base+2*i+1, base+2*i+3, base+2*i+2) for i in range(8)]
    ob = mesh("Fan "+L, v, f, FAN, fix=False)
    ob.modifiers.new("Thickness", "SOLIDIFY").thickness = .018
    # Pylon: slim body from the cowl crown to beneath the wing
    T = EZ + max(r for _, r in OUTER); W_ = wz(EY); pr = []
    if GEN == "JT8D":
        P = ((.55, T-.16, T-.03, .03), (1.0, T-.2, W_-.02, .14), (1.7, T-.2, W_, .20), (3.4, T-.2, W_-.05, .20), (4.8, T-.35, W_-.10, .16), (5.9, T-.25, W_-.12, .03))
    else:
        P = ((1.5, T-.12, T, .03), (2.1, T-.2, T+.07, .10), (2.9, T-.4, max(T, W_)+.09, .16), (3.9, W_-.55, W_+.12, .18),
             (4.7, W_-.6, W_+.06, .18), (5.6, W_-.45, W_-.08, .15), (6.6, W_-.25, W_-.12, .03))
    for x, z0, z1, hw in P:
        pr.append([(EX+x, cy+hw*super_xy(t, 4)[0], (z0+z1)/2+(z1-z0)/2*super_xy(t, 4)[1]) for t in np.linspace(0, 2*pi, 28, False)])
    loft("Pylon "+L, pr, WHITE)
    if GEN != "JT8D":                          # nacelle strake, inboard
        a = radians(48)*(-s)
        vs = [(EX+x, cy+r*sin(a), EZ+r*cos(a)) for x, r in ((.95, of(.95)-.01), (1.9, of(1.9)-.01), (1.9, of(1.9)+.21), (1.6, of(1.6)+.18))]
        mesh("Strake "+L, vs, [(0, 1, 2, 3)], WHITE, fix=False).modifiers.new("T", "SOLIDIFY").thickness = .02

# ---------------------------------------------------------------- landing gear
def wheel(x, y, r, w):
    prof = [(-w/2, r*.55), (-w/2, r*.86), (-w*.36, r*.97), (-w*.15, r), (w*.15, r), (w*.36, r*.97), (w/2, r*.86), (w/2, r*.55)]
    ring = lambda k, q: [(x+q*cos(t), y+k, r+q*sin(t)) for t in np.linspace(0, 2*pi, 40, False)]
    loft("Tyre", [ring(k, q) for k, q in prof], TYRE, caps=(False, False))
    loft("Wheel hub", [ring(k, q) for k, q in ((-w*.42, r*.12), (-w*.36, r*.3), (-w*.4, r*.57), (w*.4, r*.57), (w*.36, r*.3), (w*.42, r*.12))], METAL)
def plate(name, pts, th, m=WHITE):
    mesh(name, pts, [tuple(range(len(pts)))], m, smooth=False, fix=False).modifiers.new("T", "SOLIDIFY").thickness = th
MY = pick(5.23, 5.23, 5.72, 5.72)/2
NR, MR = .345, pick(.51, .51, .565, .565)
B = BOT
for d in (-.2, .2): wheel(NX, d, NR, .20)
tube("Nose axle", (NX, -.25, NR), (NX, .25, NR), .045, STRUT)
tube("Nose oleo", (NX, 0, NR), (NX-.03, 0, B-.15), .06, METAL)
tube("Nose strut", (NX-.03, 0, B-.30), (NX-.08, 0, B+.35), .095, STRUT)
tube("Nose drag brace", (NX-.05, 0, B-.2), (NX-.95, 0, B+.3), .045, STRUT)
for s in (-1, 1):
    plate("Nose gear door", [(NX-1.35, s*.30, B+.10), (NX+.2, s*.30, B+.05), (NX+.18, s*.36, B-.30), (NX-1.30, s*.36, B-.24)], .03)
    for d in (-.43, .43): wheel(MX, s*MY+d, MR, .40)
    tube("Main axle", (MX, s*MY-.46, MR), (MX, s*MY+.46, MR), .08, STRUT)
    tube("Main oleo", (MX, s*MY, MR-.02), (MX-.02, s*MY, B+.1), .085, METAL)
    tube("Main strut", (MX-.02, s*MY, B-.1), (MX-.08, s*(MY+.02), B+.85), .13, STRUT)
    tube("Main side stay", (MX-.02, s*MY, B+.05), (MX-.08, s*1.4, B+.45), .06, STRUT)
    plate("Main gear door", [(MX-.30, s*(MY+.20), B+.80), (MX+.30, s*(MY+.20), B+.80), (MX+.22, s*(MY+.18), B-.12), (MX-.22, s*(MY+.18), B-.12)], .03)
# Antennas
def blade(x, up, h=.28, y=0):
    z = fus(x, 0 if up else pi).z; k = 1 if up else -1
    plate("Antenna", [(x, y, z-.05*k), (x+.36, y, z-.05*k), (x+.40, y, z+h*k), (x+.22, y, z+h*k)], .03)
blade(7.6, True, .26); blade(LF*.52, True, .30); blade(7.4, False, .30); blade(LF-11.6, False, .22)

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
    join("Engine "+s, [k+" "+s for k in ("Inlet lip", "Inlet lip outer", "Nacelle", "Inlet duct", "Bypass nozzle", "Cowl line", "Core cowl", "Exhaust plug", "Core back", "Fan back", "Spinner", "Fan", "Pylon", "Strake")])
    join("Wing assembly "+s, [k+" "+s for k in ("Wing", "Winglet", "Winglet lower", "Slat line", "Flap line in", "Flap line out", "Aileron line", "Flap split", "Spoiler", "Flap track fairing")])
    join("Tailplane assembly "+s, ["Tailplane "+s, "Elevator line "+s])
join("Fin assembly", ["Fin", "Rudder line"])
join("Fuselage assembly", ["Fuselage", "APU", "Windscreen", "Eyebrow", "Main deck", "Side window", "Window", "Door", "Overwing", "Cargo", "Belly", "Antenna", "Radome"])

if FINAL and (not SHOTS or "none" in SHOTS):
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, VARIANT + ".glb"), use_selection=True, export_apply=True)

if WEB:
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.export_scene.gltf(filepath=os.path.join(OUT, f"boeing-{VARIANT}.glb"), use_selection=True, export_apply=True,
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
SZ = HT_*.489; TOT = LEN-37.57
side_cam = cam("Side", (LEN/2, -80, SZ), (LEN/2, 0, SZ), max(LEN+.45, HT_*2.62))
hero = cam("Hero", (-29-TOT*.35, -35-TOT*.5, 9.5), (17.6+TOT*.45, -2.2, 4.2), None, 50)
rear = cam("Rear", (66+TOT, -36-TOT*.5, 17), (20+TOT/2, 0, 4.4), None, 52)
face = cam("Front", (-60, 0, 5), (0, 0, 5), 38)
plan = cam("Plan", (LEN/2, .001, 80), (LEN/2, 0, 0), max(LEN+1.5, 38))
nose = cam("Nose", (-9, -13, 5.2), (4.2, -1.2, 3.6), None, 50)
nose_side = cam("Nose side", (8.5, -60, 4), (8.5, 0, 4), 17.5)
nose_front = cam("Nose front", (-40, 0, 4), (0, 0, 4), 7)
eng = cam("Engine", (EX-7, -EY-7, EZ+1.2), (EX+2, -EY, EZ+.1), None, 60)
tip = cam("Wingtip", (MX+1, -30, BOT+5), (MX+4.5, -YT-.3, BOT+3.4), None, 95)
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
    shot(eng, VARIANT+"-engine.png", 720, 500); shot(tip, VARIANT+"-tip.png", 720, 500)
