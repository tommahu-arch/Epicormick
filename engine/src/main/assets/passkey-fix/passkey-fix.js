/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

// GeckoView answers "can this device verify the user for a passkey?" through Google Play Services, which refuses
// browsers it does not know. The passkey requests themselves go through Android's Credential Manager and work, but
// some sites never make one after that refusal. This answers yes in its place, on the sites in manifest.json only.
// It runs in the page's own world and touches nothing else.
"use strict";
if (window.PublicKeyCredential) {
  window.PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable = function isUserVerifyingPlatformAuthenticatorAvailable() {
    return Promise.resolve(true);
  };
}
