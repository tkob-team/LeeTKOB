import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

// Vitest does not load the stylesheets (css: false), so these read the rules themselves.
const read = (file: string) => readFileSync(join(process.cwd(), 'src', file), 'utf8');
const rule = (css: string, selector: string): string => {
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const found = new RegExp(`(^|\\n)${escaped} \\{`).exec(css);
  if (!found) return '';
  const start = found.index;
  return css.slice(start, css.indexOf('}', start));
};

describe('the app header stays at the top of every signed-in page', () => {
  const shell = read('app/shell.css');

  it('is sticky at top 0 above the page content', () => {
    const header = rule(shell, '.lk-shell__header');
    expect(header).toMatch(/position:\s*sticky/);
    expect(header).toMatch(/top:\s*0/);
    expect(header).toMatch(/z-index:\s*\d+/);
  });

  it('keeps scrolled-to elements out from under it', () => {
    expect(shell).toMatch(/--lk-header-height:/);
    expect(rule(shell, 'html')).toMatch(/scroll-padding-top:\s*calc\(var\(--lk-header-height\)/);
    expect(rule(shell, '[data-line]')).toMatch(/scroll-margin-top/);
  });

  it('puts the sticky review panel below the header, not under it', () => {
    const aside = rule(read('components/ui/ui-extra.css'), '.lk-review__aside');
    expect(aside).toMatch(/position:\s*sticky/);
    expect(aside).toMatch(/top:\s*calc\(var\(--lk-header-height\)/);
    expect(aside).toMatch(/max-height:\s*calc\(100vh - var\(--lk-header-height\)/);
  });

  it('gives the source box a height of about 60vh', () => {
    expect(rule(read('components/ui/ui-extra.css'), '.lk-source')).toMatch(/max-height:\s*60vh/);
  });
});
