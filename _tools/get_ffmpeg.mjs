import fs from 'node:fs';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';

const url = 'https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip';
const out = 'C:/Users/Lenovo/Desktop/团队项目实训/_tools/ffmpeg.zip';
const t0 = Date.now();
const res = await fetch(url, { redirect: 'follow' });
if (!res.ok) { console.log('HTTP', res.status); process.exit(1); }
const total = Number(res.headers.get('content-length') || 0);
let got = 0;
const body = Readable.fromWeb(res.body);
body.on('data', (c) => {
  got += c.length;
  if (total) process.stdout.write(`\r${(got / 1048576).toFixed(1)}/${(total / 1048576).toFixed(1)} MB`);
});
await pipeline(body, fs.createWriteStream(out));
console.log(`\ndone ${got} bytes in ${((Date.now() - t0) / 1000).toFixed(1)}s -> ${out}`);
