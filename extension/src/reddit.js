// Groveguard on Reddit: 18+ (NSFW) posts are hidden from feeds and search, and 18+ communities, profiles and posts
// are blocked like any other 18+ site. Locked on, like the 18+ lists.
(() => {
  if (window !== window.top) return;
  const api = typeof browser !== 'undefined' ? browser : chrome;
  const send = m => { try { const p = api.runtime.sendMessage(m, () => void api.runtime.lastError); if (p && p.catch) p.catch(() => { }); } catch (e) { } };

  // 1. hide 18+ posts wherever they're listed (new Reddit, search, old Reddit)
  const HIDE = [
    'shreddit-post[nsfw]', 'shreddit-post:has([icon-name="nsfw-fill"])', 'shreddit-post:has(shreddit-blurred-container[reason="nsfw"])',
    'article:has(shreddit-post[nsfw])', 'article:has([icon-name="nsfw-fill"])',
    '[data-faceplate-tracking-context*=\'"nsfw":true\']', 'faceplate-tracker:has([icon-name="nsfw-fill"])',
    'search-telemetry-tracker:has([icon-name="nsfw-fill"])', 'shreddit-blurred-container[reason="nsfw"]',
    'community-highlight-card:has([icon-name="nsfw-fill"])', 'li:has(> [icon-name="nsfw-fill"])',
    '.thing.over18', '.search-result:has(.nsfw-stamp)', '.link:has(.nsfw-stamp)',
  ];
  const css = document.createElement('style');
  css.textContent = HIDE.join(',\n') + ' { display: none !important; }';
  (document.head || document.documentElement).appendChild(css);

  // 2. block 18+ pages: communities and profiles marked 18+, 18+ posts, Reddit's own "are you over 18?" gates
  let blocked = false, lastPath = '';
  const known = new Map(); // "/r/name" -> true/false
  const block = why => { if (blocked) return; blocked = true; send({ adultPage: 'reddit: ' + why, reason: '18+ on Reddit (' + why + ')' }); };

  async function over18(kind, name) {
    const key = kind + '/' + name.toLowerCase();
    if (known.has(key)) return known.get(key);
    let v = false;
    try {
      const r = await fetch('/' + kind + '/' + encodeURIComponent(name) + '/about.json', { credentials: 'include' });
      const j = await r.json();
      const d = j && j.data || {};
      v = !!(d.over18 || d.over_18 || d.subreddit && (d.subreddit.over_18 || d.subreddit.over18));
    } catch (e) { }
    known.set(key, v);
    return v;
  }

  function check() {
    if (blocked) return;
    const path = location.pathname;
    if (/^\/over18/.test(path)) return block('18+ gate');
    // Reddit's own 18+ gates and blocking dialogs
    if (document.querySelector('xpromo-nsfw-blocking-container, #nsfw-qr-dialog, [id^="configured-xpromo-blocking_xpromo_nsfw"], shreddit-async-loader[bundlename*="nsfw_blocking"], .interstitial .over18'))
      return block('18+ gate');
    // an 18+ post page
    if (/\/comments\//.test(path)) {
      const main = document.querySelector('shreddit-post');
      if (main && (main.hasAttribute('nsfw') || main.querySelector('[icon-name="nsfw-fill"]'))) return block('18+ post');
      if (document.querySelector('.thing.link.over18')) return block('18+ post');
    }
    if (path === lastPath) return;
    lastPath = path;
    const m = path.match(/^\/(r|user|u)\/([^/?#]+)/i);
    if (m && !/^(all|popular|friends|mod)$/i.test(m[2])) {
      const kind = m[1].toLowerCase() === 'r' ? 'r' : 'user';
      over18(kind, m[2]).then(v => { if (v && location.pathname.indexOf('/' + m[1] + '/' + m[2]) === 0) block(kind === 'r' ? '18+ community' : '18+ profile'); });
    }
  }
  check();
  document.addEventListener('DOMContentLoaded', check);
  new MutationObserver(() => { clearTimeout(check.t); check.t = setTimeout(check, 250); })
    .observe(document.documentElement, { childList: true, subtree: true });
  setInterval(check, 1000); // Reddit changes pages without reloading
})();
