"""Key moments of an exercise side by side, small, to check poses: python3 preview.py id t1 t2 ..."""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from PIL import Image
from oefeningen import EX
from render import camera, frame, on_stage, stage
W, H = 240, 270
ex = sys.argv[1]; ts = [float(x) for x in sys.argv[2:]]
spec = EX[ex]()
c = spec['cam']; cam = camera(c['pos'], c['target'], c['fov'], W / H)
bg = stage(H, W)
sheet = Image.new('RGB', (W * len(ts), H))
for i, t in enumerate(ts):
    p = dict(spec['pose'](t)); p['yaw'] = spec.get('yaw', 0.0)
    sheet.paste(Image.fromarray(on_stage(frame(p, spec['props'], cam, W, H, 1), bg)), (i * W, 0))
os.makedirs('test', exist_ok=True)
sheet.save(f'test/{ex}.png')
