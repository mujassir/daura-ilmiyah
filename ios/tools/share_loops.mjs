// Makes the moving backgrounds of the share videos (docs/share-preview.md) from the scenes in share_loops.html.
//
//     node tools/share_loops.mjs FOLDER [id ...]
//
// Of each scene, vertical and horizontal, into FOLDER:
//   <id>-<cut>-v<n>.mp4   the clip, whose end runs on into its beginning. The apps fetch it when it is chosen: upload it to
//                         content.mujassir.com/share-loops/ (the bucket daura-content) before the app that names it. Never replace one there:
//                         each time a clip is made its number goes up, and its name and checksum are written into loops.json.
// and into Daura/Resources/share-loops:
//   <id>-<cut>.mp4        in place of that, the clip of a scene that has no `clips` in loops.json: it comes with the app
//   <id>-<cut>.jpg        its first picture, for where nothing moves
//   <id>-<cut>-light.png  the brightest each spot of it ever is, from which the app works out the shade behind the words
// The names and their order are in loops.json there. Needs Playwright with Chromium, and ffmpeg with libx265.
import { spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import { once } from 'node:events';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const { chromium } = createRequire(import.meta.url)('playwright');
const out = fileURLToPath(new URL('../Daura/Resources/share-loops/', import.meta.url));
const FPS = 24;
// No picture is out of its order in the file (bframes=0): some players would pause for it each time the clip begins again.
// A spot is four points of the card, as in the apps, and there are two pixels to a point.
const SPOT = 8;

function ffmpeg(args, stdin = 'ignore') {
  const run = spawn('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args], { stdio: [stdin, 'pipe', 'inherit'] });
  const chunks = [];
  run.stdout.on('data', chunk => chunks.push(chunk));
  run.done = once(run, 'close').then(([code]) => { if (code) throw new Error(`ffmpeg ${code}`); return Buffer.concat(chunks); });
  return run;
}

const [folder, ...wanted] = process.argv.slice(2);
if (!folder) throw new Error('Name the folder for the clips that are to be uploaded');
mkdirSync(folder, { recursive: true });
const list = () => JSON.parse(readFileSync(`${out}loops.json`, 'utf8')).loops;
const loops = list();
// As the file is written: a space after each colon and comma, and a scene on a line.
const line = one => JSON.stringify(one, null, 1).replace(/\n\s*/g, ' ').replace(/([{[]) /g, '$1').replace(/ ([}\]])/g, '$1');

const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage();
page.on('pageerror', error => { throw error; });
await page.goto(new URL('share_loops.html', import.meta.url).href);
for (const { id, seconds, quality } of await page.evaluate(() => scenes)) {
  if (wanted.length && !wanted.includes(id)) continue;
  const loop = loops.find(one => one.id === id);
  if (!loop) throw new Error(`${id} is not in loops.json`);
  for (const [cut, width, height] of [['vertical', 720, 1280], ['horizontal', 1280, 720]]) {
    const file = `${out}${id}-${cut}`;
    const last = loop.clips?.[cut]?.name;
    const name = loop.clips && `${id}-${cut}-v${last ? Number(last.split('-v').pop()) + 1 : 1}`;
    const clip = name ? join(folder, `${name}.mp4`) : `${file}.mp4`;
    const video = ffmpeg(['-f', 'image2pipe', '-framerate', String(FPS), '-c:v', 'mjpeg', '-i', '-',
      '-vf', 'scale=in_range=pc:out_range=tv:out_color_matrix=bt709,format=yuv420p', '-c:v', 'libx265', '-preset', 'medium', '-crf', String(quality),
      '-x265-params', 'log-level=error:aq-mode=3:colorprim=bt709:transfer=bt709:colormatrix=bt709:range=limited:keyint=48:bframes=0:pools=2', '-tag:v', 'hvc1', '-movflags', '+faststart', '-an', clip], 'pipe');
    for (let frame = 0; frame < seconds * FPS; frame++) {
      const picture = await page.evaluate(all => window.picture(...all), [id, width, height, frame / FPS]);
      if (!video.stdin.write(Buffer.from(picture.slice(picture.indexOf(',') + 1), 'base64'))) await once(video.stdin, 'drain');
    }
    video.stdin.end();
    await video.done;
    const still = await page.evaluate(all => window.picture(...all), [id, width, height, 0, 'image/jpeg', 0.88]);
    writeFileSync(`${file}.jpg`, Buffer.from(still.slice(still.indexOf(',') + 1), 'base64'));
    const wide = width / SPOT, high = height / SPOT, size = wide * high * 3;
    const all = await ffmpeg(['-i', clip, '-vf', `scale=${wide}:${high}:flags=area`, '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-']).done;
    const most = Buffer.alloc(size);
    for (let at = 0; at < all.length; at++) if (all[at] > most[at % size]) most[at % size] = all[at];
    const light = ffmpeg(['-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', `${wide}x${high}`, '-i', '-', `${file}-light.png`], 'pipe');
    light.stdin.end(most);
    await light.done;
    if (name) {
      // Read again, as another run may have made other scenes meanwhile.
      const now = list();
      now.find(one => one.id === id).clips[cut] = { name, sha256: createHash('sha256').update(readFileSync(clip)).digest('hex') };
      writeFileSync(`${out}loops.json`, `{\n  "loops": [\n${now.map(one => `    ${line(one)}`).join(',\n')}\n  ]\n}\n`);
    }
    console.log(clip);
  }
}
await browser.close();
