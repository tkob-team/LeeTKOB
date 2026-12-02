import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach } from 'vitest';

// jsdom has <dialog> but not its methods: a minimal showModal/close that toggle `open` and fire
// `close`, enough for ConfirmDialog. Browsers use their own (modal, inert page, ::backdrop).
if (typeof HTMLDialogElement !== 'undefined' && !('showModal' in HTMLDialogElement.prototype)) {
  Object.assign(HTMLDialogElement.prototype, {
    showModal(this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
    show(this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
    close(this: HTMLDialogElement) {
      if (!this.hasAttribute('open')) return;
      this.removeAttribute('open');
      this.dispatchEvent(new Event('close'));
    },
  });
}

afterEach(() => {
  cleanup();
  // A theme switch leaves `lk-theme-changing` on <html> for 250 ms of real time; the next test,
  // in whatever order the files or tests run, must not start with it.
  if (typeof document !== 'undefined')
    document.documentElement.classList.remove('lk-theme-changing');
  if (typeof sessionStorage !== 'undefined') sessionStorage.clear();
  if (typeof localStorage !== 'undefined') localStorage.clear();
});
