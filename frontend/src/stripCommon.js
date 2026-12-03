// Shared by the strip view on screen and its PNG export.
// Colour plus a label (and hatching for rejected), so colour is never the only cue.
export const STATES = {
  APPROVED: { label: 'Approved', fill: '#0aac23' },
  AT_RISK: { label: 'At risk', fill: '#7a4fd0' },
  UNDER_INSPECTION: { label: 'Under inspection', fill: '#fbb315' },
  REJECTED: { label: 'Rejected', fill: 'url(#rejected-hatch)' },
  NOT_STARTED: { label: 'Not started', fill: '#e4e4e4' },
};

export const HATCH = { colour: '#dc3c3d', stripe: '#fff' };

export function chainage(metres) {
  return `${Math.floor(metres / 1000)}+${String(metres % 1000).padStart(3, '0')}`;
}

/**
 * Axis ticks at round chainages, as { m: position along the road, label }. After a realignment
 * the chainage jumps back, so some chainages occur twice and are marked BK and AH. A tick that
 * would sit closer than minGap metres to the one before it is left out.
 */
export function axisTicks(strip, step, minGap = 0) {
  const { lengthM, jumpAtM: jumpAt, backToM: backTo } = strip;
  const shift = jumpAt ? jumpAt - backTo : 0;
  const ticks = [];
  for (let c = 0; c <= lengthM - shift; c += step) {
    if (!jumpAt || c < backTo) ticks.push({ m: c, label: chainage(c) });
    else if (c > jumpAt) ticks.push({ m: c + shift, label: chainage(c) });
    else {
      ticks.push({ m: c, label: `${chainage(c)} BK` });
      ticks.push({ m: c + shift, label: `${chainage(c)} AH` });
    }
  }
  ticks.sort((a, b) => a.m - b.m);
  let last = -Infinity;
  return ticks.filter((t) => {
    if (t.m - last < minGap) return false;
    last = t.m;
    return true;
  });
}

/** The text for the line marking a realignment, or null. */
export function jumpLabel({ jumpAtM, backToM }) {
  return jumpAtM ? `Chainage ${chainage(jumpAtM)} BK = ${chainage(backToM)} AH` : null;
}

export function kmLabel(km) {
  return `${km.toFixed(3).replace(/0{1,2}$/, '')} km`;
}

/** Saves a file the app has created or downloaded. */
export function saveBlob(blob, name) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}
