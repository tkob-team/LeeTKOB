// Applies the saved theme before the first paint (same key as src/app/theme.ts). A file of its
// own instead of an inline script, so the Content-Security-Policy needs no 'unsafe-inline'.
try {
  var theme = localStorage.getItem('leetkob.theme');
  if (theme === 'light' || theme === 'dark') document.documentElement.dataset.theme = theme;
} catch (e) {}
