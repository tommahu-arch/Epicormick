/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

// Sends the app the rectangle of the text field that has focus, relative to what is visible of the top page.
// Only the rectangle: nothing of the page or of what is typed.
(() => {
  const NOT_TEXT = ["button", "checkbox", "color", "file", "hidden", "image", "radio", "range", "reset", "submit"];
  const isTextField = (el) => el instanceof Element && (el.localName === "textarea" || el.isContentEditable ||
    (el.localName === "input" && !NOT_TEXT.includes(el.type)));
  const send = (message) => browser.runtime.sendNativeMessage("epicormick_field", message).catch(() => {});
  const origin = () => ({
    x: window.mozInnerScreenX, y: window.mozInnerScreenY,
    left: window.visualViewport.offsetLeft, top: window.visualViewport.offsetTop,
  });

  async function report(field) {
    const top = window === window.top ? origin() : await browser.runtime.sendMessage("top-origin");
    const rect = field.getBoundingClientRect();
    if (!top || rect.width === 0 || rect.height === 0) return;
    const dx = window.mozInnerScreenX - top.x - top.left;
    const dy = window.mozInnerScreenY - top.y - top.top;
    send({ type: "field", left: rect.left + dx, top: rect.top + dy, right: rect.right + dx, bottom: rect.bottom + dy });
  }

  // The first element of the path is the field itself, also inside a shadow tree.
  const onField = (event) => {
    const el = event.composedPath()[0];
    if (isTextField(el)) report(el).catch(() => {});
  };
  addEventListener("focus", onField, true);
  // a tap on a field that already has focus brings the keyboard back
  addEventListener("click", onField, true);
  addEventListener("blur", (event) => {
    if (isTextField(event.composedPath()[0])) send({ type: "blur" });
  }, true);

  if (window === window.top) {
    browser.runtime.onMessage.addListener((message) => message === "origin" ? Promise.resolve(origin()) : undefined);
  }
})();
