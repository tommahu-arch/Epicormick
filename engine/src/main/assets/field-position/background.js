/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

// A frame cannot read where the top page is: ask the top page's script for it.
browser.runtime.onMessage.addListener((message, sender) =>
  message === "top-origin" ? browser.tabs.sendMessage(sender.tab.id, "origin", { frameId: 0 }) : undefined);
