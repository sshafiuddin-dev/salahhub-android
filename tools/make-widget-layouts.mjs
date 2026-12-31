// Writes the transparent, Rounded and Liquid Glass versions of the home-screen widget layouts from the paper ones, so the looks never drift
// apart: res/layout/widget_<name>_white.xml (white text) and widget_<name>_dark.xml (dark text). No card, the looks'
// colours, and a soft shadow behind every text so it reads over a wallpaper (a widget's shadow cannot be set from code).
// Run after changing any of the paper layouts named below: node tools/make-widget-layouts.mjs
import { readFileSync, writeFileSync } from 'node:fs';

const dir = new URL('../app/src/main/res/layout/', import.meta.url);
const CARDS = {
  rounded: { ink: 'ink', muted: 'muted', accent: 'r_green' }, // the header sits on a green card of its own, see heroed()
  liquid: { ink: 'lg_ink', muted: 'lg_muted', accent: 'lg_accent', shadow: 'lg_shadow' },
  liquid_dark: { ink: 'lgd_ink', muted: 'lgd_muted', accent: 'lgd_accent' },
};
// the countdown ring mark per look (drawable/ic_ring*.xml), and the Classic-only rules, which every other look draws transparent
const HERO = new Set(['rounded', 'liquid', 'liquid_dark']);
const RINGS = { white: 'ic_ring_light', dark: 'ic_ring_dark', rounded: 'ic_ring_light', liquid: 'ic_ring_light', liquid_dark: 'ic_ring_light' };
const noRules = (x) => x.replaceAll('@drawable/widget_double_rule', '@android:color/transparent').replaceAll('@color/rule', '@android:color/transparent');
// Rounded and Liquid Glass: the countdown header (tagged "head" in the paper layouts) becomes a green (glass: teal) card on the look's card, with light text
const heroed = (x, look) => x.replace(/(<LinearLayout\b[^>]*?)\s*android:tag="head"([^>]*>)([\s\S]*?<\/LinearLayout>)/, (_, a, b, body) =>
  `${a.replace(/\s*android:padding(Start|End)="[^"]*"/g, '')}\n        android:background="@drawable/widget_hero_${look}" android:paddingStart="12dp" android:paddingEnd="12dp" android:paddingTop="${a.includes('layout_height="match_parent"') ? '2dp' : '6dp'}" android:paddingBottom="${a.includes('layout_height="match_parent"') ? '2dp' : '6dp'}"${b.replace(/\s*android:padding(Start|End)="[^"]*"/g, '')}${body.replaceAll('@color/accent', '@color/r_ink').replaceAll('@color/ink', '@color/r_ink').replaceAll('@color/muted', '@color/r_muted')}`)
  .replace(/android:padding="1[02]dp"/, 'android:padding="8dp"');
const LOOKS = {
  white: { ink: 'w_white_ink', muted: 'w_white_muted', accent: 'w_white_accent', shadow: 'w_white_shadow' },
  dark: { ink: 'w_dark_ink', muted: 'w_dark_muted', accent: 'w_dark_accent', shadow: 'w_dark_shadow' },
};

for (const name of ['widget_next', 'widget_day', 'widget_info', 'widget_card', 'widget_ramadan', 'widget_quran', 'widget_adhkar']) {
  const paper = readFileSync(new URL(`${name}.xml`, dir), 'utf8');
  for (const [look, c] of Object.entries(LOOKS)) {
    let x = paper
      .replace('android:background="@drawable/widget_bg"', 'android:background="@android:color/transparent"')
      .replace('@drawable/widget_card_bg"', `@drawable/widget_card_bg_${look}"`) // the dua and hadith cards keep a see-through card of their own
      .replaceAll('@color/ink', `@color/${c.ink}`).replaceAll('@color/muted', `@color/${c.muted}`).replaceAll('@color/accent', `@color/${c.accent}`)
      .replace('@drawable/ic_ring"', `@drawable/${RINGS[look]}"`)
      .replace(/(<(?:TextView|Chronometer)\b[^>]*?)(\s*\/>)/gs, (_, el, end) =>
        `${el}\n            android:shadowColor="@color/${c.shadow}" android:shadowDy="1" android:shadowRadius="4"${end}`);
    x = noRules(x).replace(/<!--[\s\S]*?-->/, `<!-- Made by tools/make-widget-layouts.mjs from ${name}.xml (${look} text, no card): edit that file and run it again -->`);
    if (x === paper) throw new Error(`${name}: nothing changed`);
    writeFileSync(new URL(`${name}_${look}.xml`, dir), x);
    console.log('wrote', `${name}_${look}.xml`);
  }
  // Rounded and Liquid Glass keep the paper layout on a card of their own: Rounded is the web app's solid green card with cream text,
  // Liquid Glass a see-through fill with a rim, in a light and a dark version
  for (const [look, c] of Object.entries(CARDS)) {
    let r = (look === 'paper' || !HERO.has(look) ? paper : heroed(paper, look))
      .replace('@drawable/widget_bg"', `@drawable/widget_bg_${look}"`)
      .replace('@drawable/widget_card_bg"', `@drawable/widget_card_bg_${look}"`)
      .replaceAll('@color/ink', `@color/${c.ink}`).replaceAll('@color/muted', `@color/${c.muted}`).replaceAll('@color/accent', `@color/${c.accent}`)
      .replace('@drawable/ic_ring"', `@drawable/${RINGS[look]}"`)
      .replace(/<!--[\s\S]*?-->/, `<!-- Made by tools/make-widget-layouts.mjs from ${name}.xml (${look}): edit that file and run it again -->`);
    r = noRules(r);
    if (c.shadow) r = r.replace(/(<(?:TextView|Chronometer)\b[^>]*?)(\s*\/>)/gs, (_, el, end) =>
      `${el}\n            android:shadowColor="@color/${c.shadow}" android:shadowDy="0" android:shadowRadius="3"${end}`);
    if (HERO.has(look)) r = r.replace(/<LinearLayout\b[^>]*widget_hero_[\s\S]*?<\/LinearLayout>/, (b) => b.replace(/\s*android:shadowColor="[^"]*" android:shadowDy="\d" android:shadowRadius="\d"/g, ''));
    if (r === paper) throw new Error(`${name}: nothing changed`);
    writeFileSync(new URL(`${name}_${look}.xml`, dir), r);
    console.log('wrote', `${name}_${look}.xml`);
  }
}

// The widget setup screen's Background slider: each card look's own background from 10% to solid (0% is no background),
// with an array per look that the app picks from. Paper and Rounded are one colour; Liquid Glass keeps its gradient and rim.
const res = new URL('../app/src/main/res/', import.meta.url);
const BACKGROUNDS = {
  paper: { radius: 20, color: 'F3EDE1' },
  rounded: { radius: 28, color: 'F3EDE1' },
  liquid: { radius: 28, from: 'FFFFFF', to: 'FFFFFF', rim: '#B3FFFFFF' },
  liquid_dark: { radius: 28, from: '2A3F66', to: '141F38', rim: '#6678DCEB' },
};
let arrays = '';
for (const [look, b] of Object.entries(BACKGROUNDS)) {
  let items = '';
  for (let pct = 10; pct <= 100; pct += 10) {
    const a = Math.round(pct * 2.55).toString(16).padStart(2, '0').toUpperCase();
    const fill = b.color
      ? `    <solid android:color="#${a}${b.color}" />\n`
      : `    <gradient android:angle="315" android:startColor="#${a}${b.from}" android:endColor="#${a}${b.to}" />\n    <stroke android:width="1dp" android:color="${b.rim}" />\n`;
    writeFileSync(new URL(`drawable/widget_fill_${look}_${pct}.xml`, res),
      `<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/make-widget-layouts.mjs -->\n<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n${fill}    <corners android:radius="${b.radius}dp" />\n</shape>\n`);
    items += `        <item>@drawable/widget_fill_${look}_${pct}</item>\n`;
  }
  arrays += `    <array name="widget_fill_${look}">\n${items}    </array>\n`;
}
writeFileSync(new URL('values/widget_fill.xml', res),
  `<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/make-widget-layouts.mjs -->\n<resources>\n${arrays}</resources>\n`);
console.log('wrote widget_fill backgrounds');
