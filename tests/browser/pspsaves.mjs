// The in-browser launch screen's rule for a .zip save (app/assets/tv.js, 6d), tried without a browser: the rule's own
// lines are cut out of tv.js and run. A stream seat's save archive is never started from; RomM 5.6's in-browser PSP
// save (the game's save folders as a zip) is. Read in RomM's source, 5.6.0-alpha.1: its player names such a save
// "<rom>.zip" and files it under the emulator "ppsspp"; a seat's archive ends in ".saves.zip" (BROKER_ARCHIVE_SUFFIX).
//   node tests/browser/pspsaves.mjs [path to another tv.js]
// The last line is "psp saves: N passed" (exit 0) or the cases that failed (exit 1).
import fs from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const file = process.argv[2] || fileURLToPath(new URL('../../app/assets/tv.js', import.meta.url));
const js = fs.readFileSync(file, 'utf8');
const from = js.indexOf('  var ZIP = '), to = js.indexOf('  function isEjsLaunch()');
if (from < 0 || to < from) { console.log('psp saves: the rule (var ZIP ... archiveSave) is not in ' + file + ' any more'); process.exit(1); }
const archiveSave = vm.runInNewContext(js.slice(from, to) + '; archiveSave');

const cases = [
  // name, RomM's "emulator" for it, kept out?, why
  ['Contra.srm', 'fceumm', false, 'a battery save'],
  ['Contra.srm', undefined, false, 'a battery save the list says nothing of'],
  ['Lumines (USA).zip', 'ppsspp', false, "RomM 5.6's in-browser PSP save"],
  ['Lumines (USA).ZIP', 'PPSSPP', false, 'the same, in capitals'],
  ['Lumines (USA) [ppsspp 2026-12-30 18-02-11].saves.zip', 'ppsspp', true, "a PSP seat's archive, whatever made it"],
  ['Mario 64 [retroarch 2026-12-10 09-00-00].saves.zip', 'retroarch', true, "a RetroArch seat's archive"],
  ['Pikmin 2 [dolphin 2026-12-03 17-25-33].SAVES.ZIP', 'dolphin', true, 'the mark in capitals'],
  ['Lumines (USA).zip', undefined, true, "a zip RomM's list says nothing of: not known, kept out"],
  ['Lumines (USA).zip', null, true, 'a zip with no emulator named'],
  ['Lumines (USA).zip', '', true, 'a zip with an empty emulator'],
  ['Zelda.zip', 'snes9x', true, "a zip another emulator's save was filed as"],
  ['Zelda.zip', 'constructor', true, 'a name that is no emulator'],
  ['Lumines.saves.zip.srm', 'ppsspp', false, 'not a zip at all'],
];
const failed = [];
for (const [name, madeBy, out, why] of cases) {
  const got = archiveSave(name, madeBy);
  if (got !== out) failed.push(`${why}: ${name} (${madeBy}) expected ${out ? 'kept out' : 'usable'}, was ${got ? 'kept out' : 'usable'}`);
}
if (failed.length) { for (const f of failed) console.log('FAIL  ' + f); console.log('PSP SAVES FAILED: ' + failed.length + ' of ' + cases.length); process.exit(1); }
console.log('psp saves: ' + cases.length + ' passed');
