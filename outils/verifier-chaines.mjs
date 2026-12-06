// Vérifie que chaque chaîne en direct de l'appli répond encore.
// Usage : node outils/verifier-chaines.mjs [rapport.txt]
// Les chaînes YouTube (champ yt) ne sont pas testées : leur direct change d'identifiant tout seul.
// Le rapport liste les chaînes muettes ; une notification macOS donne le résultat si le Mac le permet.
import fs from 'node:fs';
import path from 'node:path';
import { execFile } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const ici = path.dirname(fileURLToPath(import.meta.url));
const fichier = path.join(ici, '..', 'app', 'assets', 'www', 'channels.js');
const rapport = process.argv[2] || path.join(ici, 'verification-chaines.txt');

const liste = fs.readFileSync(fichier, 'utf8').match(/window\.CHANNELS=(\[.*?\]);/s);
const chaines = JSON.parse(liste[1]).filter(c => c.u);

async function lire(url, ms = 15000) {
  const r = await fetch(url, { signal: AbortSignal.timeout(ms), redirect: 'follow' });
  if (!r.ok) throw new Error('HTTP ' + r.status);
  // une radio est un flux sans fin : la réponse suffit, on ne lit pas le contenu
  if (!/mpegurl|text|json|octet/i.test(r.headers.get('content-type') || 'text') && !/\.m3u8?(\?|$)/.test(url)) {
    r.body?.cancel(); return { texte: '', url: r.url };
  }
  return { texte: await r.text(), url: r.url };
}

// Un flux est vivant si sa liste répond et, pour une liste « maître », si sa première qualité répond aussi.
async function tester(c) {
  for (let essai = 0; essai < 2; essai++) {
    try {
      const { texte, url } = await lire(c.u);
      if (!texte.startsWith('#EXTM3U')) {
        // radios en direct (mp3, aac) : une réponse 200 suffit
        if (!/\.m3u8?(\?|$)/.test(c.u)) return null;
        throw new Error('pas une liste de lecture');
      }
      const variante = texte.split('\n').find(l => l && !l.startsWith('#'));
      if (variante && /#EXT-X-STREAM-INF/.test(texte)) {
        const v = await lire(new URL(variante.trim(), url).href);
        if (!v.texte.startsWith('#EXTM3U')) throw new Error('qualité muette');
      }
      return null;
    } catch (e) {
      if (essai === 1) return e.name === 'TimeoutError' ? 'ne répond pas' : e.cause?.code === 'CERT_HAS_EXPIRED' ? 'certificat expiré' : (e.cause?.code || e.message);
      await new Promise(r => setTimeout(r, 5000));
    }
  }
}

const mortes = [];
for (let i = 0; i < chaines.length; i += 6) {
  const lot = chaines.slice(i, i + 6);
  const res = await Promise.all(lot.map(tester));
  res.forEach((err, j) => { if (err) mortes.push(`${lot[j].n} (${lot[j].a}) · ${lot[j].t} · ${err}\n    ${lot[j].u}`); });
}

const date = new Date().toLocaleString('fr-FR');
const texte = mortes.length
  ? `Vérification du ${date} : ${mortes.length} chaîne(s) sur ${chaines.length} ne répondent plus.\n\n${mortes.join('\n')}\n`
  : `Vérification du ${date} : les ${chaines.length} chaînes répondent.\n`;
fs.writeFileSync(rapport, texte);
console.log(texte);

if (process.platform === 'darwin') {
  const msg = mortes.length ? `${mortes.length} chaîne(s) ne répondent plus. Rapport : ${path.basename(rapport)}` : `Les ${chaines.length} chaînes répondent.`;
  execFile('osascript', ['-e', `display notification ${JSON.stringify(msg)} with title "Citadelle d'Alep"`], () => {});
}
