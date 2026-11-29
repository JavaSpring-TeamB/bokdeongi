const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'js', 'signup-account.js'), 'utf8');

function harness() {
  const elements = new Map();
  const selected = { gender: '', housing_type: '', has_house: '', income_input_type: '', marital_status: '', welfare_status: '', household: null };
  const focusOrder = [];
  function control(selector, value = '') {
    const attrs = new Map();
    const classes = new Set();
    const wrapper = {
      hidden: false,
      classList: { add: value => classes.add(value), remove: value => classes.delete(value), contains: value => classes.has(value) },
      querySelectorAll: () => [input],
      appendChild(message) { this.message = message; },
      contains(target) { return target === input; },
      scrollIntoView() { focusOrder.push(`scroll:${selector}`); }
    };
    const input = {
      value, disabled: false, wrapper,
      getAttribute: name => attrs.has(name) ? attrs.get(name) : null,
      setAttribute: (name, value) => attrs.set(name, value),
      removeAttribute: name => attrs.delete(name),
      closest: () => wrapper,
      insertAdjacentElement(_position, message) { wrapper.message = message; },
      focus() { focusOrder.push(`focus:${selector}`); }
    };
    elements.set(selector, input);
    return input;
  }
  control('#profile-onboarding-name');
  control('#profile-onboarding-birth-date');
  control('[name="gender"]');
  control('#profile-sido');
  control('#profile-sigungu').options = [{ text: '종로구' }];
  elements.get('#profile-sigungu').selectedIndex = 0;
  control('#profile-household-size');
  control('[data-exclusive-group="household"] input');
  control('[name="housing_type"]');
  control('[name="has_house"]');
  control('[name="income_input_type"]');
  control('#profile-income-amount');
  control('#profile-median-income-pct');
  control('#profile-children-count');
  control('#profile-children-exact');
  control('#profile-youngest-year');
  elements.set('#profile-form-error', { textContent: '', focus() {} });
  const document = {
    addEventListener() {},
    createElement() { return { remove() { this.removed = true; } }; },
    querySelector(selector) {
      const radio = selector.match(/^\[name="([^"]+)"\]:checked$/);
      if (radio) return selected[radio[1]] ? { value: selected[radio[1]] } : null;
      return elements.get(selector) || null;
    },
    querySelectorAll(selector) {
      if (selector === '[data-exclusive-group="household"] input:checked') return selected.household === null ? [] : [{ value: selected.household, dataset: selected.household === 'NONE' ? { none: '' } : {} }];
      return [];
    }
  };
  const context = { document, window: { location: { search: '?profileOnboarding=true' } }, URLSearchParams, Date, Number, Set, Event };
  vm.createContext(context);
  vm.runInContext(`${source}\n;globalThis.hooks={profile,runSignupWorkflow,updateProfileFieldError,profileFieldErrors,profileOnboarding,workflow};`, context);
  context.hooks.profileOnboarding.active = true;
  return { ...context.hooks, elements, selected, focusOrder };
}

test('shows every missing required field, focuses the first, and blocks signup requests', async () => {
  const h = harness();
  assert.equal(h.profile(), null);
  assert.deepEqual([...h.profileFieldErrors.keys()], ['name', 'birth-date', 'gender', 'sido', 'sigungu', 'household-size', 'household', 'housing-type', 'has-house', 'income-type']);
  assert.deepEqual(h.focusOrder.slice(-2), ['scroll:#profile-onboarding-name', 'focus:#profile-onboarding-name']);
  assert.equal(h.elements.get('#profile-onboarding-name').getAttribute('aria-invalid'), 'true');
  assert.equal(h.elements.get('#profile-onboarding-name').getAttribute('aria-describedby'), 'profile-field-error-name');
  assert.match(h.elements.get('[data-exclusive-group="household"] input').wrapper.message.textContent, /해당 없음/);
  await h.runSignupWorkflow();
  assert.equal(h.workflow.submitting, false);
});

test('clears only corrected fields and accepts household NONE as an explicit empty selection', () => {
  const h = harness();
  h.profile();
  const name = h.elements.get('#profile-onboarding-name');
  name.value = '홍길동';
  h.updateProfileFieldError({ target: name });
  assert.equal(h.profileFieldErrors.has('name'), false);
  assert.equal(name.getAttribute('aria-invalid'), null);
  assert.equal(h.profileFieldErrors.has('gender'), true);
  h.selected.household = 'NONE';
  h.updateProfileFieldError({ target: h.elements.get('[data-exclusive-group="household"] input') });
  assert.equal(h.profileFieldErrors.has('household'), false);
});

test('validates active income and child fields but skips saved profile steps', () => {
  const h = harness();
  h.elements.get('#profile-onboarding-name').value = '홍길동';
  h.elements.get('#profile-onboarding-birth-date').value = '2000-01-01';
  h.elements.get('#profile-sido').value = '서울특별시';
  h.elements.get('#profile-sigungu').value = '11110';
  h.elements.get('#profile-household-size').value = '1';
  h.elements.get('#profile-children-count').value = '1';
  Object.assign(h.selected, { gender: 'M', housing_type: 'OWN', has_house: 'false', income_input_type: 'MONTHLY', household: 'NONE' });
  assert.equal(h.profile(), null);
  assert.deepEqual([...h.profileFieldErrors.keys()], ['income-amount', 'youngest-year']);
  h.workflow.profileStep = 2;
  h.profile();
  assert.deepEqual([...h.profileFieldErrors.keys()], ['youngest-year']);
  h.workflow.profileStep = 0;
  h.selected.income_input_type = 'BRACKET';
  h.elements.get('#profile-children-count').value = '0';
  h.profile();
  assert.deepEqual([...h.profileFieldErrors.keys()], ['median-income']);
  h.elements.get('#profile-median-income-pct').value = '100';
  const requests = h.profile();
  assert.deepEqual(JSON.parse(JSON.stringify(requests[1].householdTypeCodes)), []);
  assert.equal(requests[1].medianIncomePct, 100);
  assert.equal(h.profileFieldErrors.size, 0);
  h.elements.get('#profile-children-count').value = '4+';
  assert.equal(h.profile(), null);
  assert.deepEqual([...h.profileFieldErrors.keys()], ['children-count']);
  h.elements.get('#profile-children-exact').value = '4';
  h.profile();
  assert.deepEqual([...h.profileFieldErrors.keys()], ['youngest-year']);
});
