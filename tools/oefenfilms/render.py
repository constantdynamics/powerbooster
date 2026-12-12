"""A small signed-distance renderer for exercise animations: a clothed figure, simple grey props, soft light and a
floor shadow.

The figure is built from rounded cones on a skeleton: the spine by forward kinematics, arms and legs either by joint
angles or by two-bone IK to a target (a hand on a knee, a foot flat on the floor). The renderer sphere-traces it with
numba, with soft shadows, ambient occlusion, a key, fill and rim light, and a lit floor under it. Every frame gives
colour, coverage and how dark the floor is, so it can be put on a stage (the phone) or left transparent (Tep).
"""
import math

import numpy as np
from numba import njit, prange

# ---------------------------------------------------------------- materials (sRGB albedo)
SKIN, SHIRT, PANTS, SHOE, HAIR, FLOOR, PROP = 0, 1, 2, 3, 4, 5, 6
ALBEDO_SRGB = np.array([
    [0.86, 0.63, 0.51],  # skin
    [0.20, 0.55, 0.60],  # shirt: teal, apart from the skin and the warm stage
    [0.36, 0.38, 0.44],  # trousers: slate
    [0.92, 0.91, 0.88],  # shoes
    [0.17, 0.12, 0.09],  # hair
    [0.34, 0.29, 0.25],  # floor
    [0.50, 0.50, 0.51],  # props: a neutral grey chair or wall
])
ALBEDO = ALBEDO_SRGB ** 2.2

THIGH, SHIN, UPPER_ARM, FOREARM = 0.43, 0.41, 0.29, 0.25


# ---------------------------------------------------------------- math helpers
def rx(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def ry(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def rz(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])


def norm(v):
    v = np.asarray(v, float)
    return v / np.linalg.norm(v)


def ik2(root, target, l1, l2, pole):
    """Two-bone IK: the middle joint and the end, bending towards pole."""
    root, target = np.asarray(root, float), np.asarray(target, float)
    d = target - root
    dist = np.linalg.norm(d)
    dirv = d / dist
    dist = min(max(dist, abs(l1 - l2) + 1e-3), l1 + l2 - 1e-4)
    a = (l1 * l1 - l2 * l2 + dist * dist) / (2 * dist)
    h = math.sqrt(max(l1 * l1 - a * a, 0.0))
    pole = np.asarray(pole, float)
    pp = pole - dirv * np.dot(pole, dirv)
    pp = pp / (np.linalg.norm(pp) + 1e-9)
    return root + dirv * a + pp * h, root + dirv * dist


# ---------------------------------------------------------------- the figure
class Figure:
    """Rounded cones (a, b, r1, r2, material, group) and rounded boxes (centre, half size, rotation, radius).
    Group 0 is the torso, blended softly; group 1 the limbs and head, blended a little; group 2 props, not blended."""

    def __init__(self):
        self.cones = []
        self.boxes = []

    def cone(self, a, b, r1, r2, mat, group=1):
        a, b = np.asarray(a, float), np.asarray(b, float)
        if np.linalg.norm(b - a) < 1e-4:
            b = a + np.array([0, 1e-3, 0])
        self.cones.append([a, b, r1, r2, mat, group])

    def box(self, centre, half, rot=None, radius=0.01):
        self.boxes.append([np.asarray(centre, float), np.asarray(half, float), np.eye(3) if rot is None else rot, radius])

    def turned(self, yaw):
        """The whole scene turned about the vertical axis through the origin."""
        R = ry(yaw)
        for c in self.cones:
            c[0], c[1] = R @ c[0], R @ c[1]
        for b in self.boxes:
            b[0], b[2] = R @ b[0], R @ b[2]

    def arrays(self):
        n = len(self.cones)
        A = np.zeros((n, 3)); B = np.zeros((n, 3)); R = np.zeros((n, 2)); M = np.zeros(n, np.int64); G = np.zeros(n, np.int64)
        for i, (a, b, r1, r2, m, g) in enumerate(self.cones):
            A[i], B[i], R[i], M[i], G[i] = a, b, (r1, r2), m, g
        k = len(self.boxes)
        BC = np.zeros((k, 3)); BH = np.zeros((k, 3)); BR = np.zeros((k, 9)); BW = np.zeros(k)
        for i, (c, h, rot, w) in enumerate(self.boxes):
            BC[i], BH[i], BR[i], BW[i] = c, h, rot.reshape(-1), w
        return A, B, R, M, G, BC, BH, BR, BW


def chair(f, z=0.0, seat=0.45):
    """A plain chair without wheels, its seat front edge at z + 0.16, facing +z."""
    f.box((0, seat - 0.02, z - 0.05), (0.22, 0.02, 0.21), radius=0.012)
    f.box((0, seat + 0.29, z - 0.245), (0.2, 0.14, 0.016), rot=rx(-0.1), radius=0.012)
    for x in (0.185, -0.185):
        for zz in (0.13, -0.225):
            f.cone((x, seat - 0.04, z + zz), (x, 0.0, z + zz), 0.016, 0.016, PROP, 2)
        f.cone((x, seat - 0.02, z - 0.235), (x, seat + 0.2, z - 0.262), 0.014, 0.014, PROP, 2)


def wall(f, z):
    """A wall across the scene whose face is at z, facing -z."""
    f.box((0, 1.15, z + 0.05), (1.4, 1.15, 0.05), radius=0.005)


FINGERS = (  # z across the palm (index nearest the thumb), length
    (0.026, 0.074), (0.009, 0.081), (-0.008, 0.076), (-0.024, 0.062),
)


def hand(f, wrist, Rw, sx, p, side):
    """A hand in the wrist frame Rw: fingers along -y, the palm facing -x*sx, the thumb on the +z side.
    With p['fingers'] the fingers are modelled (curl 0 open .. 1 fist, spread, and the thumb on a fingertip);
    without, a mitten, or a fist with p['fist_<side>']."""
    W = lambda x, y, z: wrist + Rw @ np.array([x, y, z])  # noqa: E731
    if not p.get('fingers'):
        if p.get(f'fist_{side}', 0) > 0.5:
            f.cone(W(0, -0.02, 0.004), W(-0.01 * sx, -0.075, 0.006), 0.034, 0.03, SKIN)
            f.cone(W(0.01 * sx, -0.035, 0.026), W(-0.01 * sx, -0.065, 0.03), 0.012, 0.011, SKIN)
        else:
            f.cone(W(0, -0.015, 0), W(0, -0.12, 0.012), 0.03, 0.023, SKIN)
            f.cone(W(0.022 * sx, -0.03, 0.02), W(0.026 * sx, -0.075, 0.035), 0.013, 0.011, SKIN)
        return
    curl = p.get(f'curl_{side}', 0.15)
    spread = p.get(f'spread_{side}', 0.2)
    for zz in (0.017, -0.015):
        f.cone(W(0, -0.012, zz * 0.8), W(0, -0.082, zz), 0.018, 0.016, SKIN)
    tips = []
    for i, (zz, ln) in enumerate(FINGERS):
        c = p.get(f'curl{i}_{side}', curl)
        fan = spread * 0.16 * (1.5 - i)
        base = W(0, -0.086, zz * (1 + spread * 0.3))
        d0 = Rw @ (rx(fan) @ rz(-c * 1.45 * sx) @ np.array([0, -1.0, 0]))
        mid = base + d0 * ln * 0.55
        d1 = Rw @ (rx(fan) @ rz(-c * 2.9 * sx) @ np.array([0, -1.0, 0]))
        tip = mid + d1 * ln * 0.45
        f.cone(base, mid, 0.0105, 0.0095, SKIN, 3)
        f.cone(mid, tip, 0.0095, 0.0085, SKIN, 3)
        tips.append(tip)
    tbase = W(-0.008 * sx, -0.026, 0.03)
    tap = p.get(f'tap_{side}')  # (finger index, 0..1 how far the thumb goes to its tip)
    rest = W(-0.02 * sx - curl * 0.03 * sx, -0.075 - curl * 0.01, 0.045 - curl * 0.03)
    target = rest
    if tap is not None:
        i, u = int(tap[0]), float(tap[1])
        tgt = tips[i] + Rw @ np.array([-0.006 * sx, 0.004, 0.0])
        target = rest * (1 - u) + tgt * u
    tmid, ttip = ik2(tbase, target, 0.04, 0.034, Rw @ np.array([0.5 * sx, -0.2, 1.0]))
    f.cone(tbase, tmid, 0.013, 0.011, SKIN, 3)
    f.cone(tmid, ttip, 0.011, 0.0095, SKIN, 3)


def desk(f, x=0.0, z=0.55, height=0.74, width=1.2, depth=0.7):
    """A desk: its top at height, centred on (x, z)."""
    f.box((x, height - 0.02, z), (width / 2, 0.02, depth / 2), radius=0.008)
    for dx in (width / 2 - 0.04, -(width / 2 - 0.04)):
        for dz in (depth / 2 - 0.04, -(depth / 2 - 0.04)):
            f.cone((x + dx, height - 0.04, z + dz), (x + dx, 0.0, z + dz), 0.02, 0.02, PROP, 2)


def wall_behind(f, z):
    """A wall behind the figure whose face is at z, facing +z."""
    f.box((0, 1.15, z - 0.05), (1.0, 1.15, 0.05), radius=0.005)


def stairs(f, z0=0.28, rise=0.18, run=0.27, n=8, shift=0.0, rail_x=0.5, width=0.95):
    """Stairs going up towards +z, the first nose at z0. shift (0..1) moves them one step down and back along their
    slope: a figure that climbs one step per loop then stays in place. A rail on the +x side, 0.85 above the noses."""
    z_end = z0 + n * run + 0.4
    for i in range(n):
        top = (i + 1 - shift) * rise
        front = z0 + (i - shift) * run
        if top <= 0.002:
            continue
        f.box((0, top / 2, (front + z_end) / 2), (width / 2, top / 2, (z_end - front) / 2), radius=0.006)
    k = rise / run
    za, zb = z0 - 0.5, z0 + n * run
    f.cone((rail_x, rise + 0.85 + (za - z0) * k, za), (rail_x, rise + 0.85 + (zb - z0) * k, zb), 0.022, 0.022, PROP, 2)


def build(p, props=()):
    """Builds the figure for pose p (a dict; angles in radians) and the props (functions taking the Figure).
    Returns (Figure, head frame, centre of the figure). Without p['root'] the figure stands on its lower foot."""
    f = Figure()
    J = {}
    yaw = p.get('yaw', 0.0)
    Rp = rx(p.get('pelvis_pitch', 0)) @ rz(p.get('pelvis_roll', 0)) @ ry(p.get('pelvis_yaw', 0))

    def legs(origin):
        out = {}
        for side, sx in (('l', 1), ('r', -1)):
            hip = origin + Rp @ np.array([0.09 * sx, -0.05, 0.0])
            ik = p.get(f'leg_ik_{side}')
            if ik is not None:
                knee, ankle = ik2(hip, ik[0], THIGH, SHIN, ik[1])
            else:
                Rt = Rp @ ry(p.get(f'hip_yaw_{side}', 0) * sx) @ rz(p.get(f'hip_abd_{side}', 0) * sx) @ rx(-p.get(f'hip_flex_{side}', 0))
                knee = hip + Rt @ np.array([0, -THIGH, 0])
                ankle = knee + Rt @ rx(p.get(f'knee_{side}', 0)) @ np.array([0, -SHIN, 0])
            out[side] = (hip, knee, ankle)
        return out

    if 'root' in p:
        root = np.asarray(p['root'], float).copy()
        lg = legs(root)
    else:
        root = np.array([p.get('x', 0.0), 0.0, p.get('z', 0.0)])
        lg = legs(root)
        root[1] = 0.072 - min(lg['l'][2][1], lg['r'][2][1]) + p.get('jump', 0.0)
        lg = legs(root)

    # Spine: lower (pelvis -> waist) and upper (waist -> neck base).
    half = lambda: rx(p.get('spine_pitch', 0) * 0.5) @ rz(p.get('spine_roll', 0) * 0.5) @ ry(p.get('spine_twist', 0) * 0.5)  # noqa: E731
    Rl = Rp @ half()
    waist = root + Rl @ np.array([0, 0.20, 0])
    Ru = Rl @ half()
    neck = waist + Ru @ np.array([0, 0.30, 0])
    J.update(root=root, waist=waist, neck=neck, R_pelvis=Rp, R_upper=Ru)

    # Torso: hips across, a centre column and two flanks running up to the armpits, blended (group 0).
    f.cone(root + Rp @ np.array([0.075, -0.035, -0.012]), root + Rp @ np.array([-0.075, -0.035, -0.012]), 0.118, 0.118, PANTS, 0)
    f.cone(root + Rl @ np.array([0, 0.06, 0.0]), waist + Ru @ np.array([0, 0.13, 0.012]), 0.102, 0.112, SHIRT, 0)
    f.cone(waist + Ru @ np.array([0, 0.13, 0.012]), neck + Ru @ np.array([0, -0.025, -0.012]), 0.112, 0.08, SHIRT, 0)
    for sx in (1, -1):
        f.cone(root + Rl @ np.array([0.062 * sx, 0.09, -0.005]), waist + Ru @ np.array([0.098 * sx, 0.17, -0.012]), 0.078, 0.086, SHIRT, 0)
    sh = {}
    for side, sx in (('l', 1), ('r', -1)):
        sh[side] = neck + Ru @ np.array([0.185 * sx, -0.045 + p.get(f'sh_up_{side}', 0), -0.012 + p.get(f'sh_fwd_{side}', 0)])
        f.cone(neck + Ru @ np.array([0.0, -0.01, -0.02]), sh[side], 0.062, 0.058, SHIRT, 0)

    # Neck and head.
    Rn = Ru @ rx(p.get('neck_pitch', 0)) @ ry(p.get('neck_yaw', 0)) @ rz(p.get('neck_roll', 0))
    head_base = neck + Rn @ np.array([0, 0.075, 0.005])
    f.cone(neck + Rn @ np.array([0, -0.02, -0.005]), head_base + Rn @ np.array([0, 0.02, 0]), 0.05, 0.046, SKIN)
    Rh = Rn @ rx(p.get('head_pitch', 0))
    hp = lambda x, y, z: head_base + Rh @ np.array([x, y, z])  # noqa: E731
    J.update(head_base=head_base, R_head=Rh)
    f.cone(hp(0, 0.056, 0.014), hp(0, 0.126, -0.012), 0.06, 0.084, SKIN)       # head: jaw to crown, one egg
    f.cone(hp(0, 0.118, -0.03), hp(0, 0.148, -0.026), 0.084, 0.09, HAIR)       # hair
    for sx in (1, -1):
        f.cone(hp(0.08 * sx, 0.104, -0.006), hp(0.083 * sx, 0.088, -0.012), 0.015, 0.012, SKIN)  # ears

    # Arms: by angles, or by IK to a wrist target with an elbow pole and a hand direction.
    for side, sx in (('l', 1), ('r', -1)):
        s = sh[side]
        J[f'sh_{side}'] = s
        ik = p.get(f'arm_ik_{side}')
        if ik is not None:
            elbow, wrist = ik2(s, ik[0], UPPER_ARM, FOREARM, ik[1])
            hdir = norm(p.get(f'hand_dir_{side}', wrist - elbow))
            # The palm faces -x*sx in the hand frame; palm_<side> says where it should face.
            palm = np.asarray(p.get(f'palm_{side}', (-sx, 0, 0)), float)
            yv = -hdir
            pn = palm - yv * np.dot(palm, yv)
            pn = pn / np.linalg.norm(pn) if np.linalg.norm(pn) > 1e-6 else np.array([-sx, 0.0, 0.0])
            xv = -sx * pn
            Rw = np.column_stack([xv, yv, np.cross(xv, yv)])
            ua = norm(elbow - s)
        else:
            Ra = Ru @ rz(p.get(f'sh_abd_{side}', 0) * sx) @ rx(-p.get(f'sh_flex_{side}', 0)) @ ry(p.get(f'sh_rot_{side}', 0) * sx)
            elbow = s + Ra @ np.array([0, -UPPER_ARM, 0])
            Rf = Ra @ rz(p.get(f'elbow_in_{side}', 0) * sx) @ rx(-p.get(f'elbow_{side}', 0))
            wrist = elbow + Rf @ np.array([0, -FOREARM, 0])
            Rw = Rf @ rx(-p.get(f'wrist_{side}', 0))
            ua = norm(elbow - s)
        f.cone(s + ua * -0.01, s + ua * 0.12, 0.057, 0.051, SHIRT)  # sleeve
        f.cone(s + ua * 0.09, elbow, 0.044, 0.037, SKIN)
        f.cone(elbow, wrist, 0.036, 0.027, SKIN)
        J[f'elbow_{side}'], J[f'wrist_{side}'], J[f'hand_R_{side}'] = elbow, wrist, Rw
        hand(f, wrist, Rw, sx, p, side)

    # Legs and shoes. Shoes stay flat on the floor unless a pose tilts them.
    for side, sx in (('l', 1), ('r', -1)):
        hip, knee, ankle = lg[side]
        J[f'hip_{side}'], J[f'knee_{side}'], J[f'ankle_{side}'] = hip, knee, ankle
        f.cone(hip + norm(hip - knee) * 0.03, knee, 0.086, 0.056, PANTS)
        f.cone(knee, ankle, 0.054, 0.038, PANTS)
        Rfoot = ry(p.get(f'toe_out_{side}', 0.12) * sx + p.get(f'foot_yaw_{side}', 0)) @ rx(p.get(f'foot_pitch_{side}', 0))
        f.cone(ankle + Rfoot @ np.array([0, -0.032, -0.045]), ankle + Rfoot @ np.array([0, -0.042, 0.15]), 0.04, 0.035, SHOE)

    if p.get('body_yaw'):
        f.turned(p['body_yaw'])  # the figure alone, turned on the spot (before the props go in)
    centre = np.mean([c[0] for c in f.cones] + [c[1] for c in f.cones], axis=0)
    for prop in props:
        if prop == 'stairs':  # stairs that move along with a climb in place
            stairs(f, shift=p.get('stairs_shift', 0.0))
        else:
            prop(f)
    f.turned(yaw)
    return f, J, ry(yaw) @ centre


# ---------------------------------------------------------------- distance field (numba)
@njit(cache=True, fastmath=True)
def sd_round_cone(px, py, pz, ax, ay, az, bx, by, bz, r1, r2):
    bax, bay, baz = bx - ax, by - ay, bz - az
    l2 = bax * bax + bay * bay + baz * baz
    rr = r1 - r2
    a2 = l2 - rr * rr
    il2 = 1.0 / l2
    pax, pay, paz = px - ax, py - ay, pz - az
    y = pax * bax + pay * bay + paz * baz
    z = y - l2
    qx, qy, qz = pax * l2 - bax * y, pay * l2 - bay * y, paz * l2 - baz * y
    x2 = qx * qx + qy * qy + qz * qz
    y2 = y * y * l2
    z2 = z * z * l2
    k = (1.0 if rr > 0 else -1.0) * rr * rr * x2
    if (1.0 if z > 0 else -1.0) * a2 * z2 > k:
        return math.sqrt(x2 + z2) * il2 - r2
    if (1.0 if y > 0 else -1.0) * a2 * y2 < k:
        return math.sqrt(x2 + y2) * il2 - r1
    return (math.sqrt(x2 * a2 * il2) + y * rr) * il2 - r1


@njit(cache=True, fastmath=True)
def sd_box(px, py, pz, BC, BH, BR, BW, i):
    dx, dy, dz = px - BC[i, 0], py - BC[i, 1], pz - BC[i, 2]
    # Into the box's frame: R^T (p - c).
    lx = BR[i, 0] * dx + BR[i, 3] * dy + BR[i, 6] * dz
    ly = BR[i, 1] * dx + BR[i, 4] * dy + BR[i, 7] * dz
    lz = BR[i, 2] * dx + BR[i, 5] * dy + BR[i, 8] * dz
    w = BW[i]
    qx = abs(lx) - BH[i, 0] + w
    qy = abs(ly) - BH[i, 1] + w
    qz = abs(lz) - BH[i, 2] + w
    ox, oy, oz = max(qx, 0.0), max(qy, 0.0), max(qz, 0.0)
    return math.sqrt(ox * ox + oy * oy + oz * oz) + min(max(qx, max(qy, qz)), 0.0) - w


@njit(cache=True, fastmath=True)
def smin(a, b, k):
    h = max(k - abs(a - b), 0.0) / k
    return min(a, b) - h * h * k * 0.25


@njit(cache=True, fastmath=True)
def scene(px, py, pz, A, B, R, G, BC, BH, BR, BW):
    dt = 1e9
    do = 1e9
    dh = 1e9
    dp = 1e9
    for i in range(A.shape[0]):
        d = sd_round_cone(px, py, pz, A[i, 0], A[i, 1], A[i, 2], B[i, 0], B[i, 1], B[i, 2], R[i, 0], R[i, 1])
        g = G[i]
        if g == 0:
            dt = smin(dt, d, 0.07)
        elif g == 1:
            do = smin(do, d, 0.02)
        elif g == 3:
            dh = min(dh, d)
        else:
            dp = min(dp, d)
    for i in range(BC.shape[0]):
        dp = min(dp, sd_box(px, py, pz, BC, BH, BR, BW, i))
    return min(smin(smin(dt, do, 0.03), dh, 0.008), dp)


@njit(cache=True, fastmath=True)
def material(px, py, pz, A, B, R, M, BC, BH, BR, BW):
    best = 1e9
    m = 0
    for i in range(A.shape[0]):
        d = sd_round_cone(px, py, pz, A[i, 0], A[i, 1], A[i, 2], B[i, 0], B[i, 1], B[i, 2], R[i, 0], R[i, 1])
        if d < best:
            best = d
            m = M[i]
    for i in range(BC.shape[0]):
        d = sd_box(px, py, pz, BC, BH, BR, BW, i)
        if d < best:
            best = d
            m = 6
    return m


@njit(cache=True, fastmath=True)
def soft_shadow(ox, oy, oz, dx, dy, dz, A, B, R, G, BC, BH, BR, BW, k, tmax):
    res = 1.0
    t = 0.02
    for _ in range(64):
        h = scene(ox + dx * t, oy + dy * t, oz + dz * t, A, B, R, G, BC, BH, BR, BW)
        res = min(res, k * h / t)
        t += min(max(h, 0.012), 0.2)
        if res < 0.002 or t > tmax:
            break
    return min(max(res, 0.0), 1.0)


@njit(cache=True, fastmath=True)
def ambient_occ(px, py, pz, nx, ny, nz, A, B, R, G, BC, BH, BR, BW):
    occ = 0.0
    sca = 1.0
    for i in range(5):
        h = 0.012 + 0.05 * i
        d = scene(px + nx * h, py + ny * h, pz + nz * h, A, B, R, G, BC, BH, BR, BW)
        occ += (h - d) * sca
        sca *= 0.8
    return min(max(1.0 - 2.2 * occ, 0.0), 1.0)


@njit(cache=True, fastmath=True)
def shade_pixel(ox, oy, oz, dx, dy, dz, A, B, R, M, G, BC, BH, BR, BW, albedo, light, bc, brad, pool_c, out):
    """out = (r, g, b, coverage, floor darkness)."""
    kx, ky, kz = light[0, 0], light[0, 1], light[0, 2]
    t_floor = -oy / dy if dy < -1e-6 else 1e9
    hit = False
    t = 0.0
    cx, cy, cz = ox - bc[0], oy - bc[1], oz - bc[2]
    bq = cx * dx + cy * dy + cz * dz
    cq = cx * cx + cy * cy + cz * cz - brad * brad
    disc = bq * bq - cq
    if disc > 0:
        sq = math.sqrt(disc)
        t = max(-bq - sq, 0.0)
        t1 = -bq + sq
        for _ in range(200):
            d = scene(ox + dx * t, oy + dy * t, oz + dz * t, A, B, R, G, BC, BH, BR, BW)
            if d < 0.0004 * t:
                hit = True
                break
            t += d
            if t > t1 or t > t_floor:
                break
    if hit and t < t_floor:
        px, py, pz = ox + dx * t, oy + dy * t, oz + dz * t
        e = 0.0008
        n1 = scene(px + e, py - e, pz - e, A, B, R, G, BC, BH, BR, BW)
        n2 = scene(px - e, py - e, pz + e, A, B, R, G, BC, BH, BR, BW)
        n3 = scene(px - e, py + e, pz - e, A, B, R, G, BC, BH, BR, BW)
        n4 = scene(px + e, py + e, pz + e, A, B, R, G, BC, BH, BR, BW)
        nx = n1 - n2 - n3 + n4
        ny = -n1 - n2 + n3 + n4
        nz = -n1 + n2 - n3 + n4
        nl = math.sqrt(nx * nx + ny * ny + nz * nz)
        nx, ny, nz = nx / nl, ny / nl, nz / nl
        m = material(px, py, pz, A, B, R, M, BC, BH, BR, BW)
        ar, ag, ab = albedo[m, 0], albedo[m, 1], albedo[m, 2]
        ao = ambient_occ(px, py, pz, nx, ny, nz, A, B, R, G, BC, BH, BR, BW)
        wrap = 0.25 if m == 0 else 0.1
        ndl = (nx * kx + ny * ky + nz * kz + wrap) / (1.0 + wrap)
        sh = 0.0
        if ndl > 0:
            sh = soft_shadow(px + nx * 0.002, py + ny * 0.002, pz + nz * 0.002, kx, ky, kz, A, B, R, G, BC, BH, BR, BW, 10.0, 3.0)
        key = max(ndl, 0.0) * sh
        fx, fy, fz = light[1, 0], light[1, 1], light[1, 2]
        fill = max(nx * fx + ny * fy + nz * fz, 0.0)
        rxx, ryy, rzz = light[2, 0], light[2, 1], light[2, 2]
        rim = max(nx * rxx + ny * ryy + nz * rzz, 0.0) ** 2
        vdn = -(nx * dx + ny * dy + nz * dz)
        rim *= (1.0 - max(vdn, 0.0)) ** 1.5 * 2.2
        if m == 6:
            rim *= 0.3
        sky = 0.55 + 0.45 * ny
        hx2, hy2, hz2 = kx - dx, ky - dy, kz - dz
        hl = math.sqrt(hx2 * hx2 + hy2 * hy2 + hz2 * hz2)
        spec = max((nx * hx2 + ny * hy2 + nz * hz2) / hl, 0.0) ** (28.0 if m == 0 else 14.0) * (0.12 if m == 0 else 0.05) * sh
        for c in range(3):
            a = ar if c == 0 else (ag if c == 1 else ab)
            out[c] = a * (key * light[3, c] + fill * light[4, c] + sky * 0.22 * ao) + rim * light[5, c] * ao * (0.5 + 0.5 * a) + spec * light[3, c]
        out[3] = 1.0
        out[4] = 0.0
        return
    if t_floor < 1e8:
        px, pz = ox + dx * t_floor, oz + dz * t_floor
        sh = soft_shadow(px, 0.001, pz, kx, ky, kz, A, B, R, G, BC, BH, BR, BW, 7.0, 3.0)
        dd = scene(px, 0.0, pz, A, B, R, G, BC, BH, BR, BW)
        ao = min(max(0.35 + 0.65 * dd / 0.18, 0.0), 1.0)
        ao = 0.6 + 0.4 * ao
        r2 = (px - pool_c[0]) ** 2 + (pz - pool_c[2]) ** 2
        pool = math.exp(-r2 / (2 * 1.05 * 1.05))
        lit = (0.25 + 0.75 * sh) * ao
        for c in range(3):
            out[c] = albedo[5, c] * lit * ky * light[3, c] * pool
        out[3] = 0.0
        out[4] = (1.0 - lit) * min(1.0, pool * 1.6)
        return
    out[0] = 0.0; out[1] = 0.0; out[2] = 0.0; out[3] = 0.0; out[4] = 0.0


@njit(parallel=True, cache=True, fastmath=True)
def render(W, H, cam, A, B, R, M, G, BC, BH, BR, BW, albedo, light, bc, brad, pool_c):
    img = np.zeros((H, W, 5))
    ox, oy, oz = cam[0, 0], cam[0, 1], cam[0, 2]
    for j in prange(H):
        out = np.zeros(5)
        for i in range(W):
            u = (2.0 * (i + 0.5) / W - 1.0) * cam[4, 0]
            v = (1.0 - 2.0 * (j + 0.5) / H) * cam[4, 1]
            dx = cam[1, 0] * u + cam[2, 0] * v + cam[3, 0]
            dy = cam[1, 1] * u + cam[2, 1] * v + cam[3, 1]
            dz = cam[1, 2] * u + cam[2, 2] * v + cam[3, 2]
            l = math.sqrt(dx * dx + dy * dy + dz * dz)
            shade_pixel(ox, oy, oz, dx / l, dy / l, dz / l, A, B, R, M, G, BC, BH, BR, BW, albedo, light, bc, brad, pool_c, out)
            for c in range(5):
                img[j, i, c] = out[c]
    return img


# ---------------------------------------------------------------- camera, lights, frames
def camera(pos, target, fov_deg, aspect):
    pos, target = np.asarray(pos, float), np.asarray(target, float)
    fwd = norm(target - pos)
    right = norm(np.cross(fwd, [0, 1, 0]))
    up = np.cross(right, fwd)
    th = math.tan(math.radians(fov_deg) / 2)
    cam = np.zeros((5, 3))
    cam[0], cam[1], cam[2], cam[3] = pos, right, up, fwd
    cam[4] = (th * aspect, th, 0)
    return cam


def lights():
    L = np.zeros((6, 3))
    L[0] = norm([-0.45, 1.0, 0.62])   # key
    L[1] = norm([0.9, 0.25, 0.5])     # fill
    L[2] = norm([-0.5, 0.45, -0.9])   # rim
    L[3] = [2.3, 2.12, 1.9]           # key colour
    L[4] = [0.28, 0.33, 0.42]         # fill colour
    L[5] = [1.0, 0.62, 0.32]          # rim colour (amber, the Power Booster glow)
    return L


def frame(pose, props, cam, W, H, ss=2):
    f, _, centre = build(pose, props)
    A, B, R, M, G, BC, BH, BR, BW = f.arrays()
    pts = [A - R[:, :1], B + R[:, 1:]] + ([BC - BH, BC + BH] if len(BC) else [])
    lo = np.minimum.reduce([q.min(0) for q in pts]) - 0.1
    hi = np.maximum.reduce([q.max(0) for q in pts]) + 0.1
    bc = (lo + hi) / 2
    brad = float(np.linalg.norm(hi - lo) / 2)
    img = render(W * ss, H * ss, cam, A, B, R, M, G, BC, BH, BR, BW, ALBEDO, lights(), bc, brad, centre)
    return img.reshape(H, ss, W, ss, 5).mean((1, 3))


def to_srgb8(lin):
    """Linear light to 8-bit sRGB, with a soft shoulder so highlights do not clip."""
    x = lin / (1.0 + lin * 0.18)
    return np.clip(np.power(np.clip(x, 0, None), 1 / 2.2) * 255 + 0.5, 0, 255).astype(np.uint8)


def stage(H, W):
    """The phone's backdrop: very dark warm brown, a soft glow behind the figure."""
    yy, xx = np.mgrid[0:H, 0:W]
    r = np.sqrt(((xx - W * 0.5) / W) ** 2 + ((yy - H * 0.5) / H) ** 2 * 0.8)
    mid = np.array([0x22, 0x1A, 0x15]) / 255.0
    edge = np.array([0x0F, 0x0B, 0x09]) / 255.0
    g = np.clip(r / 0.62, 0, 1)[..., None]
    return (mid * (1 - g) + edge * g) ** 2.2


def on_stage(img, bg):
    """The frame on the stage: RGB, 8-bit."""
    return to_srgb8(img[..., :3] + bg * (1 - img[..., 3:4]))


def transparent(img):
    """The frame without a backdrop: the figure and its props, and the shadow as see-through black. RGBA, 8-bit."""
    cov = img[..., 3:4]
    shadow = np.clip(img[..., 4:5] * 0.6, 0, 1) * (1 - cov)
    alpha = cov + shadow
    rgb = np.where(cov > 1e-4, img[..., :3] / np.maximum(cov, 1e-4), 0.0)
    # Colour where only shadow shows is black; where the figure's edge meets shadow, its colour weighted by coverage.
    rgb = rgb * cov / np.maximum(alpha, 1e-4)
    out = np.concatenate([to_srgb8(rgb), np.clip(alpha * 255 + 0.5, 0, 255).astype(np.uint8)], axis=-1)
    return out
