const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');

const frontend = path.join(__dirname, '..');
const css = fs.readFileSync(path.join(frontend, 'css', 'common.css'), 'utf8');
const slogan = '나에게 꼭 맞는 복지, 복덩이와 함께';

test('only the home page contains the slogan in its initial markup', () => {
  const pages = fs.readdirSync(frontend).filter((name) => name.endsWith('.html'));
  for (const page of pages) {
    const html = fs.readFileSync(path.join(frontend, page), 'utf8');
    assert.equal(html.includes(slogan), page === 'index.html', page);
  }
  assert.match(fs.readFileSync(path.join(frontend, 'index.html'), 'utf8'), /<html[^>]*data-page-scale="home"/);
});

test('home slogan visibility does not depend on authentication or navigation classes', () => {
  assert.match(css, /\.site-brand__text small \{[^}]*display: none/);
  assert.match(css, /html\[data-page-scale="home"\] \.site-brand__text small \{ display: block; \}/);
  assert.doesNotMatch(css, /\.site-header:is\(\.has-account-nav, \.is-nav-compact\) \.site-brand__text small/);
  assert.match(css, /html\[data-page-scale="home"\] \.site-header\.is-nav-collapsed \.site-brand__text small \{ white-space: normal; \}/);
});
