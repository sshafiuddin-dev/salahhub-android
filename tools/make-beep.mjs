// Writes app/src/main/assets/audio/beep.wav from the web app's own beepWav(), so the soft beep sounds the same.
// Run: node tools/make-beep.mjs /path/to/salahhub
import { writeFileSync } from 'node:fs';
const web = process.argv[2];
if (!web) throw new Error('usage: node tools/make-beep.mjs /path/to/salahhub');
const { beepWav } = await import(`${web}/logic.js`);
const out = new URL('../app/src/main/assets/audio/beep.wav', import.meta.url);
writeFileSync(out, new Uint8Array(beepWav()));
console.log('wrote', out.pathname);
