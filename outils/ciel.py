# Détoure le ciel de chaque image (masque) et mesure le panoramique de la caméra.
# Sortie : ciel.npy (N,270,480) uint8 0-255 (255 = ciel), pan.json (décalage du ciel par image, en px 1920).
import numpy as np, subprocess, json, sys
from scipy import ndimage as nd
SRC, OUT = sys.argv[1], sys.argv[2]
W, H = 480, 270
raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', SRC, '-vf', f'scale={W}:{H}', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'],
                     capture_output=True, check=True).stdout
F = np.frombuffer(raw, np.uint8).reshape(-1, H, W, 3).astype(np.float32) / 255
N = len(F)
print('images', N)

def horizon(f):
    r, g, b = f[..., 0], f[..., 1], f[..., 2]
    lum = .3 * r + .59 * g + .11 * b
    gx = nd.sobel(lum, 1); gy = nd.sobel(lum, 0)
    tex = nd.gaussian_filter(np.hypot(gx, gy), 1.2)
    # ciel : lisse, plutôt bleu ou gris clair, pas de brun/ocre (pierre, terre)
    warm = (r - b)
    cand = (tex < 0.055) & (warm < 0.06) & (lum > 0.28)
    cand = nd.binary_opening(cand, iterations=1)
    # par colonne : premier pixel non-ciel depuis le haut (deux lignes de suite)
    bad = ~cand
    bad2 = bad & np.roll(bad, -1, 0)
    hz = np.where(bad2.any(0), bad2.argmax(0), H).astype(np.float32)
    hz[~cand[0]] = 0            # colonne qui ne commence pas par du ciel
    return hz

hz = np.stack([horizon(f) for f in F])
# coupes de plan
d = np.array([0] + [np.abs(F[i] - F[i - 1]).mean() for i in range(1, N)])
cuts = [0] + [i for i in range(1, N) if d[i] > 0.08] + [N]
print('coupes', cuts)
# lissage : horizontal (médiane étroite, garde les tours) puis temporel dans chaque plan
hz = nd.median_filter(hz, size=(1, 5))
for a, b in zip(cuts[:-1], cuts[1:]):
    hz[a:b] = nd.median_filter(hz[a:b], size=(9, 1), mode='nearest')
    hz[a:b] = nd.gaussian_filter1d(hz[a:b], 2.0, axis=0, mode='nearest')
# masque doux : 1 au-dessus de l'horizon, fondu de 3 px (12 px en 1080p)
yy = np.arange(H, dtype=np.float32)[None, :, None]
M = np.clip((hz[:, None, :] - yy) / 3.0 + 0.5, 0, 1)
np.save(OUT + '/ciel.npy', (M * 255).astype(np.uint8))
# panoramique : décalage horizontal de la bande juste sous l'horizon (ville lointaine), corrélation de phase
pan = [[0.0, 0.0]]
for i in range(1, N):
    if i in cuts:
        pan.append(list(pan[-1])); continue
    y0 = int(np.clip(np.median(hz[i]), 10, H - 40))
    A = F[i - 1, y0:y0 + 30].mean(2); B = F[i, y0:y0 + 30].mean(2)
    fa, fb = np.fft.fft2(A - A.mean()), np.fft.fft2(B - B.mean())
    c = np.fft.ifft2(fa * np.conj(fb) / (np.abs(fa * np.conj(fb)) + 1e-9)).real
    dy, dx = np.unravel_index(c.argmax(), c.shape)
    dx = dx - c.shape[1] if dx > c.shape[1] // 2 else dx
    dy = dy - c.shape[0] if dy > c.shape[0] // 2 else dy
    pan.append([pan[-1][0] - dx * 4.0, pan[-1][1] - dy * 4.0])
pan = np.array(pan)
for a, b in zip(cuts[:-1], cuts[1:]):
    pan[a:b] = nd.gaussian_filter1d(pan[a:b], 6, axis=0, mode='nearest')
json.dump({'n': N, 'cuts': cuts, 'pan': pan.round(1).tolist(),
           'horizon': [float(np.median(h)) * 4 for h in hz]}, open(OUT + '/pan.json', 'w'))
print('pan x min/max', pan[:, 0].min(), pan[:, 0].max())
