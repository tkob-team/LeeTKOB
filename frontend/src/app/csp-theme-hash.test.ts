import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

// The theme script in index.html is inline, so the Content-Security-Policy of the proxy allows it
// by hash (deploy/security-headers.conf). Editing the script without updating the hash would make
// the browser block it silently.
describe('Content-Security-Policy and the inline theme script', () => {
  it("script-src carries the sha256 of index.html's inline script", () => {
    const html = readFileSync(join(process.cwd(), 'index.html'), 'utf8');
    const inline = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)];
    expect(inline).toHaveLength(1);
    const hash = createHash('sha256')
      .update(inline[0]?.[1] ?? '')
      .digest('base64');

    const conf = readFileSync(join(process.cwd(), '..', 'deploy', 'security-headers.conf'), 'utf8');
    const policy = /add_header Content-Security-Policy "([^"]*)"/.exec(conf)?.[1] ?? '';
    const scriptSrc = /(?:^|; )script-src ([^;]*)/.exec(policy)?.[1] ?? '';
    expect(scriptSrc.split(' ')).toContain(`'sha256-${hash}'`);
    expect(scriptSrc).not.toContain('unsafe-inline');
    expect(scriptSrc).not.toContain('unsafe-eval');
  });
});
