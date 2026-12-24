#!/usr/bin/env python3
"""Ícones do Android a partir da logo: adaptativo, monocromático (ícone temático) e os antigos."""
import cv2, numpy as np, pathlib
H = pathlib.Path(__file__).parent; RES = H.parent.parent / 'android/app/src/main/res'
im = cv2.imread(str(H / 'logo_escuro.png')); n = im.shape[0]
navy = np.median(np.concatenate([im[:12].reshape(-1, 3), im[-12:].reshape(-1, 3)]), axis=0)
print('fundo #%02X%02X%02X' % tuple(int(v) for v in navy[::-1]))
def fit(size, frac):
    """arte centralizada ocupando [frac] do lado, com a borda diluída no fundo"""
    k = int(size * frac); a = cv2.resize(im, (k, k), interpolation=cv2.INTER_AREA).astype(np.float32)
    d = np.minimum.outer(np.minimum(np.arange(k), k - 1 - np.arange(k)), np.full(k, k)); d = np.minimum(d, d.T)
    m = np.clip(d / (k * .02), 0, 1)[..., None]; out = np.full((size, size, 3), navy, np.float32); o = (size - k) // 2
    out[o:o + k, o:o + k] = a * m + navy * (1 - m); return out.round().astype(np.uint8)
D = RES / 'drawable'
cv2.imwrite(str(D / 'ic_launcher_foreground.png'), fit(432, .655))      # a máscara mostra 72 de 108
b, g, r = [c.astype(int) for c in cv2.split(fit(432, .655))]
light = np.clip((np.maximum(r, g) - 90) / 90, 0, 1) * (r > b - 5)       # creme e amarelo; a mancha azul fica fora
cv2.imwrite(str(D / 'ic_launcher_monochrome.png'), np.dstack([np.zeros((432, 432, 3), np.uint8), (light * 255).astype(np.uint8)]))
for name, s in (('m', 48), ('h', 72), ('xh', 96), ('xxh', 144), ('xxxh', 192)):
    base = fit(s * 4, .93); yy, xx = np.mgrid[:s * 4, :s * 4] - s * 2 + .5
    rad = s * 4 * .2; q = np.hypot(np.maximum(abs(xx) - (s * 2 - rad), 0), np.maximum(abs(yy) - (s * 2 - rad), 0)) <= rad
    for f, mask in (('ic_launcher', q), ('ic_launcher_round', np.hypot(xx, yy) <= s * 2)):
        a = np.dstack([base, mask.astype(np.uint8) * 255]); cv2.imwrite(str(RES / f'mipmap-{name}dpi' / f'{f}.png'), cv2.resize(a, (s, s), interpolation=cv2.INTER_AREA))
