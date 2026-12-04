import React from 'react';
import { Composition } from 'remotion';
import { Ciel } from './Ciel';
import pan from '../public/pan.json';

// Un ciel par période, à la taille et au rythme de la vidéo aérienne (1920x1080, 30 i/s).
export const Root: React.FC = () => (
  <>
    <Composition id="CielSoir" component={Ciel} durationInFrames={pan.n} fps={30} width={1920} height={1080}
      defaultProps={{ mode: 'soir' as const }} />
    <Composition id="CielNuit" component={Ciel} durationInFrames={pan.n} fps={30} width={1920} height={1080}
      defaultProps={{ mode: 'nuit' as const }} />
  </>
);
