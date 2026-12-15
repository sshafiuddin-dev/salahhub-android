// Writes the transparent and Rounded versions of the home-screen widget layouts from the paper ones, so the looks never drift
// apart: res/layout/widget_<name>_white.xml (white text) and widget_<name>_dark.xml (dark text). No card, the looks'
// colours, and a soft shadow behind every text so it reads over a wallpaper (a widget's shadow cannot be set from code).
// Run after changing any of the paper layouts named below: node tools/make-widget-layouts.mjs
import { readFileSync, writeFileSync } from 'node:fs';

const dir = new URL('../app/src/main/res/layout/', import.meta.url);
const LOOKS = {
  white: { ink: 'w_white_ink', muted: 'w_white_muted', accent: 'w_white_accent', shadow: 'w_white_shadow' },
  dark: { ink: 'w_dark_ink', muted: 'w_dark_muted', accent: 'w_dark_accent', shadow: 'w_dark_shadow' },
};

for (const name of ['widget_next', 'widget_day', 'widget_info', 'widget_card', 'widget_ramadan']) {
  const paper = readFileSync(new URL(`${name}.xml`, dir), 'utf8');
  for (const [look, c] of Object.entries(LOOKS)) {
    let x = paper
      .replace('android:background="@drawable/widget_bg"', 'android:background="@android:color/transparent"')
      .replace('@drawable/widget_card_bg"', `@drawable/widget_card_bg_${look}"`) // the dua and hadith cards keep a see-through card of their own
      .replaceAll('@color/ink', `@color/${c.ink}`).replaceAll('@color/muted', `@color/${c.muted}`).replaceAll('@color/accent', `@color/${c.accent}`)
      .replace(/(<(?:TextView|Chronometer)\b[^>]*?)(\s*\/>)/gs, (_, el, end) =>
        `${el}\n            android:shadowColor="@color/${c.shadow}" android:shadowDy="1" android:shadowRadius="4"${end}`);
    x = x.replace(/<!--[\s\S]*?-->/, `<!-- Made by tools/make-widget-layouts.mjs from ${name}.xml (${look} text, no card): edit that file and run it again -->`);
    if (x === paper) throw new Error(`${name}: nothing changed`);
    writeFileSync(new URL(`${name}_${look}.xml`, dir), x);
    console.log('wrote', `${name}_${look}.xml`);
  }
  // Rounded keeps the paper layout and its card: rounder corners, a green accent and a green countdown
  const r = paper
    .replace('@drawable/widget_bg"', '@drawable/widget_bg_rounded"')
    .replace('@drawable/widget_card_bg"', '@drawable/widget_card_bg_rounded"')
    .replaceAll('@color/accent', '@color/r_accent')
    .replace(/<Chronometer\b[^>]*>/g, (el) => el.replace('@color/ink', '@color/r_accent'))
    .replace(/<!--[\s\S]*?-->/, `<!-- Made by tools/make-widget-layouts.mjs from ${name}.xml (rounded): edit that file and run it again -->`);
  if (r === paper) throw new Error(`${name}: nothing changed`);
  writeFileSync(new URL(`${name}_rounded.xml`, dir), r);
  console.log('wrote', `${name}_rounded.xml`);
}
