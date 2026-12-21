import json, pickle, numpy as np
from PIL import Image
D = pickle.load(open('/home/claude/art/sliced.pkl', 'rb'))
OUT = '/home/claude/art/out'
def fr(k, r, i):
    b, sz, x, y = D[k][r][i]; return Image.frombytes('RGBA', sz, b), x, y
def rowbase(k, r): return np.median([y + sz[1] for (b, sz, x, y) in D[k][r]])
def torso_x(im, base_rel, H):
    a = np.asarray(im)[..., 3] > 128
    y0, y1 = int(max(0, base_rel - 0.62 * H)), int(max(1, base_rel - 0.25 * H))
    xs = np.where(a[y0:y1])[1]
    if len(xs) < 20: xs = np.where(a)[1]
    return float(np.median(xs)) if len(xs) else im.width / 2
def despill_purple(im):
    a = np.asarray(im).astype(np.float32); r, g, b = a[..., 0], a[..., 1], a[..., 2]
    m = (np.minimum(r, b) > g + 12)
    gray = (r + g + b) / 3 * 0.8
    for c in (0, 1, 2): a[..., c] = np.where(m, gray * (1.15 if c == 0 else 1.0), a[..., c])
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), 'RGBA')
def pack(name, out):
    W = sum(o[0].width + 2 for o in out); H = max(o[0].height for o in out)
    at = Image.new('RGBA', (W, H), (0, 0, 0, 0)); F = []; x = 0
    for im, ax, ay in out: at.paste(im, (x, 0)); F.append([x, 0, im.width, im.height, round(ax), round(ay)]); x += im.width + 2
    at.save(f'{OUT}/{name}.webp', 'WEBP', quality=86, method=6); return F
SIDE = {'ben': (0.6046, 138), 'chloe': (0.4882, 136), 'aris': (0.5079, 135), 'leo': (0.5, 138)}
def hero_spc(name, hero, items, ref, center=()):
    refh = np.median([fr(k, r, i)[0].height for k, r, i in ref]); s = 136.0 / refh; out = []
    for n, (k, r, i) in enumerate(items):
        im, x, y = fr(k, r, i); base = rowbase(k, r) - y
        ax = im.width / 2 if n in center else torso_x(im, base, refh)
        out.append((im.resize((max(1, round(im.width * s)), max(1, round(im.height * s))), Image.LANCZOS), ax * s, base * s))
    u0, h0 = SIDE[hero]
    return {'f': pack(name, out), 's': {'spc': list(range(len(items)))}, 'u': round(u0 * h0 / 136.0, 4)}
SPR = {}
SPR['spc_ben'] = hero_spc('spc_ben', 'ben', [('spc1', 0, i) for i in range(6)], [('spc1', 0, 0), ('spc1', 0, 5)])
SPR['spc_aris'] = hero_spc('spc_aris', 'aris', [('spc2', 1, i) for i in range(6)], [('spc2', 1, 0), ('spc2', 1, 5), ('spc2', 1, 2)])
SPR['spc_chloe'] = hero_spc('spc_chloe', 'chloe', [('spc2', 2, i) for i in range(6)], [('spc2', 2, 1), ('spc2', 2, 4)], center=(2, 3))
SPR['spc_leo'] = hero_spc('spc_leo', 'leo', [('leo_spc', r, i) for r in (0, 1) for i in range(6)], [('leo_spc', 0, i) for i in range(6)])
# fx atlas: anchor = centre, except ground fire / ice burst = bottom centre
out = []; seq = {}
def add(nm, k, r, i, sc, bottom=False, fix=False):
    im, x, y = fr(k, r, i)
    if fix: im = despill_purple(im)
    im = im.resize((max(1, round(im.width * sc)), max(1, round(im.height * sc))), Image.LANCZOS)
    seq.setdefault(nm, []).append(len(out)); out.append((im, im.width / 2, im.height * (0.82 if bottom else 0.5)))
for i, nm in enumerate(['bolt', 'knife', 'nail', 'flare', 'pellet', 'frost']): add(nm, 'fx', 0, i, 0.55)
for i in range(6): add('flame', 'fx', 1, i, 0.55, fix=True)
for i in range(6): add('fire', 'fx', 2, i, 0.6, bottom=True)
for i in range(6): add('ice', 'fx', 3, i, 0.7, bottom=True)
SPR['fx'] = {'f': pack('fx', out), 's': seq, 'u': 1}
json.dump(SPR, open('/home/claude/art/spr4.json', 'w'), separators=(',', ':'))
print({k: {a: len(v) for a, v in S['s'].items()} for k, S in SPR.items()})
