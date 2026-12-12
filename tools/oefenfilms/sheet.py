"""Several exercises at a few moments in one sheet, a row each: python3 sheet.py out.png id:t1,t2 id2:t1,t2,t3"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from PIL import Image
from oefeningen import EX
from render import camera, frame, on_stage, stage
W, H = 200, 225
rows = [(a.split(':')[0], [float(x) for x in a.split(':')[1].split(',')]) for a in sys.argv[2:]]
cols = max(len(ts) for _, ts in rows)
sheet = Image.new('RGB', (W * cols, H * len(rows)))
bg = stage(H, W)
for r, (ex, ts) in enumerate(rows):
    spec = EX[ex]()
    c = spec['cam']; cam = camera(c['pos'], c['target'], c['fov'], W / H)
    for i, t in enumerate(ts):
        p = dict(spec['pose'](t)); p['yaw'] = spec.get('yaw', 0.0)
        sheet.paste(Image.fromarray(on_stage(frame(p, spec['props'], cam, W, H, 1), bg)), (i * W, r * H))
    print(ex, 'T=%.2f' % spec['T'], flush=True)
sheet.save(sys.argv[1])
