import React, { useLayoutEffect, useRef } from 'react';
import { AbsoluteFill, random, useCurrentFrame } from 'remotion';
import { noise3D } from '@remotion/noise';
import pan from '../public/pan.json';

// Ciel de remplacement pour la vidéo aérienne d'Alep. Il suit l'horizon et le panoramique
// mesurés dans la vidéo (pan.json), pour que les étoiles, la lune et les nuages restent
// accrochés au paysage quand le drone bouge. La vidéo, détourée, est posée par-dessus ensuite.
type Mode = 'soir' | 'nuit';
const W = 1920, H = 1080;
const plan = (f: number) => { let k = 0; while (k + 1 < pan.cuts.length && pan.cuts[k + 1] <= f) k++; return k; };

const PAL: Record<Mode, { stops: [number, string][]; glow: string; halo: string; cloud: [number, number, number]; cloudA: number }> = {
  // Juste après le coucher : bleu profond en haut, mauve, puis rose et or sur l'horizon.
  soir: { stops: [[0, '#1a2550'], [0.38, '#3f3f78'], [0.62, '#8a5a86'], [0.8, '#d9827a'], [0.92, '#f3a868'], [1, '#ffd08a']],
          glow: 'rgba(255,196,120,0.55)', halo: 'rgba(255,150,90,0.25)', cloud: [255, 170, 140], cloudA: 0.42 },
  // Nuit claire : bleu nuit presque noir, horizon un peu éclairé par la ville.
  nuit: { stops: [[0, '#02040c'], [0.45, '#07112a'], [0.75, '#0f1d3d'], [0.92, '#1d2a4c'], [1, '#3a3446']],
          glow: 'rgba(255,170,90,0.10)', halo: 'rgba(150,175,255,0.10)', cloud: [120, 140, 185], cloudA: 0.22 },
};

export const Ciel: React.FC<{ mode: Mode }> = ({ mode }) => {
  const f = useCurrentFrame();
  const ref = useRef<HTMLCanvasElement>(null);
  const low = useRef<HTMLCanvasElement | null>(null);
  useLayoutEffect(() => {
    const c = ref.current!.getContext('2d')!;
    const p = PAL[mode];
    const k = plan(f), f0 = pan.cuts[k];
    const hz = Math.max(60, pan.horizon[f]);             // ligne d'horizon (px)
    const [px, py] = pan.pan[f];
    const dy = pan.horizon[f] - pan.horizon[f0];         // le ciel suit l'horizon
    // 1) dégradé, calé sur l'horizon : l'horizon est toujours chaud, le zénith toujours sombre
    const top = hz - Math.max(620, Math.min(950, hz * 1.6));
    const g = c.createLinearGradient(0, top, 0, hz + 30);
    p.stops.forEach(([o, col]) => g.addColorStop(o, col));
    c.fillStyle = g; c.fillRect(0, 0, W, H);
    // 2) lueur : soleil couché (soir) ou ville (nuit), qui glisse avec le panoramique
    const gx = (mode === 'soir' ? 0.3 : 0.55) * W - px * 0.9 + (random(`g${k}`) - 0.5) * 500;
    const rg = c.createRadialGradient(gx, hz + 20, 0, gx, hz + 20, mode === 'soir' ? 900 : 1300);
    rg.addColorStop(0, p.glow); rg.addColorStop(0.35, p.halo); rg.addColorStop(1, 'rgba(0,0,0,0)');
    c.fillStyle = rg; c.fillRect(0, 0, W, H);
    // 3) étoiles (nuit, et la première étoile du soir)
    const n = mode === 'nuit' ? 520 : 14;
    for (let i = 0; i < n; i++) {
      const sx = random(`x${k}-${i}`) * (W + 600) - 300 - px * 0.9;
      const sy = random(`y${k}-${i}`) * (hz + 150) - 150 + dy;
      if (sy > hz - 6 || sx < -4 || sx > W + 4) continue;
      const mag = Math.pow(random(`m${k}-${i}`), 3.2);   // beaucoup de petites, peu de brillantes
      const tw = 0.72 + 0.28 * noise3D('tw', i * 0.37, k, f * 0.045);   // scintillement
      const fade = Math.min(1, (hz - sy) / (mode === 'nuit' ? 260 : 380)); // brume près de l'horizon
      const a = (mode === 'nuit' ? 0.25 + 0.75 * mag : 0.15 + 0.6 * mag) * tw * fade;
      const r = 0.55 + 1.5 * mag;
      const warm = random(`c${k}-${i}`);
      c.fillStyle = `rgba(${warm > 0.8 ? '255,226,196' : warm < 0.2 ? '205,220,255' : '240,244,255'},${a})`;
      c.beginPath(); c.arc(sx, sy, r, 0, Math.PI * 2); c.fill();
      if (mag > 0.55) {                                   // halo des plus brillantes
        const hg = c.createRadialGradient(sx, sy, 0, sx, sy, r * 7);
        hg.addColorStop(0, `rgba(220,230,255,${a * 0.35})`); hg.addColorStop(1, 'rgba(0,0,0,0)');
        c.fillStyle = hg; c.fillRect(sx - r * 7, sy - r * 7, r * 14, r * 14);
      }
    }
    if (mode === 'soir') {                               // Vénus, bien visible au crépuscule
      const vx = 0.72 * W - px * 0.9, vy = hz * 0.42 + dy * 0.2;
      const vg = c.createRadialGradient(vx, vy, 0, vx, vy, 14);
      vg.addColorStop(0, 'rgba(255,250,235,0.95)'); vg.addColorStop(0.25, 'rgba(255,240,215,0.5)'); vg.addColorStop(1, 'rgba(255,230,200,0)');
      c.fillStyle = vg; c.fillRect(vx - 14, vy - 14, 28, 28);
    }
    // 4) lune (nuit) : disque légèrement marbré + grand halo froid
    if (mode === 'nuit' && hz > 170) {
      const mx = 0.6 * W - px * 0.9, my = Math.max(70, hz * 0.38) + dy * 0.15, R = 24;
      const halo = c.createRadialGradient(mx, my, R, mx, my, 420);
      halo.addColorStop(0, 'rgba(190,205,240,0.28)'); halo.addColorStop(0.3, 'rgba(150,170,220,0.10)'); halo.addColorStop(1, 'rgba(0,0,0,0)');
      c.fillStyle = halo; c.fillRect(0, 0, W, H);
      // disque doux dessiné à part puis posé avec un léger flou : mers sombres, bord assombri
      const mc = document.createElement('canvas'); mc.width = mc.height = 2 * R + 4;
      const m2 = mc.getContext('2d')!, mi = m2.createImageData(2 * R + 4, 2 * R + 4);
      for (let yy = -R - 2; yy < R + 2; yy++) for (let xx = -R - 2; xx < R + 2; xx++) {
        const d = Math.hypot(xx, yy); const edge = Math.max(0, Math.min(1, R + 0.5 - d)); if (!edge) continue;
        const mers = Math.max(0, noise3D('mers', xx * 0.045 + 3, yy * 0.045, 1)) * 0.16;
        const m = 0.95 + 0.04 * noise3D('lune', xx * 0.12, yy * 0.12, 0) - mers;
        const limb = 0.82 + 0.18 * Math.sqrt(Math.max(0, 1 - (d / R) ** 2));
        const v = 246 * m * limb, o = ((yy + R + 2) * (2 * R + 4) + xx + R + 2) * 4;
        mi.data[o] = v; mi.data[o + 1] = v - 2; mi.data[o + 2] = v - 10; mi.data[o + 3] = edge * 255;
      }
      m2.putImageData(mi, 0, 0);
      c.save(); c.filter = 'blur(0.5px)'; c.drawImage(mc, mx - R - 2, my - R - 2); c.restore();
    }
    // 5) voiles de nuages, très légers, qui dérivent ; éclairés par dessous le soir
    if (!low.current) { low.current = document.createElement('canvas'); low.current.width = 240; low.current.height = 135; }
    const l = low.current.getContext('2d')!, img = l.createImageData(240, 135);
    const [cr, cg, cb] = p.cloud;
    for (let y = 0; y < 135; y++) {
      const Y = y * 8; const rel = (hz - Y) / Math.max(1, hz);          // 0 sur l'horizon, 1 en haut
      const band = rel > 0 && rel < 1 ? Math.sin(Math.min(1, rel * 1.6) * Math.PI) : 0;
      for (let x = 0; x < 240; x++) {
        const X = x * 8 + px * 0.9;
        let v = 0, a = 1, fr = 1 / 520;
        for (let o = 0; o < 4; o++) { v += a * noise3D(`n${o}`, X * fr + f * 0.0009, Y * fr * 2.6, k * 3 + o); a *= 0.5; fr *= 2.1; }
        const d = Math.max(0, v - 0.18) * 1.9 * band;
        const i = (y * 240 + x) * 4;
        img.data[i] = cr; img.data[i + 1] = cg; img.data[i + 2] = cb; img.data[i + 3] = Math.min(255, d * 255 * p.cloudA);
      }
    }
    l.putImageData(img, 0, 0);
    c.save(); c.filter = 'blur(10px)'; c.drawImage(low.current, 0, 0, W, H); c.restore();
  }, [f, mode]);
  return (
    <AbsoluteFill style={{ background: '#000' }}>
      <canvas ref={ref} width={W} height={H} />
    </AbsoluteFill>
  );
};
