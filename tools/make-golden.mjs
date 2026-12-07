// Writes app/src/test/resources/golden-times.csv: what the web app's own code computes (PrayTimes.js and its clock() for the UTC
// offset) for many methods, places and dates. The Kotlin port must match every row (PrayerTimesTest).
// Run when the web app's times code changes:  node tools/make-golden.mjs /path/to/salahhub
import { writeFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const web = process.argv[2];
if (!web) throw new Error('usage: node tools/make-golden.mjs /path/to/salahhub');
const load = (f) => import(pathToFileURL(`${web}/${f}`).href);
const { default: PrayTimes } = await load('lib/PrayTimes.js');
const { CalculationMethods } = await load('lib/CalculationMethods.js');
const { clock } = await load('logic.js');

const places = [
  [40.38, -74.56, 'America/New_York'], [21.389, 39.857, 'Asia/Riyadh'], [51.507, -0.128, 'Europe/London'],
  [59.913, 10.752, 'Europe/Oslo'], [69.649, 18.956, 'Europe/Oslo'], [-6.2, 106.85, 'Asia/Jakarta'],
  [-33.87, 151.21, 'Australia/Sydney'], [27.717, 85.324, 'Asia/Kathmandu'], [64.147, -21.94, 'Atlantic/Reykjavik'],
];
const dates = [[2026, 1, 1], [2026, 3, 20], [2026, 3, 29], [2026, 6, 21], [2026, 9, 23], [2026, 10, 25], [2026, 12, 21]];
const cases = [...Object.keys(CalculationMethods).map(m => [m, false]), ...['ISNA', 'Karachi', 'Makkah'].map(m => [m, true]), ['NoSuchMethod', false]];
const KEYS = ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'];

const lines = ['method,hanafi,lat,lng,zone,y,m,d,utcOffset,' + KEYS.join(',')];
for (const [method, hanafi] of cases) for (const [lat, lng, zone] of places) for (const [y, m, d] of dates) {
  const pt = PrayTimes(method); // exactly what the web app's dayTimes() does
  pt.setMethod(method);
  pt.adjust({ asr: hanafi ? 'Hanafi' : 'Standard' });
  const offset = clock(new Date(Date.UTC(y, m - 1, d, 17)), zone).offset;
  const t = pt.getTimes([y, m, d], [lat, lng], offset, 0, 'Float');
  // getTimes gives the text '-----' where the sun never reaches the angle; write that as NaN
  lines.push([method, hanafi, lat, lng, zone, y, m, d, offset, ...KEYS.map(k => (typeof t[k] === 'number' ? t[k] : 'NaN'))].join(','));
}
writeFileSync(new URL('../app/src/test/resources/golden-times.csv', import.meta.url), lines.join('\n') + '\n');
console.log(`${lines.length - 1} rows`);
