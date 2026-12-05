/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

// Gecko refuses a passkey sign-in request that lists more than 20 accepted passkeys, before Android ever sees it.
// For such a request only, this passes it on without the list: the passkey provider then offers what it holds for
// the site, and the site still checks the answer. A security key can only answer that way with a passkey stored on
// the key itself. Applies on the sites in manifest.json only; nothing is stored, logged or sent.
"use strict";
(() => {
  const LIMIT = 20; // Gecko's kWebAuthnMaxAllowedCredentials
  const container = window.CredentialsContainer && window.CredentialsContainer.prototype;
  if (!container) return;
  const get = container.get;
  container.get = function (options) {
    const list = options && options.publicKey && options.publicKey.allowCredentials;
    if (!list || !(list.length > LIMIT)) return get.apply(this, arguments);
    // A copy: the page's own object stays as it was.
    return get.call(this, { ...options, publicKey: { ...options.publicKey, allowCredentials: [] } });
  };
})();
