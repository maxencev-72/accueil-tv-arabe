# Outils : fabriquer un fond vidéo animé

Ces outils ne servent pas à faire marcher l'appli. Ils servent à **fabriquer votre propre vidéo de fond**
à partir d'une vidéo filmée de jour, par exemple un plan de drone sur votre ville. Ils détourent le ciel,
mesurent comment la caméra bouge, puis remplacent le ciel par un crépuscule ou une nuit étoilée dessinés
avec [Remotion](https://www.remotion.dev). La lune et les étoiles suivent ainsi les mouvements de la caméra.

N'utilisez que des vidéos que vous avez le droit de redistribuer : les vôtres, ou celles sous licence libre
(Pexels, Wikimedia Commons…). Une vidéo prise sur YouTube n'en fait pas partie, même si elle est très belle.

Il vous faut Python 3 avec `numpy`, `scipy` et `Pillow`, `ffmpeg`, et Node.js pour Remotion.

```bash
python3 ciel.py ma-video.mp4 travail/        # masque du ciel (ciel.npy) + horizon (pan.json)
python3 pan.py  ma-video.mp4 travail/        # mouvement de la caméra, ajouté dans pan.json
cp travail/pan.json fond-remotion/public/pan.json
cd fond-remotion && npm install && npx remotion render src/index.ts CielSoir ../travail/ciel.mp4
cd .. && python3 compose.py soir ma-video.mp4 travail/ciel.mp4 travail/ fond-soir.mp4
```

Le `pan.json` fourni est celui de la vidéo Pexels de l'appli : le studio Remotion (`npm run studio`)
s'ouvre donc directement. Mettez ensuite `fond-soir.mp4` dans `app/assets/www/vid/`, avec une image
`fond-soir.jpg` (la première image de la vidéo), et ajoutez `'vid:fond-soir'` dans `SETS` (dans `index.html`).

Remotion est gratuit pour un particulier ou une petite équipe : voir [leurs conditions](https://www.remotion.dev/license).
