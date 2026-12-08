/*
 * Licensed to The Apereo Foundation under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional
 * information regarding copyright ownership.
 *
 *
 * The Apereo Foundation licenses this file to you under the Educational
 * Community License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License
 * at:
 *
 *   http://opensource.org/licenses/ecl2.txt
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the
 * License for the specific language governing permissions and limitations under
 * the License.
 *
 */

const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

// Exercise the actual AMD module and dialog callback without starting the page.
function loginHarness(username = 'user', password = 'password', rememberMe = true) {
  const sourcePath = path.join(__dirname, '../../main/resources/ui/js/app/engage-ui.js');
  const source = fs.readFileSync(sourcePath, 'utf8');
  const marker = '  function logout() {';
  assert.equal(source.split(marker).length, 2, 'login test hook must be inserted once');
  const instrumented = source.replace(marker,
      '  globalThis.loginForTest = login;\n  globalThis.getInfoForTest = getInfo;\n\n' + marker);
  const document = {};
  const events = { dialogs: [], requests: [], errors: [], successes: [], reloads: 0, ui: {} };
  const location = { origin: 'http://localhost', reload: () => { events.reloads++; } };

  function $(selector) {
    if (selector === document) return { ready: () => {} };
    if (selector === '#username') return { val: () => username };
    if (selector === '#password') return { val: () => password };
    if (selector === '#rememberMe') return { is: () => rememberMe };
    if (['#nav-username', '#nav-loginlogoutLink', '#name-loginlogout', '#glyph-loginlogout'].includes(selector)) {
      return {
        html: value => { events.ui[selector] = value; return this; },
        removeClass: function() { return this; },
        addClass: function() { return this; },
        unbind: function() { return this; },
        click: function() { return this; }
      };
    }
    throw new Error('Unexpected selector: ' + selector);
  }

  $.ajax = function(options) {
    const request = { options, resolve: response => options.success(response) };
    const deferred = {
      done: function(fn) { request.resolve = fn; return this; },
      fail: function(fn) { request.reject = fn; return this; },
      then: function() { return this; }
    };
    events.requests.push(request);
    return deferred;
  };

  const bootbox = { dialog: options => {
    events.dialogs.push(options);
    return { bind: () => {}, find: () => ({ focus: () => {} }) };
  } };
  const alertify = {
    error: message => events.errors.push(message),
    success: message => events.successes.push(message)
  };
  const context = {
    document,
    location,
    navigator: { language: 'en-US' },
    window: { location },
    define: (dependencies, factory) => factory($, bootbox, {}, alertify, {})
  };
  vm.runInNewContext(instrumented, context, { filename: sourcePath });

  return {
    events,
    openAndSubmit: function() {
      context.loginForTest();
      events.dialogs.at(-1).buttons.login.callback();
      return events.requests.at(-1);
    },
    open: () => context.loginForTest(),
    getInfo: function(response) {
      context.getInfoForTest();
      events.requests.at(-1).resolve(response);
    }
  };
}

for (const [description, roles] of [
  ['administrator (presentation or all-in-one)', ['ROLE_ANONYMOUS', 'ROLE_ADMIN']],
  ['non-administrator (presentation or all-in-one)', ['ROLE_ANONYMOUS', 'ROLE_USER']]
]) {
  test('successful ' + description + ' login uses the JSON response', () => {
    const harness = loginHarness('alice', 'example');
    const request = harness.openAndSubmit();

    assert.equal(request.options.type, 'POST');
    assert.equal(request.options.url, '/j_spring_security_check');
    assert.equal(request.options.dataType, 'json');
    assert.equal(request.options.headers.Accept, 'application/json');
    assert.equal(request.options.data.j_username, 'alice');
    assert.equal(request.options.data.j_password, 'example');
    assert.equal(request.options.data._spring_security_remember_me, true);

    request.resolve({ user: { username: 'alice' }, roles });
    assert.equal(harness.events.reloads, 1);
    assert.equal(harness.events.errors.length, 0);
    assert.equal(harness.events.successes.length, 1);
  });
}

test('incorrect credentials report failure and allow another attempt', () => {
  const harness = loginHarness('alice', 'wrong');
  const request = harness.openAndSubmit();
  // jQuery rejects the HTML failure page when JSON was requested.
  request.reject({ status: 200 }, 'parsererror');
  assert.equal(harness.events.reloads, 0);
  assert.equal(harness.events.errors.length, 1);
  harness.open();
  assert.equal(harness.events.dialogs.length, 2);
});

test('login preserves the unchecked remember-me setting', () => {
  const harness = loginHarness('alice', 'example', false);
  const request = harness.openAndSubmit();
  assert.equal(request.options.data._spring_security_remember_me, false);
});

for (const response of [null, {}, { roles: [] }, { roles: ['ROLE_ANONYMOUS'] },
  { org: { anonymousRole: 'ROLE_PUBLIC' }, roles: ['ROLE_PUBLIC'] },
  { roles: [null] }, { roles: [''] }, { roles: 'ROLE_USER' }]) {
  test('anonymous or malformed responses do not report success: ' + JSON.stringify(response), () => {
    const harness = loginHarness();
    const request = harness.openAndSubmit();
    request.resolve(response);
    assert.equal(harness.events.reloads, 0);
    assert.equal(harness.events.errors.length, 1);
    harness.open();
    assert.equal(harness.events.dialogs.length, 2);
  });
}

test('authenticated users work with a custom anonymous role', () => {
  const harness = loginHarness();
  const request = harness.openAndSubmit();
  request.resolve({ org: { anonymousRole: 'ROLE_PUBLIC' }, roles: ['ROLE_PUBLIC', 'ROLE_USER'] });
  assert.equal(harness.events.reloads, 1);
  assert.equal(harness.events.errors.length, 0);
});

for (const [label, response, expected] of [
  ['default anonymous role', { org: { anonymousRole: 'ROLE_ANONYMOUS' },
    roles: ['ROLE_ANONYMOUS'], user: { username: 'anonymous' } }, 'Login'],
  ['custom anonymous role', { org: { anonymousRole: 'ROLE_PUBLIC' },
    roles: ['ROLE_PUBLIC'], user: { username: 'anonymous' } }, 'Login'],
  ['authenticated user with custom anonymous role', { org: { anonymousRole: 'ROLE_PUBLIC' },
    roles: ['ROLE_PUBLIC', 'ROLE_USER'], user: { username: 'alice' } }, 'Logout'],
  ['missing roles', { user: { username: 'alice' } }, 'Login'],
  ['malformed roles', { roles: 'ROLE_USER', user: { username: 'alice' } }, 'Login']
]) {
  test('page initialization identifies ' + label, () => {
    const harness = loginHarness();
    harness.getInfo(response);
    assert.equal(harness.events.ui['#name-loginlogout'], expected);
  });
}

test('network failure reports an error and allows another attempt', () => {
  const harness = loginHarness();
  const request = harness.openAndSubmit();
  request.reject({ status: 0 }, 'error');
  assert.equal(harness.events.reloads, 0);
  assert.equal(harness.events.errors.length, 1);
  harness.open();
  assert.equal(harness.events.dialogs.length, 2);
});

test('empty credentials do not send a request and allow another attempt', () => {
  const harness = loginHarness('  ', 'password');
  harness.openAndSubmit();
  assert.equal(harness.events.requests.length, 0);
  harness.open();
  assert.equal(harness.events.dialogs.length, 2);
});

test('a second login dialog is not opened while a request is pending', () => {
  const harness = loginHarness();
  harness.openAndSubmit();
  harness.open();
  assert.equal(harness.events.dialogs.length, 1);
});
