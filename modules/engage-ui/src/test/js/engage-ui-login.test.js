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

const sourcePath = path.join(__dirname, '../../main/resources/ui/js/app/engage-ui.js');
const source = fs.readFileSync(sourcePath, 'utf8');
const anonymous = { roles: ['ROLE_ANONYMOUS'] };
const loginURL = '/j_spring_security_check';

// Run page startup and open the dialog through the registered navigation handler.
function loginHarness({ username = 'alice', password = 'example', me = anonymous } = {}) {
  const document = {};
  const events = { dialogs: [], errors: [], successes: [], reloads: 0 };
  const location = { origin: 'http://localhost', search: '', reload: () => { events.reloads++; } };
  let checked;
  let loginClick;
  let loginLabel;
  let request;

  const ui = {
    ready: callback => callback(),
    html(value) {
      if (this.selector === '#name-loginlogout') {
        loginLabel = value;
      }
      return this;
    },
    click(callback) {
      if (this.selector === '#nav-loginlogoutLink') {
        loginClick = callback;
      }
      return this;
    }
  };
  for (const method of ['attr', 'append', 'addClass', 'removeClass', 'unbind', 'submit', 'on', 'scroll']) {
    ui[method] = function() { return this; };
  }

  function $(selector) {
    switch (selector) {
      case '#username': return { val: () => username };
      case '#password': return { val: () => password };
      case '#rememberMe': return { is: query => { assert.equal(query, ':checked'); return checked; } };
      default: return { ...ui, selector };
    }
  }

  $.ajax = options => {
    if (options.url === loginURL) {
      request = { options };
      return {
        done(callback) { request.resolve = callback; return this; },
        fail(callback) { request.reject = callback; return this; }
      };
    }
    if (options.url === '/info/me.json') {
      options.success(me);
    }
    // Supply the template and translations so the real startup callback runs.
    return {
      fail() { return this; },
      done(callback) { callback({}); return this; },
      then(callback) { callback(); }
    };
  };

  const bootbox = { dialog(options) {
    events.dialogs.push(options);
    const checkbox = options.message.match(/<input\b[^>]*\bid="rememberMe"[^>]*>/);
    assert.match(checkbox?.[0] ?? '', /\btype="checkbox"/);
    checked = /\schecked(?=[\s>])/.test(checkbox[0]);
    return { bind() {} };
  } };
  const alertify = {
    error: message => events.errors.push(message),
    success: message => events.successes.push(message)
  };
  vm.runInNewContext(source, {
    document,
    location,
    navigator: { language: 'en-US' },
    window: { location },
    define: (dependencies, factory) => factory($, bootbox, { template: () => () => '' }, alertify, {})
  }, { filename: sourcePath });

  return {
    events,
    loginLabel,
    open: () => loginClick(),
    openAndSubmit(rememberMe) {
      loginClick();
      if (rememberMe !== undefined) {
        checked = rememberMe;
      }
      events.dialogs.at(-1).buttons.login.callback();
      return request;
    }
  };
}

for (const [description, roles] of [
  ['administrator', ['ROLE_ANONYMOUS', 'ROLE_ADMIN']],
  ['non-administrator', ['ROLE_ANONYMOUS', 'ROLE_USER']]
]) {
  test('successful ' + description + ' login uses the JSON response', () => {
    const harness = loginHarness();
    const request = harness.openAndSubmit();

    assert.equal(request.options.type, 'POST');
    assert.equal(request.options.url, '/j_spring_security_check');
    assert.equal(request.options.dataType, 'json');
    assert.equal(request.options.headers.Accept, 'application/json');
    assert.equal(request.options.data.j_username, 'alice');
    assert.equal(request.options.data.j_password, 'example');
    assert.equal(request.options.data['remember-me'], true);
    assert.equal(Object.hasOwn(request.options.data, '_spring_security_remember_me'), false);

    request.resolve({ user: { username: 'alice' }, roles });
    assert.equal(harness.events.reloads, 1);
    assert.equal(harness.events.errors.length, 0);
    assert.equal(harness.events.successes.length, 1);
  });
}

test('unchecking Remember me sends false under the server parameter', () => {
  const request = loginHarness().openAndSubmit(false);
  assert.equal(request.options.data['remember-me'], false);
  assert.equal(Object.hasOwn(request.options.data, '_spring_security_remember_me'), false);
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
    assert.equal(loginHarness({ me: response }).loginLabel, expected);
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
  const harness = loginHarness({ username: '  ' });
  assert.equal(harness.openAndSubmit(), undefined);
  harness.open();
  assert.equal(harness.events.dialogs.length, 2);
});

test('a second login dialog is not opened while a request is pending', () => {
  const harness = loginHarness();
  harness.openAndSubmit();
  harness.open();
  assert.equal(harness.events.dialogs.length, 1);
});
