"""The exercises: for each a pose over time, a camera, props and the moment for the still.

Every exercise is a function returning dict(pose=f(t) -> pose dict, T=loop length in seconds, props=(...),
still=t of the still, cam=dict(pos, target, fov), yaw=turn of the whole scene).
"""
import math

import numpy as np

from render import THIGH, SHIN, build, chair, desk, ik2, stairs, wall, wall_behind  # noqa: F401


def joints(p, props=()):
    """Where the joints are for pose p (before the scene is turned)."""
    return build(p, props)[1]


# ---------------------------------------------------------------- timing helpers
def ease(x):
    x = min(max(x, 0.0), 1.0)
    return 0.5 - 0.5 * math.cos(math.pi * x)


def mix(a, b, u):
    if isinstance(a, (int, float)) and isinstance(b, (int, float)):
        return a * (1 - u) + b * u
    if isinstance(a, tuple) and len(a) == 2 and not isinstance(a[0], (int, float)):
        return tuple(mix(x, y, u) for x, y in zip(a, b))
    return np.asarray(a, float) * (1 - u) + np.asarray(b, float) * u


def keyed(keys):
    """Poses at times [(t, pose), ...], the last equal to the first for a clean loop; eased in between."""
    T = keys[-1][0]

    def at(t):
        t = t % T
        for i in range(len(keys) - 1):
            t0, p0 = keys[i]
            t1, p1 = keys[i + 1]
            if t0 <= t <= t1:
                break
        u = ease((t - t0) / (t1 - t0)) if t1 > t0 else 0.0
        out = {}
        for n in set(p0) | set(p1):
            a = p0[n] if n in p0 else neutral(n, p1)
            b = p1[n] if n in p1 else neutral(n, p0)
            out[n] = mix(a, b, u)
        return out
    return at, T


NEUTRAL = {'toe_out': 0.12, 'curl': 0.15, 'spread': 0.2}


def neutral(n, other):
    """What a pose that does not name n means by it: the rest value of an angle; for targets and directions,
    whatever the other pose has."""
    v = other[n]
    if isinstance(v, (int, float)):
        return NEUTRAL.get(n.rsplit('_', 1)[0], 0.0)
    return v


SWAP = {'l': 'r', 'r': 'l'}


def mirror(p):
    """The same pose for the other side: left and right swapped, x and turns about y and z negated."""
    out = {}
    for n, v in p.items():
        if n[-2:] in ('_l', '_r'):
            n = n[:-1] + SWAP[n[-1]]
        if n in ('spine_twist', 'spine_roll', 'neck_yaw', 'neck_roll', 'pelvis_roll', 'pelvis_yaw'):
            v = -v
        elif n.startswith(('arm_ik_', 'leg_ik_')):
            v = tuple(np.asarray(x, float) * [-1, 1, 1] for x in v)
        elif n.startswith(('hand_dir_', 'palm_')) or n == 'root':
            v = np.asarray(v, float) * [-1, 1, 1]
        out[n] = v
    return out


def merge(*ds):
    out = {}
    for d in ds:
        out.update(d)
    return out


# ---------------------------------------------------------------- shared poses
SEAT_ROOT = np.array([0.0, 0.60, -0.02])
FEET_SEATED = {'leg_ik_l': ((0.12, 0.072, 0.40), (0, 0.3, 1)), 'leg_ik_r': ((-0.12, 0.072, 0.40), (0, 0.3, 1))}
HANDS_ON_THIGHS = {
    'arm_ik_l': ((0.15, 0.62, 0.20), (1, -0.2, -0.6)), 'arm_ik_r': ((-0.15, 0.62, 0.20), (-1, -0.2, -0.6)),
    'hand_dir_l': (0.0, -0.35, 1.0), 'hand_dir_r': (0.0, -0.35, 1.0),
    'palm_l': (0, -1, 0), 'palm_r': (0, -1, 0),
}
SEATED = merge({'root': SEAT_ROOT, 'neck_pitch': 0.04}, FEET_SEATED, HANDS_ON_THIGHS)
ARMS_DOWN = {f'sh_abd_{s}': 0.12 for s in 'lr'} | {f'elbow_{s}': 0.15 for s in 'lr'} | {f'sh_flex_{s}': 0.04 for s in 'lr'}
STAND = merge({'neck_pitch': 0.04, 'spine_pitch': 0.02}, ARMS_DOWN)


def knee_of(p, side):  # noqa: D401
    """Where a knee is in pose p (legs by IK from the seated root)."""
    sx = 1 if side == 'l' else -1
    hip = np.asarray(p['root'], float) + np.array([0.09 * sx, -0.05, 0.0])
    knee, _ = ik2(hip, p[f'leg_ik_{side}'][0], THIGH, SHIN, p[f'leg_ik_{side}'][1])
    return knee


# ---------------------------------------------------------------- the exercises
EX = {}


def exercise(fn):
    EX[fn.__name__.replace('_', '-')] = fn
    return fn


@exercise
def spreidsprongen():
    def pose(t):
        t = (t / 1.2) % 1.0
        ph = (t * 2) % 1.0
        s = ease(min(ph / 0.8, 1.0)) if t < 0.5 else 1 - ease(min(ph / 0.8, 1.0))
        c = math.cos(4 * math.pi * (t - 0.2))
        air, land = max(0.0, c), max(0.0, -c)
        knee = 0.10 + 0.30 * land ** 1.5
        p = dict(jump=0.075 * air ** 0.8, spine_pitch=0.04 + 0.05 * land, neck_pitch=0.04)
        for side in 'lr':
            p.update({
                f'hip_abd_{side}': 0.05 + 0.30 * s, f'hip_flex_{side}': knee * 0.45, f'knee_{side}': knee,
                f'toe_out_{side}': 0.12 + 0.18 * s, f'foot_pitch_{side}': 0.25 * air,
                f'sh_abd_{side}': 0.13 + 2.83 * s, f'sh_flex_{side}': 0.10 + 0.12 * math.sin(math.pi * s),
                f'elbow_{side}': 0.18 + 0.12 * math.sin(math.pi * s), f'elbow_in_{side}': 0.42 * s, f'wrist_{side}': 0.1,
            })
        return p
    return dict(pose=pose, T=1.2, props=(), still=0.6,
                cam=dict(pos=(1.25, 1.55, 4.6), target=(0.0, 1.06, 0.0), fov=28))


@exercise
def nek_kantelen():
    base = merge(SEATED, {'neck_roll': 0.0})
    right = merge(base, {'neck_roll': 0.56, 'head_pitch': 0.03})
    left = mirror(right)
    keys = [(0, base), (1.0, right), (2.6, right), (3.4, base), (4.4, left), (6.0, left), (6.8, base)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(chair,), still=1.8,
                cam=dict(pos=(0.45, 1.3, 2.55), target=(0.0, 0.95, 0.0), fov=30))


@exercise
def schouders_rollen():
    def pose(t):
        phi = 2 * math.pi * (t / 2.2)
        p = dict(STAND)
        for side in 'lr':
            p[f'sh_up_{side}'] = 0.075 * (0.5 + 0.5 * math.sin(phi)) - 0.012
            p[f'sh_fwd_{side}'] = 0.06 * math.cos(phi)
        p['spine_pitch'] = 0.02 - 0.03 * math.cos(phi)
        return p
    return dict(pose=pose, T=2.2, props=(), still=0.55,
                cam=dict(pos=(2.3, 1.6, 1.05), target=(0.0, 1.22, 0.0), fov=28))


@exercise
def opstaan_en_gaan_zitten():
    feet = {'leg_ik_l': ((0.12, 0.072, 0.30), (0, 0.3, 1)), 'leg_ik_r': ((-0.12, 0.072, 0.30), (0, 0.3, 1))}
    arms = lambda flex, elbow: {f'sh_flex_{s}': flex for s in 'lr'} | {f'elbow_{s}': elbow for s in 'lr'} | {f'sh_abd_{s}': 0.12 for s in 'lr'}  # noqa: E731
    sit = merge({'root': SEAT_ROOT, 'pelvis_pitch': 0.0, 'spine_pitch': 0.0, 'neck_pitch': 0.04}, feet, arms(0.15, 0.95))
    lean = merge(sit, {'root': (0.0, 0.60, 0.04), 'pelvis_pitch': 0.42, 'spine_pitch': 0.25, 'neck_pitch': -0.25}, arms(1.25, 0.25))
    rise = merge(sit, {'root': (0.0, 0.80, 0.19), 'pelvis_pitch': 0.30, 'spine_pitch': 0.12, 'neck_pitch': -0.15}, arms(1.0, 0.3))
    stand = merge(sit, {'root': (0.0, 0.945, 0.26), 'pelvis_pitch': 0.0, 'spine_pitch': 0.02, 'neck_pitch': 0.04}, arms(0.08, 0.15))
    down1 = merge(rise, arms(1.1, 0.3))
    down2 = merge(lean, {'root': (0.0, 0.62, 0.02), 'pelvis_pitch': 0.32, 'spine_pitch': 0.18})
    keys = [(0, sit), (0.5, lean), (0.95, rise), (1.4, stand), (2.0, stand), (2.8, down1), (3.8, down2), (4.3, sit), (4.7, sit)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(chair,), still=0.75, yaw=1.0,
                cam=dict(pos=(0.7, 1.35, 3.9), target=(0.05, 0.85, 0.0), fov=30))


@exercise
def zittende_rugdraai():
    base = dict(SEATED)
    # Twist to the left: right hand on the left knee, left hand behind on the seat.
    kl = knee_of(base, 'l')
    twist = merge(base, {
        'spine_twist': 0.75, 'neck_yaw': 0.35, 'pelvis_yaw': 0.08,
        'arm_ik_r': (kl + np.array([0.02, 0.07, -0.02]), (-0.6, -0.6, 0.5)), 'hand_dir_r': (0.6, -0.5, 0.3), 'palm_r': (0, -1, 0),
        'arm_ik_l': ((0.14, 0.50, -0.20), (0.7, 0.2, -0.3)), 'hand_dir_l': (0.2, -0.4, -0.9), 'palm_l': (0, -1, 0),
    })
    reach = merge(base, {'spine_twist': 0.2, 'neck_yaw': 0.1,
                         'arm_ik_r': (kl + np.array([-0.05, 0.12, 0.02]), (-0.6, -0.4, 0.5)),
                         'arm_ik_l': ((0.22, 0.60, -0.08), (0.8, 0.1, -0.4))})
    keys = [(0, base), (0.5, reach), (1.2, twist), (2.8, twist), (3.4, reach), (3.8, base),
            (4.3, mirror(reach)), (5.0, mirror(twist)), (6.6, mirror(twist)), (7.2, mirror(reach)), (7.6, base)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(chair,), still=2.0,
                cam=dict(pos=(0.9, 1.55, 2.9), target=(0.0, 0.82, 0.0), fov=30))


@exercise
def kuit_rekken_aan_de_muur():
    wz = 0.58
    hands = {
        'arm_ik_l': ((0.21, 1.28, wz - 0.03), (0.8, -0.6, -0.2)), 'arm_ik_r': ((-0.21, 1.28, wz - 0.03), (-0.8, -0.6, -0.2)),
        'hand_dir_l': (0.05, 1.0, 0.0), 'hand_dir_r': (-0.05, 1.0, 0.0), 'palm_l': (0, 0, 1), 'palm_r': (0, 0, 1),
    }
    stand = merge({'root': (0.0, 0.955, 0.05), 'neck_pitch': 0.04,
                   'leg_ik_l': ((0.1, 0.072, 0.07), (0, 0, 1)), 'leg_ik_r': ((-0.1, 0.072, 0.07), (0, 0, 1))}, hands)
    lift = merge(stand, {'root': (0.0, 0.93, 0.0), 'leg_ik_r': ((-0.1, 0.17, -0.3), (0, -0.2, 1)), 'foot_pitch_r': 0.2})
    step = merge(stand, {'root': (0.0, 0.86, -0.09), 'pelvis_pitch': 0.12, 'spine_pitch': 0.1,
                         'leg_ik_l': ((0.1, 0.072, 0.12), (0, 0, 1)), 'leg_ik_r': ((-0.1, 0.072, -0.62), (0, 0, 1)), 'foot_pitch_r': 0.0})
    lean = merge(step, {'root': (0.0, 0.785, -0.125), 'pelvis_pitch': 0.3, 'spine_pitch': 0.14, 'neck_pitch': -0.05})
    keys = [(0, stand), (0.45, lift), (0.9, step), (1.7, lean), (3.7, lean), (4.4, step), (4.85, lift), (5.3, stand), (5.6, stand)]
    keys += [(5.6 + t, mirror(p)) for t, p in keys[1:]]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(lambda f: wall(f, wz + 0.02),), still=2.6, yaw=math.pi / 2,
                cam=dict(pos=(0.15, 1.35, 4.2), target=(-0.08, 0.88, 0.0), fov=30))


@exercise
def bruggetje():
    def lying(beta):
        d = np.array([0.0, -math.sin(beta), -math.cos(beta)])  # from the pelvis to the neck
        neck = np.array([0.0, 0.118, -0.5])
        return {
            'root': neck - 0.5 * d, 'pelvis_pitch': -math.pi / 2 - beta, 'neck_pitch': beta * 0.9 + 0.05,
            'leg_ik_l': ((0.11, 0.072, 0.40), (0, 1, 0.4)), 'leg_ik_r': ((-0.11, 0.072, 0.40), (0, 1, 0.4)),
            'arm_ik_l': ((0.27, 0.045, -0.06), (1, 0.4, 0)), 'arm_ik_r': ((-0.27, 0.045, -0.06), (-1, 0.4, 0)),
            'hand_dir_l': (0.05, 0, 1), 'hand_dir_r': (-0.05, 0, 1), 'palm_l': (0, -1, 0), 'palm_r': (0, -1, 0),
        }
    down, up = lying(0.085), lying(0.385)
    keys = [(0, down), (1.0, up), (2.6, up), (3.6, down), (4.0, down)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(), still=1.8, yaw=math.pi / 2,
                cam=dict(pos=(0.1, 1.25, 3.7), target=(-0.15, 0.32, 0.0), fov=30))




# ---------------------------------------------------------------- cameras and shared standing poses
CAM_STAND = dict(pos=(1.25, 1.55, 4.6), target=(0.0, 1.06, 0.0), fov=28)
CAM_STAND_UPPER = dict(pos=(0.6, 1.55, 2.45), target=(0.0, 1.3, 0.0), fov=30)
CAM_SEAT = dict(pos=(0.9, 1.55, 2.9), target=(0.0, 0.82, 0.0), fov=30)
CAM_SEAT_UPPER = dict(pos=(0.45, 1.3, 2.55), target=(0.0, 0.95, 0.0), fov=30)
CAM_SIDE = dict(pos=(0.15, 1.35, 4.2), target=(-0.05, 0.9, 0.0), fov=30)        # with yaw pi/2: facing right
CAM_SIDE_SEAT = dict(pos=(0.25, 1.2, 3.1), target=(0.05, 0.75, 0.0), fov=30)
CAM_FLOOR = dict(pos=(0.1, 1.25, 3.7), target=(-0.15, 0.32, 0.0), fov=30)      # with yaw pi/2
SIDE = math.pi / 2

HANG_IK = {
    'arm_ik_l': ((0.24, 0.87, 0.03), (0.2, 0, -1)), 'arm_ik_r': ((-0.24, 0.87, 0.03), (-0.2, 0, -1)),
    'hand_dir_l': (0.02, -1, 0.1), 'hand_dir_r': (-0.02, -1, 0.1), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0),
}


def feet(l=(0.1, 0.05), r=(-0.1, 0.05), pole=(0, 0, 1), yl=0.072, yr=0.072):
    return {'leg_ik_l': ((l[0], yl, l[1]), pole), 'leg_ik_r': ((r[0], yr, r[1]), pole)}


STAND_IK = merge({'root': (0.0, 0.955, 0.05), 'neck_pitch': 0.04, 'spine_pitch': 0.02}, feet(), HANG_IK)


def hold(base, moved, t_in, t_hold, t_out, rest=0.4):
    """base -> moved in t_in, held for t_hold, back in t_out, a short rest: keys for keyed()."""
    return [(0, base), (t_in, moved), (t_in + t_hold, moved), (t_in + t_hold + t_out, base), (t_in + t_hold + t_out + rest, base)]


def both_sides(keys):
    """The keys, then the same mirrored: for exercises per side."""
    T = keys[-1][0]
    return keys + [(T + t, mirror(p)) for t, p in keys[1:]]


# ---------------------------------------------------------------- neck and shoulders
@exercise
def kin_intrekken():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.03)})
    tuck = merge(base, {'neck_pitch': -0.5, 'head_pitch': 0.56})
    pose, T = keyed(hold(base, tuck, 0.6, 1.2, 0.6))
    return dict(pose=pose, T=T, props=(chair,), still=1.2, yaw=SIDE,
                cam=dict(pos=(0.38, 1.38, 1.7), target=(0.1, 1.2, 0.0), fov=26))


@exercise
def schouderbladen_knijpen():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.05)})
    squeeze = merge(base, {'sh_fwd_l': -0.095, 'sh_fwd_r': -0.095, 'sh_up_l': -0.02, 'sh_up_r': -0.02,
                           'spine_pitch': -0.1, 'neck_pitch': 0.0})
    pose, T = keyed(hold(base, squeeze, 0.7, 1.5, 0.6))
    return dict(pose=pose, T=T, props=(chair,), still=1.4, yaw=SIDE,
                cam=dict(pos=(0.35, 1.45, 2.3), target=(0.0, 1.05, 0.0), fov=28))


@exercise
def over_je_schouder_kijken():
    base = dict(SEATED)
    right = merge(base, {'neck_yaw': -1.0, 'spine_twist': -0.12})
    pose, T = keyed(both_sides(hold(base, right, 0.9, 1.2, 0.8, 0.1)))
    return dict(pose=pose, T=T, props=(chair,), still=1.5, cam=CAM_SEAT_UPPER)


@exercise
def zijkant_nek_rekken():
    base = dict(SEATED)
    grip = merge(base, {'arm_ik_r': ((-0.25, 0.46, 0.02), (-0.3, 0, -1)), 'hand_dir_r': (0, -1, 0.2), 'palm_r': (1, 0, 0),
                        'neck_roll': -0.5, 'head_pitch': 0.22})
    j = joints(grip)
    on_head = j['head_base'] + j['R_head'] @ np.array([-0.015, 0.25, 0.0])
    tilt = merge(grip, {'arm_ik_l': (on_head, (1, 0.6, 0.2)), 'hand_dir_l': tuple(j['R_head'] @ np.array([-1, -0.7, 0.1])),
                        'palm_l': tuple(j['R_head'] @ np.array([0, -1, 0]))})
    keys = [(0, base), (0.7, grip), (1.4, tilt), (3.0, tilt), (3.6, grip), (4.1, base), (4.3, base)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(chair,), still=2.2, cam=CAM_SEAT_UPPER)


@exercise
def arm_voor_je_borst_rekken():
    base = dict(STAND_IK)
    fwd = merge(base, {'arm_ik_r': ((-0.18, 1.36, 0.55), (0, -1, 0)), 'hand_dir_r': (0, 0, 1), 'palm_r': (1, 0, 0)})
    across = merge(base, {'arm_ik_r': ((0.30, 1.33, 0.22), (0, -1, 0.2)), 'hand_dir_r': (1, 0, -0.15), 'palm_r': (0, 0, -1)})
    j = joints(across)
    press = merge(across, {'arm_ik_l': (j['elbow_r'] + np.array([0.04, 0.0, 0.075]), (1, -1, 0.2)),
                           'hand_dir_l': (-0.8, 0.0, -0.6), 'palm_l': (0, 0, -1)})
    keys = [(0, base), (0.6, fwd), (1.2, across), (1.6, press), (3.2, press), (3.6, across), (4.2, base), (4.4, base)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(), still=2.4,
                cam=dict(pos=(0.9, 1.6, 2.7), target=(0.0, 1.25, 0.0), fov=30))


@exercise
def armen_langs_de_muur():
    base = merge({'root': (0.0, 0.935, -0.05), 'neck_pitch': 0.0}, feet((0.11, 0.12), (-0.11, 0.12)))
    u = merge(base, {'arm_ik_l': ((0.47, 1.63, -0.12), (1, -1, 0)), 'arm_ik_r': ((-0.47, 1.63, -0.12), (-1, -1, 0)),
                     'hand_dir_l': (0, 1, 0), 'hand_dir_r': (0, 1, 0), 'palm_l': (0, 0, 1), 'palm_r': (0, 0, 1)})
    up = merge(u, {'arm_ik_l': ((0.30, 2.0, -0.12), (1, -0.3, 0)), 'arm_ik_r': ((-0.30, 2.0, -0.12), (-1, -0.3, 0))})
    pose, T = keyed([(0, u), (1.3, up), (1.7, up), (3.0, u), (3.3, u)])
    return dict(pose=pose, T=T, props=(lambda f: wall_behind(f, -0.17),), still=1.5,
                cam=dict(pos=(0.8, 1.45, 3.5), target=(0.0, 1.15, 0.0), fov=30))


@exercise
def grote_armcirkels():
    def pose(t):
        phi = 2 * math.pi * (t / 1.4)
        p = dict(STAND)
        for s in 'lr':
            p[f'sh_abd_{s}'] = 1.45 + 0.5 * math.cos(phi)
            p[f'sh_flex_{s}'] = 0.5 * math.sin(phi)
            p[f'elbow_{s}'] = 0.05
        return p
    return dict(pose=pose, T=1.4, props=(), still=0.35,
                cam=dict(pos=(2.2, 1.6, 3.8), target=(0.0, 1.2, 0.0), fov=30))


@exercise
def schouders_op_en_loslaten():
    base = dict(STAND)
    up = merge(base, {'sh_up_l': 0.085, 'sh_up_r': 0.085, 'neck_pitch': 0.0})
    pose, T = keyed([(0, base), (0.7, up), (1.7, up), (1.9, base), (2.6, base)])
    return dict(pose=pose, T=T, props=(), still=1.2, cam=CAM_STAND_UPPER)


# ---------------------------------------------------------------- arms and wrists
CAM_HANDS = dict(pos=(1.3, 1.55, 1.75), target=(0.0, 1.22, 0.3), fov=30)


@exercise
def polsen_en_onderarmen_rekken():
    base = merge(STAND_IK, {'fingers': 1, 'curl_l': 0.25, 'curl_r': 0.25})
    reach = merge(base, {'arm_ik_r': ((-0.16, 1.33, 0.58), (0, -1, -0.2)), 'hand_dir_r': (0, 0, 1), 'palm_r': (0, -1, 0), 'curl_r': 0.05})
    down = merge(reach, {'hand_dir_r': (0, -1, 0.2), 'palm_r': (0, 0, -1)})
    j = joints(down)
    w = j['wrist_r']
    press = merge(down, {'arm_ik_l': (w + np.array([0.11, -0.03, 0.09]), (1, -1, 0)), 'hand_dir_l': (-1, -0.35, 0.05),
                         'palm_l': (0, 0, -1), 'curl_l': 0.1})
    up = merge(reach, {'hand_dir_r': (0, -1, 0.15), 'palm_r': (0, 0, 1)})
    pull = merge(up, {'arm_ik_l': (w + np.array([0.08, -0.1, 0.12]), (1, -1, 0)), 'hand_dir_l': (-1, -0.2, 0.0),
                      'palm_l': (0, 0, -1), 'curl_l': 0.45})
    keys = [(0, base), (0.7, reach), (1.2, down), (1.6, press), (2.8, press), (3.2, reach), (3.7, up), (4.1, pull),
            (5.3, pull), (5.7, reach), (6.3, base), (6.5, base)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(), still=2.2, cam=CAM_HANDS)


@exercise
def polsen_draaien():
    def pose(t):
        phi = 2 * math.pi * (t / 1.2)
        p = merge(STAND_IK, {'fingers': 1, 'curl_l': 1.0, 'curl_r': 1.0, 'spread_l': 0.0, 'spread_r': 0.0})
        for s, sx in (('l', 1), ('r', -1)):
            p[f'arm_ik_{s}'] = ((0.2 * sx, 1.08, 0.3), (0.3 * sx, -0.2, -1))
            p[f'hand_dir_{s}'] = tuple(norm3((0.55 * sx * math.sin(phi), 0.55 * math.cos(phi), 1.0)))
            p[f'palm_{s}'] = (0, -1, 0)
        return p
    return dict(pose=pose, T=2.4, props=(), still=0.3, cam=CAM_HANDS)


def norm3(v):
    v = np.asarray(v, float)
    return v / np.linalg.norm(v)


@exercise
def vuist_en_vingers_spreiden():
    base = merge(STAND_IK, {
        'fingers': 1, 'arm_ik_l': ((0.17, 1.22, 0.36), (0.5, -1, -0.3)), 'arm_ik_r': ((-0.17, 1.22, 0.36), (-0.5, -1, -0.3)),
        'hand_dir_l': (0.1, 1, 0.15), 'hand_dir_r': (-0.1, 1, 0.15), 'palm_l': (0, 0, 1), 'palm_r': (0, 0, 1)})
    fist = merge(base, {'curl_l': 1.0, 'curl_r': 1.0, 'spread_l': 0.0, 'spread_r': 0.0})
    open_ = merge(base, {'curl_l': -0.05, 'curl_r': -0.05, 'spread_l': 1.0, 'spread_r': 1.0})
    pose, T = keyed([(0, open_), (0.35, fist), (0.6, fist), (0.95, open_), (1.2, open_)])
    return dict(pose=pose, T=T, props=(), still=0.0,
                cam=dict(pos=(0.3, 1.4, 1.75), target=(0.0, 1.22, 0.3), fov=32))


@exercise
def vingertoppen_tikken():
    order = [0, 1, 2, 3, 3, 2, 1, 0]
    base = merge(SEATED, {
        'fingers': 1, 'curl_l': 0.12, 'curl_r': 0.12,
        'arm_ik_l': ((0.15, 0.645, 0.2), (1, 0, -0.6)), 'arm_ik_r': ((-0.15, 0.645, 0.2), (-1, 0, -0.6)),
        'hand_dir_l': (0, -0.05, 1), 'hand_dir_r': (0, -0.05, 1), 'palm_l': (0, 1, 0), 'palm_r': (0, 1, 0)})

    def pose(t):
        k = int(t / 0.35) % len(order)
        u = math.sin(math.pi * ((t / 0.35) % 1.0))
        p = dict(base)
        for s in 'lr':
            p[f'tap_{s}'] = (order[k], u)
            p[f'curl{order[k]}_{s}'] = 0.12 + 0.3 * u
        return p
    return dict(pose=pose, T=0.35 * len(order), props=(chair,), still=0.17,
                cam=dict(pos=(-0.3, 1.08, 0.8), target=(-0.15, 0.66, 0.27), fov=30))


@exercise
def handpalmen_tegen_elkaar():
    base = merge(SEATED, {'fingers': 1, 'curl_l': 0.05, 'curl_r': 0.05, 'spread_l': 0.1, 'spread_r': 0.1})
    together = merge(base, {
        'arm_ik_l': ((0.045, 0.94, 0.25), (1, -0.4, 0)), 'arm_ik_r': ((-0.045, 0.94, 0.25), (-1, -0.4, 0)),
        'hand_dir_l': (-0.05, 1, 0.1), 'hand_dir_r': (0.05, 1, 0.1), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0)})
    press = merge(together, {'arm_ik_l': ((0.038, 0.95, 0.25), (1, -0.15, 0)), 'arm_ik_r': ((-0.038, 0.95, 0.25), (-1, -0.15, 0)),
                             'sh_up_l': 0.012, 'sh_up_r': 0.012})
    loose = merge(base, {'arm_ik_l': ((0.2, 0.98, 0.33), (1, -0.5, -0.5)), 'arm_ik_r': ((-0.2, 0.98, 0.33), (-1, -0.5, -0.5)),
                         'hand_dir_l': (0, -1, 0.5), 'hand_dir_r': (0, -1, 0.5), 'palm_l': (0, 0, -1), 'palm_r': (0, 0, -1)})
    shake = merge(loose, {'hand_dir_l': (0, -0.3, 1), 'hand_dir_r': (0, -0.3, 1)})
    keys = [(0, base), (0.6, together), (0.9, press), (2.3, press), (2.6, together), (3.0, loose), (3.15, shake), (3.3, loose),
            (3.45, shake), (3.6, loose), (3.75, shake), (3.9, loose), (4.4, base)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(chair,), still=1.5,
                cam=dict(pos=(0.9, 1.45, 2.2), target=(0.0, 1.0, 0.1), fov=30))


@exercise
def onder_je_bureau_duwen():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.0), 'arm_ik_l': ((0.2, 0.62, 0.30), (1, -0.6, -0.5)),
                          'arm_ik_r': ((-0.2, 0.62, 0.30), (-1, -0.6, -0.5)), 'hand_dir_l': (0, 0.05, 1), 'hand_dir_r': (0, 0.05, 1),
                          'palm_l': (0, 1, 0), 'palm_r': (0, 1, 0)})
    push = merge(base, {'arm_ik_l': ((0.2, 0.665, 0.31), (1, -0.6, -0.5)), 'arm_ik_r': ((-0.2, 0.665, 0.31), (-1, -0.6, -0.5)),
                        'sh_up_l': 0.02, 'sh_up_r': 0.02, 'spine_pitch': -0.03})
    pose, T = keyed(hold(base, push, 0.5, 1.8, 0.4, 0.8))
    return dict(pose=pose, T=T, props=(chair, lambda f: desk(f, z=0.52)), still=1.2,
                cam=dict(pos=(2.5, 0.62, 1.55), target=(0.0, 0.8, 0.12), fov=34))


@exercise
def dippen_op_een_stoel():
    def dip(y):
        return merge({'root': (0.0, y, 0.33), 'neck_pitch': 0.05, 'spine_pitch': 0.04},
                     feet((0.13, 0.85), (-0.13, 0.85), pole=(0, 0.4, 1)),
                     {'arm_ik_l': ((0.21, 0.49, 0.13), (0, 0.2, -1)), 'arm_ik_r': ((-0.21, 0.49, 0.13), (0, 0.2, -1)),
                      'hand_dir_l': (0, -0.4, 1), 'hand_dir_r': (0, -0.4, 1), 'palm_l': (0, -1, 0), 'palm_r': (0, -1, 0)})
    up, down = dip(0.6), dip(0.42)
    pose, T = keyed([(0, up), (0.9, down), (1.8, up), (2.1, up)])
    return dict(pose=pose, T=T, props=(chair, lambda f: wall_behind(f, -0.3)), still=0.9, yaw=SIDE,
                cam=dict(pos=(0.25, 1.2, 3.4), target=(0.1, 0.62, 0.0), fov=30))


@exercise
def schaduwboksen():
    fists = {'fist_l': 1, 'fist_r': 1}
    stance = merge({'root': (0.0, 0.90, 0.0), 'neck_pitch': 0.08, 'spine_pitch': 0.08, 'pelvis_yaw': -0.25, 'spine_twist': 0.1},
                   feet((0.13, 0.17), (-0.16, -0.17), pole=(0, 0, 1)), fists,
                   {'arm_ik_l': ((0.07, 1.42, 0.24), (1, -1, 0)), 'arm_ik_r': ((-0.1, 1.40, 0.18), (-1, -1, 0)),
                    'hand_dir_l': (0, 0.7, 0.5), 'hand_dir_r': (0, 0.7, 0.5), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0)})
    jab = merge(stance, {'arm_ik_l': ((0.05, 1.42, 0.7), (1, -1, 0)), 'hand_dir_l': (0, 0, 1), 'palm_l': (0, -1, 0),
                         'spine_twist': -0.05, 'root': (0.0, 0.89, 0.02)})
    cross = merge(stance, {'arm_ik_r': ((-0.01, 1.42, 0.68), (-1, -1, 0)), 'hand_dir_r': (0, 0, 1), 'palm_r': (0, -1, 0),
                           'spine_twist': 0.5, 'pelvis_yaw': 0.05, 'root': (0.0, 0.885, 0.03)})
    pose, T = keyed([(0, stance), (0.2, jab), (0.45, stance), (0.7, cross), (0.98, stance), (1.2, stance)])
    return dict(pose=pose, T=T, props=(), still=0.2, cam=dict(pos=(3.7, 1.55, 2.4), target=(0.0, 1.05, 0.15), fov=28))


@exercise
def stoten_boven_je_hoofd():
    base = merge(STAND_IK, {'fist_l': 1, 'fist_r': 1,
                            'arm_ik_l': ((0.23, 1.45, 0.08), (0.4, -1, 0.2)), 'arm_ik_r': ((-0.23, 1.45, 0.08), (-0.4, -1, 0.2)),
                            'hand_dir_l': (0, 1, 0.2), 'hand_dir_r': (0, 1, 0.2), 'palm_l': (0, 0, 1), 'palm_r': (0, 0, 1)})
    left = merge(base, {'arm_ik_l': ((0.2, 2.03, 0.02), (1, 0, 0)), 'hand_dir_l': (0, 1, 0), 'spine_roll': -0.05})
    right = mirror(left)
    pose, T = keyed([(0, base), (0.25, left), (0.55, base), (0.8, right), (1.1, base)])
    return dict(pose=pose, T=T, props=(), still=0.25, cam=CAM_STAND)


@exercise
def opdrukken_tegen_de_muur():
    wz = 0.45

    def lean(a):
        root = np.array([0.0, 0.072, -0.55]) + 0.86 * np.array([0.0, math.cos(a), math.sin(a)])
        return merge({'root': root, 'pelvis_pitch': a, 'neck_pitch': -0.12}, feet((0.1, -0.55), (-0.1, -0.55)),
                     {'arm_ik_l': ((0.28, 1.32, wz - 0.03), (1, -1, -0.3)), 'arm_ik_r': ((-0.28, 1.32, wz - 0.03), (-1, -1, -0.3)),
                      'hand_dir_l': (0.1, 1, 0), 'hand_dir_r': (-0.1, 1, 0), 'palm_l': (0, 0, 1), 'palm_r': (0, 0, 1)})
    out, inn = lean(0.36), lean(0.6)
    pose, T = keyed([(0, out), (0.9, inn), (1.8, out), (2.0, out)])
    return dict(pose=pose, T=T, props=(lambda f: wall(f, wz + 0.02),), still=0.9, yaw=SIDE,
                cam=dict(pos=(0.1, 1.35, 4.1), target=(-0.15, 0.9, 0.0), fov=30))


# ---------------------------------------------------------------- back and core
def with_arms(pose_fn, arms_fn):
    """A pose over time whose arms are worked out from the rest of the pose at every moment."""
    def at(t):
        p = pose_fn(t)
        p.update(arms_fn(p))
        return p
    return at


def hands_behind_head(p):
    j = joints(p)
    Rh, hb, Ru = j['R_head'], j['head_base'], j['R_upper']
    out = {}
    for s, sx in (('l', 1), ('r', -1)):
        out[f'arm_ik_{s}'] = (hb + Rh @ np.array([0.06 * sx, 0.11, -0.115]), tuple(Ru @ np.array([sx, 0.25, -0.15])))
        out[f'hand_dir_{s}'] = tuple(Rh @ np.array([-sx, 0.25, -0.2]))
        out[f'palm_{s}'] = tuple(Rh @ np.array([0, 0.1, 1]))
    return out


def hands_on_lower_back(p):
    j = joints(p)
    Rp, root = j['R_pelvis'], j['root']
    out = {}
    for s, sx in (('l', 1), ('r', -1)):
        out[f'arm_ik_{s}'] = (root + Rp @ np.array([0.13 * sx, 0.11, -0.17]), tuple(Rp @ np.array([sx, 0, -1])))
        out[f'hand_dir_{s}'] = tuple(Rp @ np.array([-0.5 * sx, -1, 0]))
        out[f'palm_{s}'] = tuple(Rp @ np.array([0, 0, 1]))
    return out


SIDES = (('l', 1), ('r', -1))


def point_arm(p, side, target, elbow=0.05):
    """Shoulder angles that point the arm of pose p at a point in the world, nearly straight."""
    j = joints(p)
    sx = 1 if side == 'l' else -1
    d = j['R_upper'].T @ norm3(np.asarray(target, float) - j[f'sh_{side}'])
    f = math.asin(max(-1.0, min(1.0, d[2])))
    a = math.atan2(d[0], -d[1]) * sx
    return {f'sh_abd_{side}': a, f'sh_flex_{side}': f, f'elbow_{side}': elbow}


def face_down(beta, shoulder, ankle_y=0.185, legs=None, foot_pitch=1.25):
    """Face down along a line tilted up by beta towards the head; the shoulders' midpoint at shoulder (y, z).
    Straight legs to the floor behind (on the toes) unless legs gives ankle targets and knee poles."""
    sy, sz = shoulder
    d = np.array([0.0, math.sin(beta), math.cos(beta)])  # from the pelvis to the head
    root = np.array([0.0, sy, sz]) - 0.455 * d
    p = {'root': root, 'pelvis_pitch': math.pi / 2 - beta, 'neck_pitch': -0.3}
    for s, sx in SIDES:
        hip = root + np.array([0.09 * sx, 0, 0]) - 0.05 * d
        if legs is None:
            ankle = hip - 0.835 * d
            p[f'leg_ik_{s}'] = (ankle, (0, -1, 0.2))
        else:
            p[f'leg_ik_{s}'] = legs(hip, sx)
        p[f'foot_pitch_{s}'] = foot_pitch
        p[f'toe_out_{s}'] = 0.0
    return p


def plank_beta(shoulder_y, ankle_y=0.185):
    return math.asin((shoulder_y - ankle_y) / 1.34)


CAM_FLOOR_WIDE = dict(pos=(0.35, 1.4, 4.3), target=(-0.27, 0.36, 0.0), fov=30)   # with yaw pi/2


@exercise
def hol_en_bol_op_je_stoel():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.08)})
    for s, sx in SIDES:
        k = knee_of(base, s)
        base[f'arm_ik_{s}'] = (k + np.array([0.0, 0.075, 0.0]), (sx, -0.2, -0.6))
        base[f'hand_dir_{s}'] = (0, -0.5, 1)
    hol = merge(base, {'pelvis_pitch': 0.32, 'spine_pitch': -0.34, 'neck_pitch': -0.3})
    bol = merge(base, {'pelvis_pitch': -0.18, 'spine_pitch': 0.72, 'neck_pitch': 0.5, 'head_pitch': 0.2})
    pose, T = keyed([(0, base), (1.0, hol), (1.6, hol), (2.9, bol), (3.5, bol), (4.4, base), (4.6, base)])
    return dict(pose=pose, T=T, props=(chair,), still=3.2, yaw=SIDE,
                cam=dict(pos=(0.7, 1.25, 3.0), target=(0.05, 0.8, 0.0), fov=30))


@exercise
def knieen_heffen_op_je_stoel():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.04), 'spine_pitch': -0.02})
    for s, sx in SIDES:
        base[f'arm_ik_{s}'] = ((0.215 * sx, 0.49, 0.02), (sx, 0.2, -1))
        base[f'hand_dir_{s}'] = (0, -0.3, 1)
        base[f'palm_{s}'] = (0, -1, 0)
    lift = merge(base, {'leg_ik_r': ((-0.12, 0.26, 0.40), (0, 0.3, 1)), 'foot_pitch_r': 0.15, 'spine_pitch': -0.05})
    pose, T = keyed(both_sides(hold(base, lift, 0.6, 1.5, 0.6, 0.2)))
    return dict(pose=pose, T=T, props=(chair,), still=1.2,
                cam=dict(pos=(1.9, 1.35, 2.3), target=(0.0, 0.72, 0.1), fov=30))


@exercise
def staand_achterover_buigen():
    base = dict(STAND_IK)
    back = merge(base, {'root': (0.0, 0.95, 0.1), 'pelvis_pitch': -0.06, 'spine_pitch': -0.36, 'neck_pitch': -0.36})
    pose, T = keyed(hold(base, back, 1.0, 1.5, 0.9, 0.5))
    return dict(pose=with_arms(pose, hands_on_lower_back), T=T, props=(), still=1.6, yaw=SIDE,
                cam=dict(pos=(2.3, 1.45, 3.5), target=(0.0, 1.0, 0.0), fov=30))


@exercise
def knie_naar_elleboog():
    base = merge(STAND, {'neck_pitch': 0.05})
    right = merge(base, {'hip_flex_r': 1.6, 'knee_r': 1.75, 'hip_abd_r': -0.18, 'spine_twist': -0.8, 'spine_pitch': 0.42, 'spine_roll': 0.2,
                         'neck_pitch': 0.15, 'hip_abd_l': 0.02})
    left = mirror(right)
    pose, T = keyed([(0, base), (0.45, right), (0.9, base), (1.35, left), (1.8, base)])
    return dict(pose=with_arms(pose, hands_behind_head), T=T, props=(), still=0.45, cam=CAM_STAND)


@exercise
def bergbeklimmers():
    beta = plank_beta(0.555)
    plank = face_down(beta, (0.555, 0.0))
    j = joints(plank)
    for s, sx in SIDES:
        sh = j[f'sh_{s}']
        plank[f'arm_ik_{s}'] = ((sh[0] * 0.98, 0.035, sh[2] + 0.02), (0.4 * sx, 0, -1))
        plank[f'hand_dir_{s}'], plank[f'palm_{s}'] = (0, 0, 1), (0, -1, 0)

    def drive(s, sx):
        hip = j[f'hip_{s}']
        return merge(plank, {f'leg_ik_{s}': ((0.1 * sx, 0.2, hip[2] - 0.08), (0, -0.4, 1)), f'foot_pitch_{s}': 0.8})
    pose, T = keyed([(0, plank), (0.22, drive('r', -1)), (0.42, plank), (0.64, drive('l', 1)), (0.84, plank)])
    return dict(pose=pose, T=T, props=(), still=0.22, yaw=SIDE, cam=CAM_FLOOR_WIDE)


@exercise
def houthakker():
    stance = merge({'root': (0.0, 0.92, 0.0), 'neck_pitch': 0.04, 'fist_l': 1, 'fist_r': 1},
                   {'leg_ik_l': ((0.25, 0.072, 0.04), (0.3, 0, 1)), 'leg_ik_r': ((-0.25, 0.072, 0.04), (-0.3, 0, 1))},
                   {'toe_out_l': 0.3, 'toe_out_r': 0.3})
    ready = merge(stance, {'arm_ik_l': ((0.03, 1.2, 0.3), (1, -1, 0)), 'arm_ik_r': ((-0.03, 1.2, 0.3), (-1, -1, 0)),
                           'hand_dir_l': (-0.3, 0.3, 1), 'hand_dir_r': (0.3, 0.3, 1), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0)})
    top = merge(stance, {'spine_twist': -0.45, 'spine_roll': 0.1, 'neck_yaw': -0.3, 'neck_pitch': -0.1,
                         'arm_ik_l': ((-0.29, 1.66, 0.14), (1, -0.5, 0.5)), 'arm_ik_r': ((-0.35, 1.67, 0.08), (-1, -1, 0)),
                         'hand_dir_l': (-0.3, 1, 0), 'hand_dir_r': (0.1, 1, 0), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0)})
    bottom = merge(stance, {'root': (0.0, 0.74, -0.1), 'pelvis_pitch': 0.35, 'spine_pitch': 0.35, 'spine_twist': 0.5,
                            'neck_yaw': 0.3, 'neck_pitch': 0.1,
                            'arm_ik_l': ((0.3, 0.52, 0.32), (1, 0, -0.5)), 'arm_ik_r': ((0.25, 0.53, 0.36), (-1, 0, -0.5)),
                            'hand_dir_l': (0.3, -1, 0.3), 'hand_dir_r': (0.3, -1, 0.3), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0)})
    keys = [(0, ready), (0.6, top), (1.0, bottom), (1.15, bottom), (1.8, top), (2.2, bottom), (2.35, bottom), (3.0, top), (3.6, ready)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(), still=0.6, cam=CAM_STAND)


@exercise
def kruislings_tenen_tikken():
    legs = {'leg_ik_l': ((0.3, 0.072, 0.03), (0.3, 0, 1)), 'leg_ik_r': ((-0.3, 0.072, 0.03), (-0.3, 0, 1)),
            'toe_out_l': 0.3, 'toe_out_r': 0.3}
    wide = merge({'root': (0.0, 0.9, 0.0), 'neck_pitch': 0.04}, legs,
                 {'sh_abd_l': 1.5, 'sh_abd_r': 1.5, 'elbow_l': 0.05, 'elbow_r': 0.05})
    tap = merge(wide, {'root': (0.0, 0.74, -0.12), 'pelvis_pitch': 0.55, 'spine_pitch': 0.55, 'spine_twist': 0.65,
                       'neck_pitch': 0.1, 'neck_yaw': 0.2, 'sh_abd_l': 1.7, 'sh_flex_l': -0.2})
    tap.update(point_arm(tap, 'r', (0.28, 0.2, 0.22)))
    pose, T = keyed([(0, wide), (0.5, tap), (1.0, wide), (1.5, mirror(tap)), (2.0, wide)])
    return dict(pose=pose, T=T, props=(), still=0.5, cam=CAM_STAND)


@exercise
def plank_op_je_onderarmen():
    sh = (0.335, 0.0)

    def arms(p):
        j = joints(p)
        for s, sx in SIDES:
            s_ = j[f'sh_{s}']
            p[f'arm_ik_{s}'] = ((0.12 * sx, 0.04, s_[2] + 0.24), (0, -1, -0.4))
            p[f'hand_dir_{s}'], p[f'palm_{s}'], p[f'fist_{s}'] = (-0.25 * sx, 0, 1), (-sx, -1, 0), 1
        return p
    plank = arms(face_down(plank_beta(sh[0]), sh))

    def kneeling(hip, sx):
        return ((hip[0], 0.185, hip[2] - 0.33 - 0.39), (0, -1, 0))
    knees = arms(face_down(-0.12, sh, legs=kneeling))
    pose, T = keyed([(0, knees), (0.9, plank), (2.6, plank), (3.4, knees), (3.8, knees)])
    return dict(pose=pose, T=T, props=(), still=1.8, yaw=SIDE, cam=CAM_FLOOR_WIDE)


@exercise
def arm_en_been_strekken():
    sh = (0.555, 0.0)
    beta = math.asin((sh[0] - 0.5) / 0.455)

    def shin_on_floor(hip, sx):
        return ((hip[0], 0.05, hip[2] - 0.41), (0, -1, 1))
    base = face_down(beta, sh, legs=shin_on_floor, foot_pitch=math.pi - 0.2)
    base['neck_pitch'] = -0.2
    j = joints(base)
    for s, sx in SIDES:
        s_ = j[f'sh_{s}']
        base[f'arm_ik_{s}'] = ((s_[0] * 0.98, 0.035, s_[2] + 0.02), (0.3 * sx, 0, -1))
        base[f'hand_dir_{s}'], base[f'palm_{s}'] = (0, 0, 1), (0, -1, 0)
    hip_l, sh_r = j['hip_l'], j['sh_r']
    reach = merge(base, {'arm_ik_r': (sh_r + np.array([0.0, 0.03, 0.54]), (0, 1, 0)), 'hand_dir_r': (0, 0.05, 1), 'palm_r': (1, 0, 0),
                         'leg_ik_l': (hip_l + np.array([0.0, 0.03, -0.835]), (0, -1, 0)), 'foot_pitch_l': 1.45})
    pose, T = keyed(both_sides(hold(base, reach, 0.9, 1.5, 0.8, 0.3)))
    return dict(pose=pose, T=T, props=(), still=1.6, yaw=SIDE, cam=CAM_FLOOR_WIDE)


# ---------------------------------------------------------------- legs and hips
def hands_on_hips(p):
    j = joints(p)
    Rp, root = j['R_pelvis'], j['root']
    out = {}
    for s, sx in SIDES:
        out[f'arm_ik_{s}'] = (root + Rp @ np.array([0.165 * sx, 0.12, -0.01]), tuple(Rp @ np.array([sx, 0, -0.4])))
        out[f'hand_dir_{s}'] = tuple(Rp @ np.array([-0.4 * sx, -0.3, 1]))
        out[f'palm_{s}'] = tuple(Rp @ np.array([-sx, 0, 0]))
    return out


def turn_around(keys, hang, t_turn=1.0, t_let=0.4):
    """Per side next to a desk: the keys; letting go; turning round on the spot; the keys mirrored (the desk is then
    on the other hand); letting go and turning round again, a full turn, so the loop closes."""
    T = keys[-1][0]
    out = list(keys)
    turned = [(t, merge(mirror(p), {'body_yaw': math.pi})) for t, p in keys]
    out += [(T + t_let, hang), (T + t_let + t_turn, merge(mirror(hang), {'body_yaw': math.pi}))]
    t0 = out[-1][0] + t_let
    out += [(t0 + t, p) for t, p in turned]
    t1 = out[-1][0]
    out += [(t1 + t_let, merge(mirror(hang), {'body_yaw': math.pi})), (t1 + t_let + t_turn, merge(hang, {'body_yaw': 2 * math.pi}))]
    out += [(out[-1][0] + t_let, merge(keys[0][1], {'body_yaw': 2 * math.pi}))]
    out[0] = (0, merge(keys[0][1], {'body_yaw': 0.0}))
    return out


DESK_H = 0.78


def desk_left(f):
    """A desk on the figure's left, its near edge 0.3 from the middle."""
    desk(f, x=0.30 + 0.6, z=0.0, height=DESK_H)


def desk_arms(p):
    """Arms that hang, or rest a hand on the desk as far as p['grip_<side>'] (0..1) says."""
    j = joints(p)
    out = {}
    for s, sx in SIDES:
        g = p.get(f'grip_{s}', 0.0)
        hang = j[f'sh_{s}'] + np.array([0.05 * sx, -0.52, 0.05])
        on = np.array([0.34 * sx, DESK_H + 0.14, 0.04])
        tgt = hang * (1 - g) + on * g + np.array([0.06 * sx, 0.06, 0.0]) * math.sin(math.pi * g)
        out[f'arm_ik_{s}'] = (tgt, (sx * (0.2 + 0.8 * g), 0, -1 + 0.7 * g))
        out[f'hand_dir_{s}'] = (0.02 * sx + 0.13 * sx * g, -1, 0.1 - 0.05 * g)
        out[f'palm_{s}'] = (-sx, 0, 0)
    return out


def no_arms(p):
    return {k: v for k, v in p.items() if not k.startswith(('arm_ik_', 'hand_dir_', 'palm_', 'sh_abd', 'sh_flex', 'elbow'))}


def on_toes(foot, rise=0.066, pitch=0.45):
    return (foot[0], 0.072 + rise, foot[2] + 0.03), pitch


@exercise
def op_je_tenen_staan():
    base = merge(no_arms(STAND_IK), {'grip_l': 1.0})
    up = dict(base)
    up['root'] = (0.0, 0.955 + 0.066, 0.07)
    for s, sx in SIDES:
        tgt, pitch = on_toes(base[f'leg_ik_{s}'][0])
        up[f'leg_ik_{s}'] = (tgt, (0, 0, 1))
        up[f'foot_pitch_{s}'] = pitch
    pose, T = keyed(hold(base, up, 0.9, 0.9, 1.1, 0.4))
    return dict(pose=with_arms(pose, desk_arms), T=T, props=(desk_left,), still=1.3,
                cam=dict(pos=(-2.7, 1.35, 3.0), target=(0.25, 0.88, 0.0), fov=32))


@exercise
def been_strekken_op_je_stoel():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.0)})
    j = joints(base)
    hip = j['hip_r']
    up = merge(base, {'leg_ik_r': (hip + 0.83 * norm3((0, -0.08, 1)), (0, 1, 0)), 'foot_pitch_r': -0.45, 'spine_pitch': -0.03})
    pose, T = keyed(both_sides(hold(base, up, 0.8, 1.5, 0.8, 0.2)))
    return dict(pose=pose, T=T, props=(chair,), still=1.3,
                cam=dict(pos=(2.3, 1.3, 2.4), target=(0.0, 0.62, 0.25), fov=32))


@exercise
def been_zijwaarts_heffen():
    hang = merge(no_arms(STAND), {'spine_roll': 0.0})
    base = merge(hang, {'grip_l': 1.0, 'spine_roll': -0.04})
    up = merge(base, {'hip_abd_r': 0.55, 'knee_r': 0.05, 'spine_roll': -0.1, 'foot_pitch_r': 0.1})
    keys = [(0, base), (0.6, up), (0.9, up), (1.5, base), (2.1, up), (2.4, up), (3.0, base)]
    pose, T = keyed(turn_around(keys, hang))
    return dict(pose=with_arms(pose, desk_arms), T=T, props=(desk_left,), still=0.75,
                cam=dict(pos=(-0.6, 1.4, 4.3), target=(0.25, 0.9, 0.0), fov=30))


@exercise
def stoeltje_tegen_de_muur():
    arms = {f'sh_abd_{s}': 0.15 for s in 'lr'} | {f'elbow_{s}': 0.1 for s in 'lr'}
    stand = merge({'root': (0.0, 0.79, -0.07), 'neck_pitch': -0.02}, feet((0.11, 0.36), (-0.11, 0.36)), arms)
    sit = merge(stand, {'root': (0.0, 0.52, -0.07), 'neck_pitch': 0.0})
    pose, T = keyed(hold(stand, sit, 1.3, 1.6, 1.1, 0.5))
    return dict(pose=pose, T=T, props=(lambda f: wall_behind(f, -0.2),), still=1.9, yaw=SIDE,
                cam=dict(pos=(0.9, 1.3, 3.8), target=(0.05, 0.75, 0.0), fov=30))


@exercise
def kniebuiging_en_op_je_tenen():
    arms = {f'sh_flex_{s}': 1.45 for s in 'lr'} | {f'sh_abd_{s}': 0.12 for s in 'lr'} | {f'elbow_{s}': 0.1 for s in 'lr'}
    stand = merge({'root': (0.0, 0.955, 0.05), 'neck_pitch': 0.04},
                  {'leg_ik_l': ((0.12, 0.072, 0.05), (0.2, 0, 1)), 'leg_ik_r': ((-0.12, 0.072, 0.05), (-0.2, 0, 1))}, arms)
    squat = merge(stand, {'root': (0.0, 0.62, -0.17), 'pelvis_pitch': 0.55, 'spine_pitch': 0.1, 'neck_pitch': -0.25})
    toes = dict(stand)
    toes['root'] = (0.0, 0.955 + 0.066, 0.07)
    for s, sx in SIDES:
        tgt, pitch = on_toes(stand[f'leg_ik_{s}'][0])
        toes[f'leg_ik_{s}'] = (tgt, (0.2 * sx, 0, 1))
        toes[f'foot_pitch_{s}'] = pitch
    pose, T = keyed([(0, stand), (0.75, squat), (1.3, stand), (1.55, toes), (1.75, toes), (2.1, stand), (2.3, stand)])
    return dict(pose=pose, T=T, props=(), still=0.75, yaw=0.9,
                cam=dict(pos=(0.6, 1.4, 4.4), target=(0.0, 0.95, 0.0), fov=30))


def lunge_keys(side, back=False):
    """Standing, a big step (forward, or back), down into the lunge, and back up: keys for keyed()."""
    sx = 1 if side == 'l' else -1
    stand = merge({'root': (0.0, 0.955, 0.05), 'neck_pitch': 0.04, 'spine_pitch': 0.02},
                  {'leg_ik_l': ((0.11, 0.072, 0.05), (0, 0, 1)), 'leg_ik_r': ((-0.11, 0.072, 0.05), (0, 0, 1))})
    o = 'r' if side == 'l' else 'l'
    if not back:
        mid = merge(stand, {f'leg_ik_{side}': ((0.11 * sx, 0.3, 0.32), (0, 0, 1)), 'root': (0.0, 0.93, 0.12)})
        low = merge(stand, {'root': (0.0, 0.6, 0.2), f'leg_ik_{side}': ((0.12 * sx, 0.072, 0.68), (0, 0, 1)),
                            f'leg_ik_{o}': ((-0.11 * sx, 0.15, -0.36), (0, -1, 0.3)), f'foot_pitch_{o}': 0.95,
                            'spine_pitch': 0.0})
    else:
        mid = merge(stand, {f'leg_ik_{side}': ((0.11 * sx, 0.26, -0.25), (0, 0, 1)), f'foot_pitch_{side}': 0.5,
                            'root': (0.0, 0.93, 0.02)})
        low = merge(stand, {'root': (0.0, 0.6, -0.12), f'leg_ik_{side}': ((0.11 * sx, 0.15, -0.66), (0, -1, 0.3)),
                            f'foot_pitch_{side}': 0.95, f'leg_ik_{o}': ((-0.12 * sx, 0.072, 0.1), (0, 0, 1)),
                            'spine_pitch': 0.06})
    return stand, mid, low


@exercise
def uitvalspas_afwisselend():
    stand, mid_r, low_r = lunge_keys('r')
    _, mid_l, low_l = lunge_keys('l')
    keys = [(0, stand), (0.3, mid_r), (0.7, low_r), (0.95, low_r), (1.3, mid_r), (1.6, stand),
            (1.9, mid_l), (2.3, low_l), (2.55, low_l), (2.9, mid_l), (3.2, stand)]
    pose, T = keyed(keys)
    return dict(pose=with_arms(pose, hands_on_hips), T=T, props=(), still=0.8, yaw=1.15,
                cam=dict(pos=(0.6, 1.4, 4.5), target=(0.1, 0.9, 0.0), fov=30))


@exercise
def uitvalspas_met_knieheffing():
    stand, mid, low = lunge_keys('r', back=True)
    swing = lambda a: {'sh_flex_l': a, 'sh_flex_r': -a, 'elbow_l': 1.3, 'elbow_r': 1.3, 'sh_abd_l': 0.12, 'sh_abd_r': 0.12}  # noqa: E731
    stand = merge(stand, swing(0.0))
    low = merge(low, swing(-0.5))
    knee = merge(stand, {'leg_ik_r': ((-0.1, 0.5, 0.42), (0, 0.4, 1)), 'foot_pitch_r': 0.35, 'spine_pitch': 0.0}, swing(0.7))
    keys = [(0, stand), (0.3, merge(mid, swing(-0.2))), (0.75, low), (0.95, low), (1.45, knee), (1.75, knee), (2.15, stand), (2.4, stand)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(), still=1.5, yaw=1.15,
                cam=dict(pos=(0.6, 1.4, 4.5), target=(0.0, 0.95, 0.0), fov=30))


STEP_RISE, STEP_Z0 = 0.18, 0.28


def rail_y(z):
    return STEP_RISE + 0.85 + (z - STEP_Z0) * STEP_RISE / 0.27


def mirror_legs(p):
    """The other leg leads, the same hand stays on the rail."""
    q = mirror(p)
    for k in list(q):
        if k.startswith(('arm_ik_', 'hand_dir_', 'palm_', 'sh_', 'elbow_', 'fist_')):
            del q[k]
    for k, v in p.items():
        if k.startswith(('arm_ik_', 'hand_dir_', 'palm_', 'sh_', 'elbow_', 'fist_')):
            q[k] = v
    return q


def on_rail(z):
    return {'arm_ik_l': ((0.48, rail_y(z) + 0.035, z), (1, -0.5, -0.5)), 'hand_dir_l': (0, -0.3, 1), 'palm_l': (0, -1, 0),
            'fist_l': 1}


@exercise
def opstappen_op_de_trap():
    floor_y, step_y, zs = 0.072, 0.072 + STEP_RISE, 0.46
    L = lambda x, y, z, pole=(0, 0, 1): (np.array([x, y, z]), pole)  # noqa: E731
    stand = merge({'root': (0.0, 0.955, 0.05), 'neck_pitch': 0.12, 'spine_pitch': 0.02, 'leg_ik_l': L(0.11, floor_y, 0.05),
                   'leg_ik_r': L(-0.11, floor_y, 0.05)}, on_rail(0.2), HANG_IK)
    del stand['arm_ik_l']
    stand.update(on_rail(0.2))
    lift = merge(stand, {'leg_ik_r': L(-0.11, 0.36, 0.3), 'foot_pitch_r': 0.15, 'root': (0.0, 0.95, 0.1)})
    put = merge(stand, {'leg_ik_r': L(-0.11, step_y, zs), 'root': (0.0, 0.94, 0.17), 'spine_pitch': 0.1})
    rise = merge(put, {'root': (0.0, 0.955 + STEP_RISE, 0.43), 'spine_pitch': 0.06, 'leg_ik_l': L(0.11, 0.32, 0.2),
                       'foot_pitch_l': 0.3}, on_rail(0.5))
    top = merge(rise, {'leg_ik_l': L(0.11, step_y, zs), 'foot_pitch_l': 0.0, 'root': (0.0, 0.955 + STEP_RISE, 0.46),
                       'spine_pitch': 0.02})
    down1 = merge(top, {'leg_ik_r': L(-0.11, 0.25, 0.2), 'foot_pitch_r': 0.2, 'root': (0.0, 0.955 + STEP_RISE - 0.06, 0.38)})
    down2 = merge(top, {'leg_ik_r': L(-0.11, floor_y, 0.05), 'root': (0.0, 0.93, 0.17), 'leg_ik_l': L(0.11, step_y, zs)},
                  on_rail(0.3))
    off = merge(down2, {'leg_ik_l': L(0.11, 0.26, 0.24), 'root': (0.0, 0.95, 0.08)}, on_rail(0.22))
    keys = [(0, stand), (0.3, lift), (0.55, put), (1.0, rise), (1.25, top), (1.5, top), (1.8, down1), (2.05, down2),
            (2.35, off), (2.6, stand), (2.8, stand)]
    T = keys[-1][0]
    keys += [(T + t, mirror_legs(p)) for t, p in keys[1:]]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(stairs,), still=1.3, yaw=SIDE,
                cam=dict(pos=(0.1, 1.5, 4.3), target=(0.35, 0.95, 0.0), fov=32))


# ---------------------------------------------------------------- mobility
@exercise
def uitrekken_boven_je_hoofd():
    base = dict(STAND)
    up = merge(base, {f'sh_abd_{s}': 2.86 for s in 'lr'} | {f'elbow_in_{s}': 0.85 for s in 'lr'} |
               {f'elbow_{s}': 0.1 for s in 'lr'} | {f'sh_flex_{s}': 0.1 for s in 'lr'} | {f'wrist_{s}': -0.2 for s in 'lr'},
               {'neck_pitch': 0.0, 'spine_pitch': -0.03})
    right = merge(up, {'spine_roll': 0.34, 'pelvis_roll': 0.05, 'neck_roll': 0.05})
    left = mirror(right)
    keys = [(0, base), (0.9, up), (1.7, up), (2.6, right), (3.6, right), (4.4, up), (5.3, left), (6.3, left), (7.1, up),
            (7.9, base), (8.2, base)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(), still=3.0, cam=CAM_STAND)


@exercise
def voorkant_heup_rekken():
    hang = no_arms(STAND_IK)
    base = merge(hang, {'grip_l': 1.0})
    L = lambda x, y, z, pole=(0, 0, 1): (np.array([x, y, z]), pole)  # noqa: E731
    step = merge(base, {'leg_ik_l': L(0.11, 0.072, 0.5), 'root': (0.0, 0.88, 0.04), 'leg_ik_r': L(-0.11, 0.15, -0.46),
                        'foot_pitch_r': 0.85})
    mid = merge(base, {'leg_ik_l': L(0.11, 0.3, 0.3), 'root': (0.0, 0.94, 0.08)})
    push = merge(step, {'root': (0.0, 0.81, 0.11), 'pelvis_pitch': -0.12, 'spine_pitch': -0.04, 'neck_pitch': 0.02})
    keys = [(0, base), (0.35, mid), (0.7, step), (1.4, push), (3.0, push), (3.6, step), (3.95, mid), (4.3, base)]
    pose, T = keyed(turn_around(keys, hang))
    return dict(pose=with_arms(pose, desk_arms), T=T, props=(desk_left,), still=2.0,
                cam=dict(pos=(-2.6, 1.35, 3.1), target=(0.2, 0.85, 0.0), fov=32))


@exercise
def bil_rekken_op_je_stoel():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.0)})
    kl = knee_of(base, 'l')
    cross = merge(base, {'leg_ik_r': (kl + np.array([-0.03, 0.09, -0.02]), (-1, 0.25, 0.35)), 'foot_yaw_r': 1.35,
                         'toe_out_r': 0.0, 'foot_pitch_r': -0.15})
    j = joints(cross)
    kr, ar = j['knee_r'], j['ankle_r']
    cross.update({'arm_ik_r': (kr + np.array([0.0, 0.075, 0.0]), (-1, -0.2, -0.6)), 'hand_dir_r': (-0.3, -0.4, 1),
                  'arm_ik_l': (ar + np.array([0.0, 0.07, 0.0]), (1, -0.2, -0.6)), 'hand_dir_l': (-0.4, -0.5, 1)})
    lift = merge(base, {'leg_ik_r': (kl + np.array([-0.05, 0.2, 0.05]), (-1, 0.5, 0.5)), 'foot_yaw_r': 0.8})
    lean = merge(cross, {'pelvis_pitch': 0.38, 'spine_pitch': 0.04, 'neck_pitch': -0.1})
    keys = [(0, base), (0.5, lift), (1.0, cross), (1.7, lean), (3.3, lean), (3.9, cross), (4.4, lift), (4.9, base), (5.1, base)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(chair,), still=2.2,
                cam=dict(pos=(0.6, 1.5, 2.8), target=(0.0, 0.8, 0.1), fov=30))


@exercise
def achterkant_been_rekken():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.08)})
    out = merge(base, {'leg_ik_r': ((-0.13, 0.075, 0.75), (0, 1, 0)), 'foot_pitch_r': -0.6})
    j = joints(out)
    for s, sx in SIDES:
        k = j[f'knee_{s}'] if s == 'l' else j['hip_r'] * 0.35 + j['knee_r'] * 0.65
        out[f'arm_ik_{s}'] = (k + np.array([0.0, 0.08, 0.0]), (sx, -0.2, -0.6))
        out[f'hand_dir_{s}'] = (0, -0.4, 1)
    hinge = merge(out, {'pelvis_pitch': 0.5, 'spine_pitch': 0.04, 'neck_pitch': -0.15})
    keys = [(0, base), (0.8, out), (1.6, hinge), (3.2, hinge), (4.0, out), (4.7, base), (4.9, base)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(chair,), still=2.3,
                cam=dict(pos=(-2.0, 1.3, 2.7), target=(0.0, 0.65, 0.25), fov=32))


@exercise
def enkels_draaien():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.02)})
    lifted = merge(base, {'leg_ik_r': ((-0.12, 0.26, 0.45), (0, 0.3, 1))})
    seg = [('lift', 0.5), ('out', 1.0), ('out', 1.0), ('in', 1.0), ('in', 1.0), ('point', 0.7), ('point', 0.7), ('down', 0.5)]
    T1 = sum(d for _, d in seg)

    def one_side(t):
        for kind, d in seg:
            if t < d:
                break
            t -= d
        u = t / d
        if kind == 'lift':
            return keyed([(0, base), (1, lifted)])[0](u)
        if kind == 'down':
            return keyed([(0, lifted), (1, base)])[0](u)
        p = dict(lifted)
        if kind in ('out', 'in'):
            phi = 2 * math.pi * u * (1 if kind == 'out' else -1)
            p['foot_yaw_r'] = -0.38 * math.sin(phi)
            p['foot_pitch_r'] = 0.38 * (1 - math.cos(phi)) - 0.3
        else:
            p['foot_pitch_r'] = 0.55 * math.sin(2 * math.pi * u)
        return p

    def pose(t):
        t = t % (2 * T1)
        return one_side(t) if t < T1 else mirror(one_side(t - T1))
    return dict(pose=pose, T=2 * T1, props=(chair,), still=1.0,
                cam=dict(pos=(1.1, 1.15, 2.3), target=(-0.02, 0.5, 0.25), fov=32))


@exercise
def borst_openen():
    base = dict(STAND_IK)
    for s, sx in SIDES:
        base[f'fist_{s}'] = 1
    via = merge(base, {'arm_ik_l': ((0.2, 0.86, -0.17), (1, 0, -0.3)), 'arm_ik_r': ((-0.2, 0.86, -0.17), (-1, 0, -0.3))})
    clasp = merge(base, {'arm_ik_l': ((0.03, 0.86, -0.24), (1, 0.2, -0.3)), 'arm_ik_r': ((-0.03, 0.86, -0.24), (-1, 0.2, -0.3)),
                         'hand_dir_l': (-0.3, -1, -0.3), 'hand_dir_r': (0.3, -1, -0.3), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0)})
    lift = merge(clasp, {'arm_ik_l': ((0.03, 0.95, -0.36), (1, 0.2, -0.3)), 'arm_ik_r': ((-0.03, 0.95, -0.36), (-1, 0.2, -0.3)),
                         'sh_fwd_l': -0.06, 'sh_fwd_r': -0.06, 'spine_pitch': -0.08, 'neck_pitch': 0.0})
    keys = [(0, base), (0.45, via), (0.8, clasp), (1.4, lift), (2.9, lift), (3.4, clasp), (3.75, via), (4.2, base), (4.5, base)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(), still=2.0, yaw=SIDE * 0.75,
                cam=dict(pos=(0.9, 1.5, 3.4), target=(-0.05, 1.1, 0.0), fov=30))


@exercise
def heupen_draaien():
    legs = {'leg_ik_l': ((0.16, 0.072, 0.05), (0.2, 0, 1)), 'leg_ik_r': ((-0.16, 0.072, 0.05), (-0.2, 0, 1))}

    def pose(t):
        phi = 2 * math.pi * t / 1.6
        c, s = math.cos(phi), math.sin(phi)
        p = merge({'root': (0.07 * c, 0.93, 0.05 + 0.07 * s), 'neck_pitch': 0.04}, legs,
                  {'pelvis_roll': -0.12 * c, 'pelvis_pitch': 0.1 * s, 'spine_roll': 0.2 * c, 'spine_pitch': -0.12 * s,
                   'neck_roll': 0.05 * c})
        return p
    return dict(pose=with_arms(pose, hands_on_hips), T=1.6, props=(), still=0.0, cam=CAM_STAND)


@exercise
def rups():
    ankles = {'l': (0.1, 0.05), 'r': (-0.1, 0.05)}
    beta = plank_beta(0.555)
    plank = face_down(beta, (0.555, 0.05 + 1.34 * math.cos(beta)))
    fold = {'root': np.array([0.0, 0.8, -0.1]), 'pelvis_pitch': 2.0, 'spine_pitch': 0.35, 'neck_pitch': -0.1}
    stand = merge(STAND_IK, {'leg_ik_l': ((0.1, 0.072, 0.05), (0, 0, 1)), 'leg_ik_r': ((-0.1, 0.072, 0.05), (0, 0, 1))})

    def walk(s, lead):
        """s 0 (folded, hands by the feet) .. 1 (plank)."""
        p = {}
        p['root'] = fold['root'] * (1 - s) + np.asarray(plank['root']) * s + np.array([0.0, 0.14 * math.sin(math.pi * s), 0.0])
        p['pelvis_pitch'] = fold['pelvis_pitch'] * (1 - s) + plank['pelvis_pitch'] * s
        p['spine_pitch'] = fold['spine_pitch'] * (1 - s)
        p['neck_pitch'] = -0.1 * (1 - s) + plank['neck_pitch'] * s
        ay = 0.072 + (0.185 - 0.072) * s
        for side, sx in SIDES:
            p[f'leg_ik_{side}'] = ((ankles[side][0], ay, ankles[side][1]), (0, 0, 1))
            p[f'foot_pitch_{side}'] = 1.25 * s
            p[f'toe_out_{side}'] = 0.12 * (1 - s)
        zh = 0.38 + (plank['root'][2] + 0.455 * math.cos(beta) - 0.38) * s
        for side, sx in SIDES:
            dz = 0.07 if side == lead else -0.07
            p[f'arm_ik_{side}'] = ((0.19 * sx, 0.035, zh + dz * (1 - abs(2 * s - 1) ** 4)), (0.3 * sx, 0, -1))
            p[f'hand_dir_{side}'], p[f'palm_{side}'] = (0, 0, 1), (0, -1, 0)
        return p
    up_hands = merge(stand, {'arm_ik_l': ((0.2, 0.55, 0.25), (1, 0, -1)), 'arm_ik_r': ((-0.2, 0.55, 0.25), (-1, 0, -1))})
    keys = [(0, stand), (0.5, merge(walk(0, 'l'), {'spine_pitch': 0.2, 'root': np.array([0.0, 0.86, -0.06])})),
            (1.1, walk(0, 'l')), (1.6, walk(0.33, 'r')), (2.1, walk(0.66, 'l')), (2.6, walk(1, 'r')), (3.2, walk(1, 'r')),
            (3.7, walk(0.66, 'l')), (4.2, walk(0.33, 'r')), (4.7, walk(0, 'l')), (5.4, up_hands), (5.9, stand), (6.2, stand)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(), still=2.1, yaw=SIDE,
                cam=dict(pos=(1.1, 1.45, 4.6), target=(0.62, 0.55, 0.0), fov=32))


@exercise
def uitvalspas_met_draai():
    stand, mid, low = lunge_keys('r')
    j = joints(low)
    low = merge(low, {'arm_ik_l': (j['knee_r'] + np.array([0.02, 0.08, 0.02]), (1, -0.3, -0.5)), 'hand_dir_l': (-0.2, -0.4, 1),
                      'palm_l': (0, -1, 0), 'spine_pitch': 0.15, 'pelvis_pitch': 0.1})
    twist = merge(low, {'spine_twist': -0.85, 'neck_yaw': -0.3, 'neck_pitch': -0.15})
    twist.update(point_arm(twist, 'r', j['sh_r'] + np.array([-0.15, 1.0, 0.0])))
    keys = [(0, stand), (0.35, mid), (0.8, low), (1.5, twist), (3.0, twist), (3.6, low), (4.0, mid), (4.35, stand), (4.5, stand)]
    pose, T = keyed(both_sides(keys))
    return dict(pose=pose, T=T, props=(), still=2.0, yaw=0.5,
                cam=dict(pos=(0.6, 1.45, 4.6), target=(0.0, 0.9, 0.1), fov=30))


# ---------------------------------------------------------------- full body
@exercise
def hoge_knieen():
    def pose(t):
        phi = 2 * math.pi * t / 0.64
        a, b = max(0.0, math.sin(phi)) ** 1.2, max(0.0, -math.sin(phi)) ** 1.2
        p = {'spine_pitch': 0.06, 'neck_pitch': 0.0, 'jump': 0.035 * (1 - abs(math.cos(phi)) ** 6)}
        for s, u, v in (('r', a, b), ('l', b, a)):
            p[f'hip_flex_{s}'] = 1.45 * u + 0.08 * v
            p[f'knee_{s}'] = 1.75 * u + 0.15
            p[f'foot_pitch_{s}'] = 0.35 * u + 0.12
            o = 'l' if s == 'r' else 'r'
            p[f'sh_flex_{o}'] = 0.95 * u - 0.55 * v
        for s in 'lr':
            p[f'elbow_{s}'] = 1.45
            p[f'sh_abd_{s}'] = 0.14
            p[f'fist_{s}'] = 1
        return p
    return dict(pose=pose, T=0.64, props=(), still=0.16, cam=CAM_STAND)


@exercise
def burpee_zonder_sprong():
    stand = merge(STAND_IK, {'leg_ik_l': ((0.12, 0.072, 0.05), (0, 0, 1)), 'leg_ik_r': ((-0.12, 0.072, 0.05), (0, 0, 1))})
    hz = 0.38
    hands = {}
    for s, sx in SIDES:
        hands[f'arm_ik_{s}'] = ((0.2 * sx, 0.035, hz), (0.3 * sx, 0, -1))
        hands[f'hand_dir_{s}'], hands[f'palm_{s}'] = (0, 0, 1), (0, -1, 0)
    squat = merge(stand, {'root': (0.0, 0.56, -0.08), 'pelvis_pitch': 1.05, 'spine_pitch': 0.3, 'neck_pitch': -0.35}, hands)
    beta = plank_beta(0.555)
    plank = merge(face_down(beta, (0.555, hz - 0.02)), hands)
    half = dict(plank)
    half['root'] = np.asarray(plank['root']) * 0.55 + np.asarray(squat['root']) * 0.45 + np.array([0.0, 0.08, 0.0])
    half['pelvis_pitch'] = plank['pelvis_pitch'] * 0.55 + squat['pelvis_pitch'] * 0.45
    back_r = merge(half, {'leg_ik_l': squat['leg_ik_l'], 'foot_pitch_l': 0.0})
    back_l = merge(half, {'leg_ik_r': squat['leg_ik_r'], 'foot_pitch_r': 0.0})
    via = merge(stand, {'arm_ik_l': ((0.2, 1.42, 0.45), (1, -1, 0)), 'arm_ik_r': ((-0.2, 1.42, 0.45), (-1, -1, 0)),
                        'hand_dir_l': (0, 0.4, 1), 'hand_dir_r': (0, 0.4, 1)})
    reach = merge(stand, {'arm_ik_l': ((0.12, 2.02, 0.08), (1, 0, 0)), 'arm_ik_r': ((-0.12, 2.02, 0.08), (-1, 0, 0)),
                          'hand_dir_l': (0, 1, 0), 'hand_dir_r': (0, 1, 0), 'palm_l': (-1, 0, 0), 'palm_r': (1, 0, 0),
                          'neck_pitch': -0.1})
    keys = [(0, stand), (0.7, squat), (1.05, back_r), (1.4, plank), (1.8, plank), (2.15, back_l), (2.5, squat),
            (3.1, stand), (3.35, via), (3.6, reach), (3.95, reach), (4.4, stand), (4.6, stand)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(), still=1.6, yaw=SIDE,
                cam=dict(pos=(0.5, 1.5, 4.9), target=(-0.2, 0.9, 0.0), fov=34))


def climb(n, half_t, lean):
    """Climbing in place: per half-loop the stairs come n steps down and back, the stance foot rides along, the other
    foot steps n steps up; the hand slides on the rail."""
    rise, run = STEP_RISE, 0.27
    z_floor = STEP_Z0 - run / 2
    low = np.array([0.0, 0.072, z_floor])
    high = np.array([0.0, 0.072 + n * rise, z_floor + n * run])
    root_y = {1: 0.955, 2: 0.91}[n]
    root_z = z_floor + n * run / 2 + 0.04

    def pose(t):
        h = (t / half_t) % 2.0
        lead = 'r' if h < 1.0 else 'l'
        u = h % 1.0
        p = {'root': (0.0, root_y + 0.03 * math.sin(math.pi * u) - 0.02, root_z), 'spine_pitch': lean, 'neck_pitch': 0.1,
             'stairs_shift': u}
        for s, sx in SIDES:
            if s == lead:  # swing: from low up to high
                e = ease(min(u / 0.8, 1.0))
                pos = low * (1 - e) + high * e + np.array([0.11 * sx, 0.14 * math.sin(math.pi * min(u / 0.8, 1.0)), 0.0])
                pitch = 0.35 * math.sin(math.pi * min(u / 0.8, 1.0))
            else:  # stance: rides down with the stairs
                pos = high * (1 - u) + low * u + np.array([0.11 * sx, 0.0, 0.0])
                pitch = 0.0
            p[f'leg_ik_{s}'] = (pos, (0, 0, 1))
            p[f'foot_pitch_{s}'] = pitch
        p.update(on_rail(root_z + 0.2))
        p.update({'sh_flex_r': 0.25 * math.sin(math.pi * h), 'elbow_r': 0.35, 'sh_abd_r': 0.1})
        return p
    return pose


@exercise
def trap_op_en_af():
    half = 0.5
    return dict(pose=climb(1, half, 0.08), T=2 * half, props=('stairs',), still=0.25, yaw=SIDE,
                cam=dict(pos=(0.1, 1.55, 4.4), target=(0.45, 0.95, 0.0), fov=32))


@exercise
def trap_met_twee_treden():
    half = 0.7
    return dict(pose=climb(2, half, 0.16), T=2 * half, props=('stairs',), still=0.35, yaw=SIDE,
                cam=dict(pos=(0.1, 1.55, 4.6), target=(0.5, 0.95, 0.0), fov=32))


@exercise
def schaatssprongen():
    def land(x, s, sx):
        o = 'l' if s == 'r' else 'r'
        return {'root': (x + 0.03 * sx * -1, 0.8, -0.02), 'pelvis_pitch': 0.35, 'spine_pitch': 0.25, 'neck_pitch': -0.2,
                'spine_twist': 0.15 * sx,
                f'leg_ik_{s}': ((x, 0.072, 0.05), (0, 0, 1)), f'leg_ik_{o}': ((x + 0.28 * sx * -1, 0.16, -0.32), (0, 0, 1)),
                f'foot_pitch_{o}': 0.7, f'foot_pitch_{s}': 0.0,
                f'sh_flex_{o}': 0.9, f'sh_abd_{o}': 0.0, f'elbow_{o}': 0.5, f'sh_flex_{s}': -0.6, f'sh_abd_{s}': 0.25,
                f'elbow_{s}': 0.3}
    land_r = land(-0.36, 'r', -1)
    land_l = mirror(land_r)
    air = {'root': (0.0, 0.97, 0.0), 'pelvis_pitch': 0.1, 'spine_pitch': 0.1, 'neck_pitch': 0.0, 'spine_twist': 0.0,
           'leg_ik_l': ((0.14, 0.22, -0.08), (0, 0, 1)), 'leg_ik_r': ((-0.14, 0.22, -0.08), (0, 0, 1)),
           'foot_pitch_l': 0.4, 'foot_pitch_r': 0.4, 'sh_flex_l': 0.2, 'sh_flex_r': 0.2, 'sh_abd_l': 0.5, 'sh_abd_r': 0.5,
           'elbow_l': 0.4, 'elbow_r': 0.4}
    push_r = merge(land_r, {'root': (-0.3, 0.76, -0.04)})
    keys = [(0, land_r), (0.22, push_r), (0.45, air), (0.7, land_l), (0.92, mirror(push_r)), (1.15, air), (1.4, land_r)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(), still=0.0,
                cam=dict(pos=(0.9, 1.5, 4.8), target=(0.0, 0.85, 0.0), fov=30))


@exercise
def stevig_marcheren():
    def pose(t):
        phi = 2 * math.pi * t / 1.0
        a, b = max(0.0, math.sin(phi)), max(0.0, -math.sin(phi))
        p = {'spine_pitch': 0.03, 'neck_pitch': 0.03}
        for s, u in (('r', a), ('l', b)):
            p[f'hip_flex_{s}'] = 1.05 * u
            p[f'knee_{s}'] = 1.25 * u + 0.05
            p[f'foot_pitch_{s}'] = 0.3 * u
        sw = math.sin(phi)
        p.update({'sh_flex_l': 0.75 * sw, 'sh_flex_r': -0.75 * sw, 'elbow_l': 1.0 + 0.3 * max(0, sw), 'elbow_r': 1.0 + 0.3 * max(0, -sw),
                  'sh_abd_l': 0.12, 'sh_abd_r': 0.12, 'fist_l': 1, 'fist_r': 1})
        return p
    return dict(pose=pose, T=1.0, props=(), still=0.25, cam=CAM_STAND)


@exercise
def dansen_op_een_nummer():
    legs = {'leg_ik_l': ((0.15, 0.072, 0.05), (0.3, 0, 1)), 'leg_ik_r': ((-0.15, 0.072, 0.05), (-0.3, 0, 1))}
    up = {'root': (0.0, 0.95, 0.05)}
    arms_down = {f'sh_abd_{s}': 0.3 for s in 'lr'} | {f'elbow_{s}': 0.9 for s in 'lr'} | {f'sh_flex_{s}': 0.3 for s in 'lr'}
    point_r = merge(legs, {'root': (-0.06, 0.88, 0.05), 'pelvis_roll': -0.12, 'spine_roll': 0.18, 'neck_roll': 0.12,
                           'neck_yaw': -0.3, 'sh_abd_r': 2.5, 'sh_flex_r': 0.3, 'elbow_r': 0.05, 'sh_abd_l': 0.5,
                           'sh_flex_l': 0.5, 'elbow_l': 1.6, 'elbow_in_l': 0.6})
    point_l = mirror(point_r)
    v = merge(legs, up, {'sh_abd_l': 2.6, 'sh_abd_r': 2.6, 'elbow_l': 0.1, 'elbow_r': 0.1, 'neck_pitch': -0.1,
                         'spine_pitch': -0.05})
    clap = merge(legs, {'root': (0.0, 0.88, 0.07)}, {f'sh_flex_{s}': 1.25 for s in 'lr'} | {f'sh_abd_{s}': 0.05 for s in 'lr'} |
                 {f'elbow_{s}': 0.9 for s in 'lr'} | {f'elbow_in_{s}': 0.75 for s in 'lr'}, {'spine_pitch': 0.12})
    mid = merge(legs, up, arms_down)
    keys = [(0, point_r), (0.22, mid), (0.45, point_l), (0.67, mid), (0.9, point_r), (1.12, mid), (1.35, point_l),
            (1.6, merge(mid, {'root': (0.0, 0.9, 0.05)})), (1.8, v), (2.05, clap), (2.3, v), (2.55, clap), (2.8, merge(mid, {'root': (0.0, 0.9, 0.05)})),
            (3.0, point_r)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(), still=1.8, cam=CAM_STAND)


@exercise
def snelle_voetjes():
    def pose(t):
        phi = 2 * math.pi * t / 0.32
        a, b = max(0.0, math.sin(phi)), max(0.0, -math.sin(phi))
        p = {'pelvis_pitch': 0.0, 'spine_pitch': 0.22, 'neck_pitch': -0.1}
        for s, u in (('r', a), ('l', b)):
            p[f'hip_flex_{s}'] = 0.35 + 0.35 * u
            p[f'knee_{s}'] = 0.55 + 0.55 * u
            p[f'foot_pitch_{s}'] = 0.55 + 0.2 * u
            p[f'hip_abd_{s}'] = 0.06
        sw = 0.18 * math.sin(phi)
        p.update({'sh_flex_l': 0.45 + sw, 'sh_flex_r': 0.45 - sw, 'elbow_l': 1.5, 'elbow_r': 1.5, 'sh_abd_l': 0.2, 'sh_abd_r': 0.2,
                  'fist_l': 1, 'fist_r': 1})
        return p
    return dict(pose=pose, T=0.64, props=(), still=0.08, yaw=0.9, cam=CAM_STAND)


@exercise
def rondje_lopen():
    T = 1.1

    def foot(ph, sx):
        if ph < 0.6:
            u = ph / 0.6
            return np.array([0.1 * sx, 0.072, 0.24 - 0.48 * u]), -0.15 * (1 - u) ** 3 + 0.45 * max(0, u - 0.8) / 0.2 * 0.6
        u = (ph - 0.6) / 0.4
        e = ease(u)
        return np.array([0.1 * sx, 0.072 + 0.11 * math.sin(math.pi * u), -0.24 + 0.48 * e]), 0.27 * (1 - e) - 0.15 * e

    def pose(t):
        ph = (t / T) % 1.0
        p = {'root': (0.0, 0.925 + 0.018 * math.cos(4 * math.pi * ph), 0.03), 'spine_pitch': 0.04, 'neck_pitch': 0.02,
             'pelvis_yaw': 0.08 * math.sin(2 * math.pi * ph), 'spine_twist': -0.12 * math.sin(2 * math.pi * ph)}
        for s, sx, off in (('l', 1, 0.0), ('r', -1, 0.5)):
            pos, pitch = foot((ph + off) % 1.0, sx)
            p[f'leg_ik_{s}'] = (pos, (0, 0, 1))
            p[f'foot_pitch_{s}'] = pitch
        sw = math.cos(2 * math.pi * ph)
        p.update({'sh_flex_l': -0.4 * sw, 'sh_flex_r': 0.4 * sw, 'elbow_l': 0.35 + 0.2 * max(0, -sw), 'elbow_r': 0.35 + 0.2 * max(0, sw),
                  'sh_abd_l': 0.1, 'sh_abd_r': 0.1})
        return p
    return dict(pose=pose, T=T, props=(), still=0.0, yaw=SIDE, cam=dict(pos=(0.5, 1.45, 4.3), target=(0.0, 0.95, 0.0), fov=30))


@exercise
def opstaan_en_reiken():
    feet_ = {'leg_ik_l': ((0.12, 0.072, 0.30), (0, 0.3, 1)), 'leg_ik_r': ((-0.12, 0.072, 0.30), (0, 0.3, 1))}
    arms = lambda flex, elbow, abd=0.12: {f'sh_flex_{s}': flex for s in 'lr'} | {f'elbow_{s}': elbow for s in 'lr'} | {f'sh_abd_{s}': abd for s in 'lr'}  # noqa: E731
    sit = merge({'root': SEAT_ROOT, 'neck_pitch': 0.04}, feet_, arms(0.15, 0.95))
    lean = merge(sit, {'root': (0.0, 0.60, 0.04), 'pelvis_pitch': 0.42, 'spine_pitch': 0.25, 'neck_pitch': -0.25}, arms(1.25, 0.25))
    rise = merge(sit, {'root': (0.0, 0.80, 0.19), 'pelvis_pitch': 0.30, 'spine_pitch': 0.12, 'neck_pitch': -0.15}, arms(1.0, 0.3))
    stand = merge(sit, {'root': (0.0, 0.945, 0.26), 'neck_pitch': 0.04}, arms(0.08, 0.15))
    reach = dict(stand)
    reach['root'] = (0.0, 0.945 + 0.066, 0.28)
    for s, sx in SIDES:
        tgt, pitch = on_toes(feet_[f'leg_ik_{s}'][0])
        reach[f'leg_ik_{s}'] = (tgt, (0, 0.3, 1))
        reach[f'foot_pitch_{s}'] = pitch
    reach.update(arms(2.95, 0.08, 0.15))
    reach['neck_pitch'] = -0.2
    knees = merge(stand, {'root': (0.0, 0.92, 0.2), 'pelvis_pitch': 0.55, 'spine_pitch': 0.15, 'neck_pitch': -0.1})
    j = joints(knees)
    for s in 'lr':
        knees.update(point_arm(knees, s, j[f'knee_{s}'] + np.array([0.0, 0.08, 0.05])))
    keys = [(0, sit), (0.5, lean), (0.95, rise), (1.4, stand), (2.1, reach), (2.5, reach), (3.3, knees), (3.6, knees),
            (4.3, reach), (4.7, reach), (5.5, knees), (5.8, knees), (6.4, stand), (7.2, merge(rise, arms(1.1, 0.3))),
            (8.2, merge(lean, {'root': (0.0, 0.62, 0.02), 'pelvis_pitch': 0.32, 'spine_pitch': 0.18})), (8.7, sit), (9.0, sit)]
    pose, T = keyed(keys)
    return dict(pose=pose, T=T, props=(chair,), still=2.3, yaw=1.0,
                cam=dict(pos=(0.7, 1.4, 4.4), target=(0.05, 0.98, 0.0), fov=32))


@exercise
def marcheren_op_je_stoel():
    base = merge(SEATED, {'root': (0.0, 0.60, 0.07), 'spine_pitch': -0.02})
    for k in ('arm_ik_l', 'arm_ik_r', 'hand_dir_l', 'hand_dir_r', 'palm_l', 'palm_r'):
        del base[k]

    def pose(t):
        phi = 2 * math.pi * t / 0.9
        a, b = max(0.0, math.sin(phi)), max(0.0, -math.sin(phi))
        p = dict(base)
        for s, sx, u in (('l', 1, b), ('r', -1, a)):
            p[f'leg_ik_{s}'] = ((0.12 * sx, 0.072 + 0.2 * u, 0.4 - 0.03 * u), (0, 0.3, 1))
            p[f'foot_pitch_{s}'] = 0.2 * u
        sw = math.sin(phi)
        p.update({'sh_flex_l': 0.2 + 0.65 * sw, 'sh_flex_r': 0.2 - 0.65 * sw, 'elbow_l': 1.4, 'elbow_r': 1.4,
                  'sh_abd_l': 0.15, 'sh_abd_r': 0.15, 'fist_l': 1, 'fist_r': 1})
        return p
    return dict(pose=pose, T=0.9, props=(chair,), still=0.22,
                cam=dict(pos=(0.9, 1.45, 3.1), target=(0.0, 0.74, 0.1), fov=30))
