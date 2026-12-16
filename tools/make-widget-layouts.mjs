// Writes the transparent, Rounded and Liquid Glass versions of the home-screen widget layouts from the paper ones, so the looks never drift
// apart: res/layout/widget_<name>_white.xml (white text) and widget_<name>_dark.xml (dark text). No card, the looks'
// colours, and a soft shadow behind every text so it reads over a wallpaper (a widget's shadow cannot be set from code).
// Run after changing any of the paper layouts named below: node tools/make-widget-layouts.mjs
import { readFileSync, writeFileSync } from 'node:fs';

const dir = new URL('../app/src/main/res/layout/', import.meta.url);
const CARDS = {
  rounded: { ink: 'r_ink', muted: 'r_muted', accent: 'r_ink' },
  liquid: { ink: 'lg_ink', muted: 'lg_muted', accent: 'lg_accent', shadow: 'lg_shadow' },
  liquid_dark: { ink: 'lgd_ink', muted: 'lgd_muted', accent: 'lgd_accent' },
};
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
  // Rounded and Liquid Glass keep the paper layout on a card of their own: Rounded is the web app's solid green card with cream text,
  // Liquid Glass a see-through fill with a rim, in a light and a dark version
  for (const [look, c] of Object.entries(CARDS)) {
    let r = paper
      .replace('@drawable/widget_bg"', `@drawable/widget_bg_${look}"`)
      .replace('@drawable/widget_card_bg"', `@drawable/widget_card_bg_${look}"`)
      .replaceAll('@color/ink', `@color/${c.ink}`).replaceAll('@color/muted', `@color/${c.muted}`).replaceAll('@color/accent', `@color/${c.accent}`)
      .replace(/<!--[\s\S]*?-->/, `<!-- Made by tools/make-widget-layouts.mjs from ${name}.xml (${look}): edit that file and run it again -->`);
    if (c.shadow) r = r.replace(/(<(?:TextView|Chronometer)\b[^>]*?)(\s*\/>)/gs, (_, el, end) =>
      `${el}\n            android:shadowColor="@color/${c.shadow}" android:shadowDy="0" android:shadowRadius="3"${end}`);
    if (r === paper) throw new Error(`${name}: nothing changed`);
    writeFileSync(new URL(`${name}_${look}.xml`, dir), r);
    console.log('wrote', `${name}_${look}.xml`);
  }
}
