import { z } from 'zod';

export const HexColorSchema = z.string().regex(
  /^#(?:[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$/,
  'Must be a valid #RRGGBB or #RRGGBBAA color',
);