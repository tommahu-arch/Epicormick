/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

// Reader view. Tells the app whether the page looks like an article (Readability's quick check), and on the
// app's "toggle" swaps the page's whole <html> for a reader view of the article, then back. The page's own
// <html> is kept untouched in memory, so going back restores it as it was, scroll position included.
"use strict";

(() => {
  if (window.top !== window) return;

  const port = browser.runtime.connectNative("epicormick_reader");
  let page = null; // the page's own <html> while the reader view shows
  let pageScroll = 0;
  let pageSheets = null;
  let readerable = false;

  function check() {
    let now = false;
    try {
      now = isProbablyReaderable(document);
    } catch (e) {
      now = false;
    }
    if (now !== readerable || !check.sent) {
      readerable = now;
      check.sent = true;
      port.postMessage({ type: "readerable", value: readerable });
    }
  }
  check();
  // Pages that build their article with scripts may only look like one a moment later.
  if (!readerable) setTimeout(check, 2500);

  port.onMessage.addListener((message) => {
    if (message && message.action === "toggle") {
      if (page) hide();
      else show();
    }
  });

  const PREFS = { size: 19, theme: "auto", font: "serif" };
  const THEMES = ["auto", "light", "sepia", "dark"];

  async function prefs() {
    try {
      return Object.assign({}, PREFS, await browser.storage.local.get(PREFS));
    } catch (e) {
      return Object.assign({}, PREFS);
    }
  }

  function save(p) {
    browser.storage.local.set(p).catch(() => {});
  }

  function el(doc, tag, attrs, text) {
    const e = doc.createElement(tag);
    for (const [k, v] of Object.entries(attrs || {})) e.setAttribute(k, v);
    if (text) e.textContent = text;
    return e;
  }

  function minutes(length) {
    // About 1000 characters a minute.
    return Math.max(1, Math.round(length / 1000));
  }

  async function show() {
    let article = null;
    try {
      article = new Readability(document.cloneNode(true), { charThreshold: 300 }).parse();
    } catch (e) {
      article = null;
    }
    if (!article || !article.content) {
      port.postMessage({ type: "reader", on: false, failed: true });
      return;
    }
    const p = await prefs();
    const doc = document;
    const html = el(doc, "html", { lang: article.lang || doc.documentElement.lang || "" });
    const head = el(doc, "head");
    head.append(
      el(doc, "meta", { charset: "utf-8" }),
      el(doc, "meta", { name: "viewport", content: "width=device-width, initial-scale=1" }),
      el(doc, "title", {}, article.title || doc.title),
      el(doc, "link", { rel: "stylesheet", href: browser.runtime.getURL("reader.css") }),
    );
    const body = el(doc, "body", { class: "epicormick-reader" });
    const apply = () => {
      body.dataset.theme = p.theme;
      body.dataset.font = p.font;
      body.style.setProperty("--reader-size", p.size + "px");
    };
    apply();

    // The controls: text size, theme, font.
    const bar = el(doc, "div", { class: "reader-bar" });
    const button = (label, title, onClick) => {
      const b = el(doc, "button", { type: "button", title, "aria-label": title }, label);
      b.addEventListener("click", onClick);
      bar.append(b);
      return b;
    };
    button("A−", "Smaller text", () => { p.size = Math.max(12, p.size - 1); apply(); save({ size: p.size }); });
    button("A+", "Larger text", () => { p.size = Math.min(36, p.size + 1); apply(); save({ size: p.size }); });
    const themeButton = button("", "Theme", () => {
      p.theme = THEMES[(THEMES.indexOf(p.theme) + 1) % THEMES.length];
      themeButton.textContent = themeLabel();
      apply();
      save({ theme: p.theme });
    });
    const themeLabel = () => ({ auto: "Auto", light: "Light", sepia: "Sepia", dark: "Dark" })[p.theme] || "Auto";
    themeButton.textContent = themeLabel();
    const fontButton = button("", "Font", () => {
      p.font = p.font === "serif" ? "sans" : "serif";
      fontButton.textContent = p.font === "serif" ? "Serif" : "Sans";
      apply();
      save({ font: p.font });
    });
    fontButton.textContent = p.font === "serif" ? "Serif" : "Sans";

    const main = el(doc, "main", { class: "reader-article" });
    const header = el(doc, "header");
    const site = article.siteName || location.hostname.replace(/^www\./, "");
    header.append(el(doc, "p", { class: "reader-site" }, site));
    header.append(el(doc, "h1", {}, article.title || doc.title));
    const meta = [article.byline, minutes(article.length || 0) + " min read"].filter(Boolean).join(" · ");
    header.append(el(doc, "p", { class: "reader-meta" }, meta));
    main.append(header);

    // The article as Readability cleaned it (no scripts). Parsed in a separate document: nothing in it runs.
    const parsed = new DOMParser().parseFromString(article.content, "text/html");
    const content = el(doc, "div", { class: "reader-content" });
    for (const node of Array.from(parsed.body.childNodes)) content.append(doc.importNode(node, true));
    main.append(content);
    body.append(bar, main);
    html.append(head, body);

    pageScroll = window.scrollY;
    page = doc.documentElement;
    try {
      pageSheets = doc.adoptedStyleSheets;
      doc.adoptedStyleSheets = [];
    } catch (e) {
      pageSheets = null;
    }
    doc.replaceChild(html, page);
    window.scrollTo(0, 0);
    port.postMessage({ type: "reader", on: true });
  }

  function hide() {
    document.replaceChild(page, document.documentElement);
    try {
      if (pageSheets) document.adoptedStyleSheets = pageSheets;
    } catch (e) {}
    page = null;
    pageSheets = null;
    window.scrollTo(0, pageScroll);
    port.postMessage({ type: "reader", on: false });
  }

  // Tab search: the page's visible text, sent once the page has settled and again when it is left (text added
  // while reading counts), so the tab tree can find the page later, loaded or not. Never from private tabs.
  const MAX_TEXT = 100000;
  const isPrivate = !!(browser.extension && browser.extension.inIncognitoContext);
  let sentText = null;
  function sendText() {
    if (isPrivate || page) return; // while the reader view shows, the page's own text is not in the document
    let text = "";
    try {
      text = ((document.body && document.body.innerText) || "").slice(0, MAX_TEXT);
    } catch (e) {
      return;
    }
    if (text === sentText) return;
    sentText = text;
    try {
      port.postMessage({ type: "text", url: location.href, text });
    } catch (e) {
      // The app went away (the tab closed): nothing to tell.
    }
  }
  setTimeout(sendText, 1500);
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "hidden") sendText();
  });
  window.addEventListener("pagehide", sendText);
})();
