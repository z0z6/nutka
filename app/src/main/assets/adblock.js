/*
 * Nutka – bloker reklam dla m.youtube.com (wstrzykiwany na początku strony).
 *
 * 1. Usuwa reklamy z danych, które YouTube przesyła stronie (odtwarzacz: adPlacements, adSlots,
 *    playerAds; lista filmów i wyniki wyszukiwania: promowane pozycje) – reklama w ogóle się nie ładuje.
 * 2. Ukrywa elementy reklamowe na stronie (CSS).
 * 3. Gdy reklama mimo to się pojawi – wycisza ją, przewija do końca i klika „Pomiń”.
 */
(function () {
  'use strict';
  var W = window;
  if (W.__nutkaAdblock) return;
  W.__nutkaAdblock = true;

  // ---------- 1. czyszczenie danych ----------

  // Klucze usuwane z każdego obiektu w odpowiedziach YouTube.
  var PRUNE_KEYS = [
    'adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams',
    'enforcementMessageViewModel'
  ];

  // Elementy list (strona główna, wyniki, proponowane), które w całości są reklamą.
  var AD_RENDERERS = {
    adSlotRenderer: 1, promotedSparklesWebRenderer: 1, promotedSparklesTextSearchRenderer: 1,
    promotedVideoRenderer: 1, compactPromotedVideoRenderer: 1, compactPromotedItemRenderer: 1,
    searchPyvRenderer: 1, bannerPromoRenderer: 1, statementBannerRenderer: 1,
    brandVideoSingletonRenderer: 1, brandVideoShelfRenderer: 1, mealbarPromoRenderer: 1,
    inFeedAdLayoutRenderer: 1, displayAdRenderer: 1, adBreakServiceRenderer: 1,
    actionCompanionAdRenderer: 1, companionAdRenderer: 1, adsEngagementPanelContentRenderer: 1
  };
  var WRAPPERS = ['richItemRenderer', 'richSectionRenderer'];

  // Szybki test tekstu przed parsowaniem – większość JSON-ów na stronie nie zawiera reklam.
  var AD_HINT = /adPlacements|adSlots|playerAds|adSlotRenderer|[Pp]romoted|PyvRenderer|AdRenderer|AdLayoutRenderer|bannerPromo|statementBanner|brandVideo|mealbarPromo|enforcementMessage|adBreakHeartbeat/;

  function isAdItem(item) {
    if (!item || typeof item !== 'object' || Array.isArray(item)) return false;
    for (var k in item) {
      if (!Object.prototype.hasOwnProperty.call(item, k)) continue;
      if (AD_RENDERERS[k]) return true;
      if (WRAPPERS.indexOf(k) >= 0 && item[k] && item[k].content && typeof item[k].content === 'object') {
        for (var c in item[k].content) {
          if (AD_RENDERERS[c]) return true;
        }
      }
    }
    return false;
  }

  function prune(node, depth) {
    if (!node || typeof node !== 'object' || depth > 80) return;
    if (Array.isArray(node)) {
      for (var i = node.length - 1; i >= 0; i--) {
        if (isAdItem(node[i])) node.splice(i, 1);
        else prune(node[i], depth + 1);
      }
      return;
    }
    for (var p = 0; p < PRUNE_KEYS.length; p++) {
      if (Object.prototype.hasOwnProperty.call(node, PRUNE_KEYS[p])) {
        try { delete node[PRUNE_KEYS[p]]; } catch (e) { /* obiekt zamrożony */ }
      }
    }
    for (var key in node) {
      if (!Object.prototype.hasOwnProperty.call(node, key)) continue;
      var v = node[key];
      if (v && typeof v === 'object') {
        if (isAdItem(v) && key !== 'content') {
          // pojedyncza reklama trzymana bezpośrednio w polu (nie w liście)
          try { delete node[key]; } catch (e) { /* ignoruj */ }
        } else {
          prune(v, depth + 1);
        }
      }
    }
  }

  function safePrune(obj) {
    try { prune(obj, 0); } catch (e) { /* nigdy nie psujemy strony */ }
    return obj;
  }
  W.__nutkaPrune = safePrune; // do testów

  // JSON.parse – YouTube parsuje nim dane strony i odpowiedzi API.
  var origParse = JSON.parse;
  var wrappedParse = function parse(text, reviver) {
    var result = origParse.apply(this, arguments);
    try {
      if (result && typeof result === 'object' && typeof text === 'string' &&
          text.length > 200 && AD_HINT.test(text)) {
        safePrune(result);
      }
    } catch (e) { /* ignoruj */ }
    return result;
  };
  try { wrappedParse.toString = function () { return origParse.toString(); }; } catch (e) { /* ignoruj */ }
  JSON.parse = wrappedParse;

  // fetch(...).then(r => r.json()) – odpowiedzi /youtubei/v1/player, /next, /browse, /search.
  if (W.Response && W.Response.prototype && W.Response.prototype.json) {
    var origJson = W.Response.prototype.json;
    W.Response.prototype.json = function () {
      var url = this.url || '';
      var p = origJson.apply(this, arguments);
      if (url.indexOf('/youtubei/') < 0 && url.indexOf('youtube') < 0) return p;
      return p.then(function (data) { return safePrune(data); });
    };
  }

  // XMLHttpRequest z responseType = 'json'.
  try {
    var XHR = W.XMLHttpRequest && W.XMLHttpRequest.prototype;
    var desc = XHR && Object.getOwnPropertyDescriptor(XHR, 'response');
    if (desc && desc.get && desc.configurable) {
      Object.defineProperty(XHR, 'response', {
        configurable: true,
        enumerable: desc.enumerable,
        get: function () {
          var r = desc.get.call(this);
          if (r && typeof r === 'object' && this.responseType === 'json') safePrune(r);
          return r;
        }
      });
    }
  } catch (e) { /* ignoruj */ }

  // Dane wpisane w HTML strony: var ytInitialPlayerResponse = {...}, ytInitialData = {...}
  ['ytInitialPlayerResponse', 'ytInitialData'].forEach(function (name) {
    try {
      var value = W[name];
      if (value && typeof value === 'object') safePrune(value);
      Object.defineProperty(W, name, {
        configurable: true,
        enumerable: true,
        get: function () { return value; },
        set: function (v) {
          if (v && typeof v === 'object') safePrune(v);
          value = v;
        }
      });
    } catch (e) { /* ignoruj */ }
  });

  if (typeof document === 'undefined') return; // środowisko testowe bez strony

  // ---------- 2. ukrywanie elementów reklamowych ----------

  var HIDE = [
    // m.youtube.com
    'ad-slot-renderer', 'ytm-ad-slot-renderer', 'ytm-promoted-sparkles-web-renderer',
    'ytm-promoted-sparkles-text-search-renderer', 'ytm-promoted-video-renderer',
    'ytm-compact-promoted-video-renderer', 'ytm-compact-promoted-item-renderer',
    'ytm-companion-ad-renderer', 'ytm-companion-slot', 'ytm-in-feed-ad-layout-renderer',
    'ytm-display-ad-renderer', 'ytm-banner-promo-renderer', 'ytm-statement-banner-renderer',
    'ytm-brand-video-singleton-renderer', 'ytm-brand-video-shelf-renderer',
    'ytm-mealbar-promo-renderer', 'ytm-search-pyv-renderer', 'ytm-ads-engagement-panel-content-renderer',
    'ytm-enforcement-message-view-model', 'panel-ad-header-image-lockup-view-model',
    // odtwarzacz
    '.ytp-ad-module', '.video-ads', '#player-ads', '.ytp-ad-overlay-container', '.ytp-ad-overlay-slot',
    '.ytp-ad-image-overlay', '.ytp-ad-text-overlay', '.ytp-featured-product',
    // www.youtube.com (gdyby strona przełączyła się na wersję komputerową)
    'ytd-ad-slot-renderer', 'ytd-promoted-sparkles-web-renderer', 'ytd-promoted-video-renderer',
    'ytd-compact-promoted-video-renderer', 'ytd-display-ad-renderer', 'ytd-in-feed-ad-layout-renderer',
    'ytd-banner-promo-renderer', 'ytd-statement-banner-renderer', 'ytd-search-pyv-renderer',
    'ytd-player-legacy-desktop-watch-ads-renderer', 'ytd-enforcement-message-view-model',
    'ytd-mealbar-promo-renderer', '#masthead-ad',
    // kontenery, w których siedzi tylko reklama (selektor :has – nowszy WebView)
    'ytm-rich-item-renderer:has(> ad-slot-renderer)',
    'ytm-rich-item-renderer:has(ytm-promoted-sparkles-web-renderer)',
    'ytm-item-section-renderer:has(> lazy-list > ad-slot-renderer:only-child)',
    'ytm-engagement-panel-section-list-renderer:has(ytm-ads-engagement-panel-content-renderer)',
    'ytd-rich-item-renderer:has(> #content > ytd-ad-slot-renderer)',
    'tp-yt-paper-dialog:has(ytd-enforcement-message-view-model)',
    'bottom-sheet-container:has(ytm-enforcement-message-view-model)'
  ];
  // Każdy selektor osobno: nieobsługiwany selektor (np. :has) nie unieważni pozostałych.
  var css = HIDE.map(function (s) { return s + '{display:none!important}'; }).join('\n');

  function addStyle() {
    if (document.getElementById('nutka-adblock-css')) return true;
    var parent = document.head || document.documentElement;
    if (!parent) return false;
    var st = document.createElement('style');
    st.id = 'nutka-adblock-css';
    st.textContent = css;
    parent.appendChild(st);
    return true;
  }
  if (!addStyle()) {
    var mo = new MutationObserver(function () { if (addStyle()) mo.disconnect(); });
    mo.observe(document, { childList: true, subtree: true });
  }

  // ---------- 3. pomijanie reklam, które się prześlizgną ----------

  var SKIP = [
    '.ytp-ad-skip-button', '.ytp-ad-skip-button-modern', '.ytp-skip-ad-button',
    '.ytp-ad-skip-button-slot button', '.ytp-ad-overlay-close-button',
    'button.ytp-ad-skip-button-container'
  ].join(',');

  var saved = null;      // stan dźwięku i prędkości filmu sprzed reklamy
  var adTicks = 0;       // ile kolejnych sprawdzeń trwa reklama
  var adSrc = null;

  function clickSkip(root) {
    var buttons = root.querySelectorAll(SKIP);
    for (var i = 0; i < buttons.length; i++) {
      try { buttons[i].click(); } catch (e) { /* ignoruj */ }
    }
  }

  function tick() {
    var player = document.querySelector('.html5-video-player');
    var video = player ? player.querySelector('video') : document.querySelector('video');
    var adShowing = !!player && (player.classList.contains('ad-showing') ||
      player.classList.contains('ad-interrupting'));

    if (adShowing && video) {
      if (!saved) saved = { muted: video.muted, rate: video.playbackRate || 1 };
      video.muted = true;
      var src = video.currentSrc || video.src;
      adTicks = (src === adSrc) ? adTicks + 1 : 1;
      adSrc = src;
      // przewijamy dopiero, gdy reklama trwa przez 2 sprawdzenia tego samego pliku –
      // żeby nigdy nie przewinąć właściwego filmu tuż po zakończeniu reklamy
      if (adTicks >= 2) {
        try { video.playbackRate = 16; } catch (e) { /* ignoruj */ }
        var d = video.duration;
        if (isFinite(d) && d > 0 && video.currentTime < d - 0.3) {
          try { video.currentTime = d - 0.1; } catch (e) { /* ignoruj */ }
        }
      }
      clickSkip(player);
    } else {
      adTicks = 0;
      adSrc = null;
      if (saved && video) {
        video.muted = saved.muted;
        try { video.playbackRate = saved.rate; } catch (e) { /* ignoruj */ }
      }
      saved = null;
      if (player) clickSkip(player); // nakładki reklamowe na filmie
    }
  }

  setInterval(function () {
    try { tick(); } catch (e) { /* ignoruj */ }
  }, 250);
})();
