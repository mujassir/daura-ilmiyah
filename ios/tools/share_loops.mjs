// Makes the moving backgrounds of the share videos (docs/share-preview.md) from the scenes in share_loops.html.
//
//     node tools/share_loops.mjs [id ...]
//
// Of each scene, vertical and horizontal, into Daura/Resources/share-loops:
//   <id>-<cut>.mp4        the clip, whose end runs on into its beginning
//   <id>-<cut>.jpg        its first picture, for where nothing moves
//   <id>-<cut>-light.png  the brightest each spot of it ever is, from which the app works out the shade behind the words
// The names and their order are in loops.json there. Needs Playwright with Chromium, and ffmpeg with libx265.
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { mkdirSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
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

const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage();
page.on('pageerror', error => { throw error; });
await page.goto(new URL('share_loops.html', import.meta.url).href);
mkdirSync(out, { recursive: true });
const wanted = process.argv.slice(2);
for (const { id, seconds, quality } of await page.evaluate(() => scenes)) {
  if (wanted.length && !wanted.includes(id)) continue;
  for (const [cut, width, height] of [['vertical', 720, 1280], ['horizontal', 1280, 720]]) {
    const file = `${out}${id}-${cut}`;
    const video = ffmpeg(['-f', 'image2pipe', '-framerate', String(FPS), '-c:v', 'mjpeg', '-i', '-',
      '-vf', 'scale=in_range=pc:out_range=tv:out_color_matrix=bt709,format=yuv420p', '-c:v', 'libx265', '-preset', 'medium', '-crf', String(quality),
      '-x265-params', 'log-level=error:aq-mode=3:colorprim=bt709:transfer=bt709:colormatrix=bt709:range=limited:keyint=48:bframes=0:pools=2', '-tag:v', 'hvc1', '-movflags', '+faststart', '-an', `${file}.mp4`], 'pipe');
    for (let frame = 0; frame < seconds * FPS; frame++) {
      const picture = await page.evaluate(all => window.picture(...all), [id, width, height, frame / FPS]);
      if (!video.stdin.write(Buffer.from(picture.slice(picture.indexOf(',') + 1), 'base64'))) await once(video.stdin, 'drain');
    }
    video.stdin.end();
    await video.done;
    const still = await page.evaluate(all => window.picture(...all), [id, width, height, 0, 'image/jpeg', 0.88]);
    writeFileSync(`${file}.jpg`, Buffer.from(still.slice(still.indexOf(',') + 1), 'base64'));
    const wide = width / SPOT, high = height / SPOT, size = wide * high * 3;
    const all = await ffmpeg(['-i', `${file}.mp4`, '-vf', `scale=${wide}:${high}:flags=area`, '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-']).done;
    const most = Buffer.alloc(size);
    for (let at = 0; at < all.length; at++) if (all[at] > most[at % size]) most[at % size] = all[at];
    const light = ffmpeg(['-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', `${wide}x${high}`, '-i', '-', `${file}-light.png`], 'pipe');
    light.stdin.end(most);
    await light.done;
    console.log(id, cut);
  }
}
await browser.close();
