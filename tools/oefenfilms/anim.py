"""Exercise films for Power Booster: poses over time, rendered to

    <id>.webp        animated, on the dark stage (built into the app)
    <id>-still.webp  one telling moment, the same size (when animations are off, or on Android 8)
    <id>-wide.webp   that moment at 2:1 (under a reminder)
    <id>-tep.webp    animated, without a backdrop (for Tep, from a GitHub release)
    <id>.gif         a preview

    python3 anim.py [id ...]           render (all when no id is given) into out/<id>/
    python3 anim.py --stills [id ...]  only the two stills
    python3 anim.py --collect          copy into the app (app/src/main/assets/oefenfilms) and release/ (for Tep)
    python3 anim.py --tep [id ...]     only Tep's film, straight into release/<id>.webp (what CI does for the release)
"""
import json
import os
import shutil
import subprocess
import sys
import time

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from render import camera, frame, on_stage, stage, transparent  # noqa: E402
from oefeningen import EX  # noqa: E402

W, H = int(os.environ.get('W', 480)), int(os.environ.get('H', 540))
WIDE_W, WIDE_H = 640, 320
SS = int(os.environ.get('SS', 2))
FPS = 20
OUT = os.environ.get('OUT', os.path.join(HERE, 'out'))
ASSETS = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'oefenfilms')
RELEASE = os.path.join(HERE, 'release')


def pose_at(spec, t):
    p = dict(spec['pose'](t))
    p['yaw'] = spec.get('yaw', 0.0)
    return p


def webp(img, path, quality=82):
    Image.fromarray(img).save(path, 'WEBP', quality=quality, method=6)


def stills(ex_id):
    """The still at the exercise's telling moment, in the film's size and at 2:1 (the same camera, a wider view)."""
    spec = EX[ex_id]()
    out = os.path.join(OUT, ex_id)
    os.makedirs(out, exist_ok=True)
    c = spec['cam']
    p = pose_at(spec, spec['still'])
    img = frame(p, spec['props'], camera(c['pos'], c['target'], c['fov'], W / H), W, H, SS)
    webp(on_stage(img, stage(H, W)), os.path.join(out, f'{ex_id}-still.webp'))
    wide = frame(p, spec['props'], camera(c['pos'], c['target'], c['fov'], WIDE_W / WIDE_H), WIDE_W, WIDE_H, SS)
    webp(on_stage(wide, stage(WIDE_H, WIDE_W)), os.path.join(out, f'{ex_id}-wide.webp'))


def film(ex_id, tep_only=False):
    spec = EX[ex_id]()
    out = os.path.join(OUT, ex_id)
    shutil.rmtree(out, ignore_errors=True)  # no frames left over from a longer film
    os.makedirs(out)
    c = spec['cam']
    cam = camera(c['pos'], c['target'], c['fov'], W / H)
    bg = stage(H, W)
    n = int(round(spec['T'] * FPS))
    cache = {}
    t0 = time.time()

    def render_at(t):
        p = pose_at(spec, t)
        key = json.dumps({k: np.round(np.asarray(v, float).ravel() if not isinstance(v, tuple) else np.concatenate([np.asarray(x, float).ravel() for x in v]), 4).tolist()
                          for k, v in sorted(p.items())})
        if key not in cache:  # holds and repeats are rendered once
            cache[key] = frame(p, spec['props'], cam, W, H, SS)
        return cache[key]

    for k in range(n):
        img = render_at(k / FPS)
        if not tep_only:
            Image.fromarray(on_stage(img, bg)).save(os.path.join(out, f's{k:03d}.png'))
        Image.fromarray(transparent(img), 'RGBA').save(os.path.join(out, f't{k:03d}.png'))
    print(f'{ex_id}: {n} frames, {len(cache)} rendered, {time.time() - t0:.0f}s', flush=True)

    def ff(*args):
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-framerate', str(FPS)] + list(args), check=True)
    ff('-i', os.path.join(out, 't%03d.png'), '-c:v', 'libwebp_anim', '-lossless', '0', '-q:v', '80', '-loop', '0',
       '-pix_fmt', 'yuva420p', os.path.join(out, f'{ex_id}-tep.webp'))
    if tep_only:
        os.makedirs(RELEASE, exist_ok=True)
        shutil.copy(os.path.join(out, f'{ex_id}-tep.webp'), os.path.join(RELEASE, f'{ex_id}.webp'))
        shutil.rmtree(out)
        return
    ff('-i', os.path.join(out, 's%03d.png'), '-c:v', 'libwebp_anim', '-lossless', '0', '-q:v', '80', '-loop', '0',
       os.path.join(out, f'{ex_id}.webp'))
    ff('-i', os.path.join(out, 's%03d.png'), '-vf', 'split[a][b];[a]palettegen=stats_mode=full[p];[b][p]paletteuse=dither=sierra2_4a',
       '-loop', '0', os.path.join(out, f'{ex_id}.gif'))
    for f in os.listdir(out):
        if f[0] in 'st' and f[1:4].isdigit():
            os.remove(os.path.join(out, f))
    stills(ex_id)


def collect():
    """Into the app: the film and both stills. Into release/: Tep's film as <id>.webp, for the GitHub release."""
    os.makedirs(ASSETS, exist_ok=True)
    os.makedirs(RELEASE, exist_ok=True)
    missing = []
    for ex_id in EX:
        out = os.path.join(OUT, ex_id)
        names = [f'{ex_id}.webp', f'{ex_id}-still.webp', f'{ex_id}-wide.webp', f'{ex_id}-tep.webp']
        if not all(os.path.exists(os.path.join(out, n)) for n in names):
            missing.append(ex_id)
            continue
        for n in names[:3]:
            shutil.copy(os.path.join(out, n), os.path.join(ASSETS, n))
        shutil.copy(os.path.join(out, names[3]), os.path.join(RELEASE, f'{ex_id}.webp'))
    print(f'{len(EX) - len(missing)} films collected' + (f'; missing: {", ".join(missing)}' if missing else ''))


if __name__ == '__main__':
    args = sys.argv[1:]
    if args[:1] == ['--collect']:
        collect()
    elif args[:1] == ['--stills']:
        for ex_id in (args[1:] or list(EX)):
            stills(ex_id)
    elif args[:1] == ['--tep']:
        for ex_id in (args[1:] or list(EX)):
            film(ex_id, tep_only=True)
    else:
        for ex_id in (args or list(EX)):
            film(ex_id)
