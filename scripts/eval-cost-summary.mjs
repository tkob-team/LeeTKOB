#!/usr/bin/env node
// Prints the model calls, tokens, estimated cost and time of checker call logs.
//   node scripts/eval-cost-summary.mjs <label>=<calls.jsonl>...
// Wall-clock time of each run is read from <label>.seconds files next to the call log when present.
import { existsSync, readFileSync } from 'node:fs';

let calls = 0, inTok = 0, outTok = 0, cost = 0, latency = 0, pairs = 0;
for (const arg of process.argv.slice(2)) {
  const [label, path] = arg.split('=');
  if (!existsSync(path)) { console.log(`${label}: no call log at ${path}`); continue; }
  let c = 0, i = 0, o = 0, usd = 0, ms = 0, n = 0;
  for (const line of readFileSync(path, 'utf8').split('\n').filter(Boolean)) {
    const r = JSON.parse(line);
    n++;
    if (!r.called) continue;
    c++; i += r.input_tokens ?? 0; o += r.output_tokens ?? 0;
    usd += r.cost_usd ?? 0; ms += r.latency_ms ?? 0;
  }
  const secsPath = path.replace(/calls\.jsonl$/, 'seconds.txt');
  const secs = existsSync(secsPath) ? readFileSync(secsPath, 'utf8').trim() : 'n/a';
  console.log(`${label}: ${n} pairs, ${c} model calls, ${i} input / ${o} output tokens, ` +
    `estimated cost USD ${usd.toFixed(5)}, model latency ${(ms / 1000).toFixed(1)} s, wall time ${secs} s`);
  pairs += n; calls += c; inTok += i; outTok += o; cost += usd; latency += ms;
}
console.log(`TOTAL: ${pairs} pairs, ${calls} model calls, ${inTok} input / ${outTok} output tokens, ` +
  `estimated cost USD ${cost.toFixed(5)} (paid-tier price estimate; the key runs on the Free tier), ` +
  `model latency ${(latency / 1000).toFixed(1)} s`);
