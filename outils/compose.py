# Assemble la vidéo du soir ou de la nuit : vidéo aérienne étalonnée + ciel Remotion derrière.
# python compose.py MODE master.mp4 ciel.mp4|ciel_%d.png fond_dir sortie.mp4|frames:60,450
import sys, json, subprocess, numpy as np
from scipy.ndimage import gaussian_filter, grey_opening, zoom
MODE, SRC, SKY, D, OUT = sys.argv[1:6]
W, H = 1920, 1080
M = np.load(D + '/ciel.npy')                       # (N,270,480)
P = json.load(open(D + '/pan.json'))
yy = np.arange(H, dtype=np.float32)[:, None]
xx = np.linspace(-1, 1, W, dtype=np.float32)[None, :]
vig = (1 - 0.3 * (xx ** 2 + ((yy / H) * 2 - 1) ** 2 * 0.7))[..., None]

from scipy.ndimage import uniform_filter
def guided(I, p, r=5, eps=1e-3):                   # filtre guidé : le masque épouse les vrais contours
    mI, mp = uniform_filter(I, r), uniform_filter(p, r)
    a = (uniform_filter(I * p, r) - mI * mp) / (uniform_filter(I * I, r) - mI * mI + eps)
    b = mp - a * mI
    return uniform_filter(a, r) * I + uniform_filter(b, r)
def up(m, f):
    """Masque 480 -> 1920 recalé en pleine résolution : dans chaque colonne on descend tant que
    la couleur reste celle du ciel juste au-dessus, puis contour fondu sur 1,5 px."""
    m = zoom(m.astype(np.float32) / 255, 4, order=1)
    e = (m > 0.5).sum(0)                                   # bord grossier par colonne (nb de lignes de ciel)
    e = np.minimum(e, H - 1)
    cols = np.arange(W)
    # couleur de référence du ciel : 12 à 30 px au-dessus du bord grossier
    ref = np.zeros((W, 3), np.float32); ok = e > 34
    for k in range(12, 31, 3):
        ref += f[np.clip(e - k, 0, H - 1), cols]
    ref /= 7
    ref = uniform_filter(ref, size=(31, 1), mode='nearest')
    start = np.clip(e - 10, 0, H - 1).astype(np.int64); edge = start.copy(); live = ok.copy()
    for _ in range(20):                                     # on descend par tranches de 20 px tant que c'est du ciel
        rows = np.clip(edge[None, :] + np.arange(20)[:, None], 0, H - 1)
        d = np.abs(f[rows, cols[None, :]] - ref[None]).max(-1)
        run = np.cumprod(d < 0.07, 0).sum(0)
        edge = np.where(live, edge + run, edge)
        live = live & (run == 20) & (edge < H - 1)
        ref = np.where(live[:, None], f[np.clip(edge - 1, 0, H - 1), cols], ref)   # le ciel s'éclaircit en descendant
        if not live.any(): break
    edge = np.where(ok, edge, e).astype(np.float32)
    from scipy.ndimage import median_filter
    edge = median_filter(edge, size=5, mode='nearest')
    yy_ = np.arange(H, dtype=np.float32)[:, None]
    g = np.clip((edge[None, :] - yy_) / 1.5 + 0.5, 0, 1)
    # là où le masque grossier a des trous (ciel sous un pont, etc.), on garde le grossier
    g = np.maximum(g, np.where(m > 0.98, 1, 0))
    return g[..., None]

def grade(f, hz, sky_rgb_h):
    r, g, b = f[..., 0], f[..., 1], f[..., 2]
    lum = 0.3 * r + 0.59 * g + 0.11 * b
    # distance : 0 au premier plan, 1 sur l'horizon (brume atmosphérique)
    dist = np.clip(1 - (yy - hz) / 420, 0, 1) ** 2.2
    sm = lambda x, a, b: np.clip((x - a) / (b - a), 0, 1) ** 2 * (3 - 2 * np.clip((x - a) / (b - a), 0, 1))
    near = (1 - dist)[..., None]
    if MODE == 'nuit':
        # 1) clair de lune : tout est sombre et froid
        base = (lum ** 1.55)[..., None] * np.array([0.17, 0.23, 0.40])
        # 2) projecteurs : seules les faces de pierre claires et chaudes s'allument, en flaques de lumière
        stone = gaussian_filter(np.clip((r - b + 0.01) * 6, 0, 1), 2)
        lit = sm(lum, 0.30, 0.80) * stone * (1 - 0.85 * dist)
        flood = (lum ** 1.7)[..., None] * np.array([1.25, 0.66, 0.26]) * lit[..., None]
        o = base * (1 - 0.6 * lit[..., None]) + flood
        # 3) halo des projecteurs (bloom) : la lumière déborde un peu dans l'air
        hl = np.clip(flood.mean(-1) - 0.18, 0, 1)
        o = o + (gaussian_filter(hl, 10) * 0.55 + gaussian_filter(hl, 38) * 0.35)[..., None] * np.array([1.0, 0.55, 0.22])
        # 4) la ville au loin : sombre, piquée de fenêtres éclairées
        th = lum - grey_opening(lum, size=(5, 5))
        lights = np.clip((th - 0.10) * 7, 0, 1) * np.clip(dist * 1.6 - 0.3, 0, 1)
        lights = gaussian_filter(lights, 0.7) * 0.9 + gaussian_filter(lights, 4) * 1.0
        o = o * (1 - 0.55 * dist[..., None]) + lights[..., None] * np.array([1.0, 0.6, 0.25])
        o = o + sky_rgb_h * 0.22 * dist[..., None] + 0.008 * np.array([0.2, 0.35, 0.8])
    else:
        # soir : soleil couché, la pierre garde un reflet doré mais n'est plus « en plein jour »
        lift = sm(lum, 0.05, 0.9)[..., None]
        sh = np.array([0.30, 0.25, 0.42]); hi = np.array([1.05, 0.70, 0.45])
        o = (f ** 1.45) * (sh * (1 - lift) + hi * lift) * 0.95
        sat = o.mean(-1, keepdims=True); o = sat + (o - sat) * 1.15
        hl = np.clip(o.mean(-1) - 0.45, 0, 1)                         # léger halo doré sur les faces claires
        o = o + gaussian_filter(hl, 25)[..., None] * np.array([0.5, 0.28, 0.12])
        o = o * (1 - 0.4 * dist[..., None]) + sky_rgb_h * 0.5 * dist[..., None]
    return np.clip(o * vig, 0, 1)

def read_frames(path, sel=None):
    vf = 'format=rgb24' if sel is None else "select='" + '+'.join(f'eq(n\\,{i})' for i in sel) + "',format=rgb24"
    p = subprocess.Popen(['ffmpeg', '-v', 'error', '-i', path, '-vf', vf, '-fps_mode', 'passthrough', '-f', 'rawvideo', '-'], stdout=subprocess.PIPE)
    while True:
        b = p.stdout.read(W * H * 3)
        if len(b) < W * H * 3: break
        yield np.frombuffer(b, np.uint8).reshape(H, W, 3).astype(np.float32) / 255

def frame(i, f, s):
    m = up(M[i], f); hz = P['horizon'][i]
    row = int(np.clip(hz - 6, 0, H - 1)); sky_h = s[row].mean(0)        # couleur du ciel sur l'horizon
    o = grade(f, hz, sky_h)
    o = o * (1 - m) + s * m
    return (np.clip(o, 0, 1) * 255 + 0.5).astype(np.uint8)

if OUT.startswith('frames:'):
    from PIL import Image
    sel = [int(x) for x in OUT[7:].split(',')]
    for i, f in zip(sel, read_frames(SRC, sel)):
        s = np.asarray(Image.open(SKY % i).convert('RGB'), np.float32) / 255
        Image.fromarray(frame(i, f, s)).save(f'{D}/{MODE}_{i}.png')
else:
    enc = subprocess.Popen(['ffmpeg', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{W}x{H}', '-r', '30', '-i', '-',
                            '-c:v', 'libx264', '-preset', 'slow', '-crf', '20', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', OUT], stdin=subprocess.PIPE)
    for i, (f, s) in enumerate(zip(read_frames(SRC), read_frames(SKY))):
        enc.stdin.write(frame(i, f, s).tobytes())
        if i % 100 == 0: print(MODE, i, flush=True)
    enc.stdin.close(); enc.wait()
