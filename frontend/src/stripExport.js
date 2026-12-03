import {
  HATCH, STATES, axisTicks, jumpLabel, kmLabel, saveBlob,
} from './stripCommon.js';

// Wide enough that a 100 m stretch of a 20 km package is still about 9 pixels.
const WIDTH = 2000;
const LEFT = 200;
const BAR_WIDTH = 1640;
const TOP = 90;
const ROW = 44;
const BAR = 32;

const escape = (text) => String(text).replace(/[&<>"]/g,
  (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

const text = (x, y, value, extra = '') =>
  `<text x="${x}" y="${y}" ${extra}>${escape(value)}</text>`;

/** A complete picture of the strip view: title, every layer, axis and legend. */
export function stripSvg(strip, when) {
  const layers = [...strip.layers].reverse();
  const x = (m) => LEFT + (m / strip.lengthM) * BAR_WIDTH;
  const jump = jumpLabel(strip);
  const top = TOP + (jump ? 24 : 0);
  const axisY = top + layers.length * ROW + 18;
  const height = axisY + 70;

  const rows = layers.map((layer, i) => {
    const y = top + i * ROW;
    const bars = layer.segments.map((s) =>
      `<rect x="${x(s.fromM)}" y="${y}" width="${x(s.toM) - x(s.fromM)}" height="${BAR}" `
      + `fill="${STATES[s.state].fill}" stroke="#fff" stroke-width="1"/>`).join('');
    return text(20, y + 22, layer.name) + bars
      + text(LEFT + BAR_WIDTH + 20, y + 22, kmLabel(layer.approvedKm));
  }).join('');

  // Labels need about 70 pixels each.
  let axis = axisTicks(strip, 1000, (70 / BAR_WIDTH) * strip.lengthM)
    .map((t) => text(x(t.m), axisY, t.label, 'text-anchor="middle" font-size="14" fill="#555"'))
    .join('');
  if (jump) {
    const at = x(strip.jumpAtM);
    axis += `<line x1="${at}" x2="${at}" y1="${top - 6}" y2="${top + layers.length * ROW - 8}" `
      + 'stroke="#191919" stroke-width="2" stroke-dasharray="6 4"/>'
      + text(at, top - 12, jump, 'text-anchor="middle" font-size="15"');
  }

  const legend = Object.values(STATES).map((s, i) => {
    const left = LEFT + i * 220;
    return `<rect x="${left}" y="${axisY + 24}" width="20" height="20" fill="${s.fill}"/>`
      + text(left + 30, axisY + 40, s.label);
  }).join('');

  return `<svg xmlns="http://www.w3.org/2000/svg" width="${WIDTH}" height="${height}" `
    + 'font-family="Arial, sans-serif" font-size="18" fill="#191919">'
    + '<defs><pattern id="rejected-hatch" width="8" height="8" patternUnits="userSpaceOnUse" '
    + `patternTransform="rotate(45)"><rect width="8" height="8" fill="${HATCH.colour}"/>`
    + `<line x1="0" y1="0" x2="0" y2="8" stroke="${HATCH.stripe}" stroke-width="3"/></pattern></defs>`
    + `<rect width="100%" height="100%" fill="#fff"/>`
    + text(20, 38, `${strip.packageCode} strip view`, 'font-size="28" font-weight="bold"')
    + text(20, 66, when, 'font-size="16" fill="#555"')
    + rows + axis + legend + '</svg>';
}

export async function exportStripPng(strip) {
  const now = new Date();
  const svg = stripSvg(strip,
    `Exported ${now.toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' })}`);
  const image = new Image();
  image.src = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
  await image.decode();
  const canvas = document.createElement('canvas');
  canvas.width = image.width;
  canvas.height = image.height;
  canvas.getContext('2d').drawImage(image, 0, 0);
  const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'));
  if (!blob) throw new Error('The browser could not create the picture');
  // The date in the file name is the local one.
  const day = now.toLocaleDateString('en-CA');
  saveBlob(blob, `roadflow-${strip.packageCode}-strip-${day}.png`);
}
