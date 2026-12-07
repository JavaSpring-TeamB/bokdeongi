const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'assist-guide.js'), 'utf8');

function page(clipboard, copyCommand = () => true) {
  const toast = { textContent: '', hidden: true };
  const section = { hidden: true };
  const list = {
    children: [],
    replaceChildren() { this.children = []; },
    append(child) { this.children.push(child); }
  };
  const originalRange = { id: 'original', cloneRange() { return { id: this.id }; } };
  const selection = {
    ranges: [originalRange],
    get rangeCount() { return this.ranges.length; },
    getRangeAt(index) { return this.ranges[index]; },
    removeAllRanges() { this.ranges = []; },
    addRange(range) { this.ranges.push(range); }
  };
  const fields = [];
  const originalFocus = {
    selectionStart: 2, selectionEnd: 5, selectionDirection: 'forward',
    focus() { document.activeElement = this; },
    setSelectionRange(start, end, direction) { this.restoredSelection = [start, end, direction]; }
  };
  const document = {
    activeElement: originalFocus,
    body: { append(field) { fields.push(field); } },
    getSelection() { return selection; },
    querySelector(selector) {
      return { '#toast': toast, '[data-copy-cards]': section, '[data-copy-card-list]': list }[selector];
    },
    addEventListener() {},
    createElement(tag) {
      return {
        tag, style: {}, dataset: {}, children: [], removed: false,
        setAttribute() {},
        append(...children) { this.children.push(...children); },
        focus() { document.activeElement = this; },
        select() { this.selected = true; selection.ranges = [{ id: 'temporary' }]; },
        remove() { this.removed = true; }
      };
    },
    execCommand(command) { return copyCommand(command, fields.at(-1)); }
  };
  const context = { document, navigator: { clipboard }, window: { setTimeout() {} } };
  const marker = '})();';
  const at = source.lastIndexOf(marker);
  assert.ok(at > 0);
  vm.runInNewContext(source.slice(0, at) + 'globalThis.pageTest = { copyValue, renderCopyCards, state };\n' + source.slice(at), context);
  return { ...context.pageTest, document, toast, section, list, selection, originalFocus, fields };
}

test('Clipboard API success copies the unchanged value without a fallback', async () => {
  const writes = [];
  const view = page({ writeText: async (value) => { writes.push(value); } }, () => { throw new Error('fallback should not run'); });
  await view.copyValue('sample-value');
  assert.deepEqual(writes, ['sample-value']);
  assert.equal(view.fields.length, 0);
  assert.equal(view.toast.textContent, '복사했어요.');
});

test('missing Clipboard API runs fallback synchronously during the click', async () => {
  let command;
  const view = page(undefined, (name, field) => { command = name; assert.equal(field.value, 'sample-value'); return true; });
  const pending = view.copyValue('sample-value');
  assert.equal(command, 'copy');
  await pending;
  assert.equal(view.fields[0].selected, true);
  assert.equal(view.fields[0].removed, true);
  assert.equal(view.document.activeElement, view.originalFocus);
  assert.deepEqual(view.originalFocus.restoredSelection, [2, 5, 'forward']);
  assert.deepEqual(view.selection.ranges.map((range) => range.id), ['original']);
  assert.equal(view.toast.textContent, '복사했어요.');
});

test('rejected Clipboard API falls back and reports success', async () => {
  let fallbackCalls = 0;
  const view = page({ writeText: async () => { throw new Error('denied'); } }, () => { fallbackCalls++; return true; });
  await view.copyValue('sample-value');
  assert.equal(fallbackCalls, 1);
  assert.equal(view.fields[0].removed, true);
  assert.equal(view.toast.textContent, '복사했어요.');
});

test('both copy methods failing report failure and clean up the temporary field', async () => {
  const view = page({ writeText: async () => { throw new Error('denied'); } }, () => false);
  await view.copyValue('sample-value');
  assert.equal(view.fields[0].removed, true);
  assert.equal(view.document.activeElement, view.originalFocus);
  assert.equal(view.toast.textContent, '복사하지 못했어요. 직접 선택해 복사해 주세요.');
});

test('fallback exception still removes its field and restores selection', async () => {
  const view = page(undefined, () => { throw new Error('copy failed'); });
  await view.copyValue('sample-value');
  assert.equal(view.fields[0].removed, true);
  assert.deepEqual(view.selection.ranges.map((range) => range.id), ['original']);
  assert.equal(view.toast.textContent, '복사하지 못했어요. 직접 선택해 복사해 주세요.');
});

test('rendered copy button retains the card value exactly', async () => {
  const writes = [];
  const view = page({ writeText: async (value) => { writes.push(value); } });
  view.state.guide = { copyCards: [{ key: 'sample', label: '테스트', value: '  sample value  ' }] };
  view.renderCopyCards();
  const [label, displayed, button] = view.list.children[0].children;
  assert.equal(view.section.hidden, false);
  assert.equal(label.textContent, '테스트');
  assert.equal(displayed.textContent, '  sample value  ');
  assert.equal(button.dataset.copyValue, displayed.textContent);
  await view.copyValue(button.dataset.copyValue);
  assert.deepEqual(writes, ['  sample value  ']);
});
