/* Holt — page behaviour: theme, nav, reveals, scene mounting, the grove's scroll progress,
   counters, the terminal. Scenes live in js/scenes and register on window.HoltScenes. */
(() => {
  'use strict';

  const root = document.documentElement;
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const finePointer = matchMedia('(pointer: fine)').matches;
  const HoltScenes = window.HoltScenes || {};
  const HoltData = window.HoltData || {};

  root.style.scrollPaddingTop = '72px';

  /* ---------------- Theme ---------------- */

  const THEME_KEY = 'holt-theme';
  let theme = 'night';
  try {
    const saved = localStorage.getItem(THEME_KEY);
    if (saved === 'day' || saved === 'night') theme = saved;
  } catch (e) { /* storage may be unavailable */ }
  root.setAttribute('data-theme', theme);

  const handles = []; // { el, name, handle }

  function applyTheme(next) {
    theme = next;
    root.setAttribute('data-theme', next);
    try { localStorage.setItem(THEME_KEY, next); } catch (e) { /* ignore */ }
    handles.forEach((h) => {
      try { h.handle && h.handle.setTheme && h.handle.setTheme(next); }
      catch (err) { console.error('[holt] setTheme failed for', h.name, err); }
    });
    document.dispatchEvent(new CustomEvent('holt:theme', { detail: { theme: next } }));
  }

  const toggle = document.getElementById('theme-toggle');
  if (toggle) {
    toggle.addEventListener('click', () => {
      const next = theme === 'night' ? 'day' : 'night';
      const r = toggle.getBoundingClientRect();
      root.style.setProperty('--sweep-x', (r.left + r.width / 2) + 'px');
      root.style.setProperty('--sweep-y', (r.top + r.height / 2) + 'px');
      if (document.startViewTransition && !reduced) {
        document.startViewTransition(() => applyTheme(next));
      } else {
        applyTheme(next);
      }
    });
  }

  /* ---------------- Nav ---------------- */

  const nav = document.querySelector('.nav');
  const onNavScroll = () => nav && nav.classList.toggle('is-scrolled', scrollY > 24);
  addEventListener('scroll', onNavScroll, { passive: true });
  onNavScroll();

  const links = [...document.querySelectorAll('.nav__links a[href^="#"]')];
  const linkTargets = links.map((a) => document.querySelector(a.getAttribute('href'))).filter(Boolean);
  if ('IntersectionObserver' in window && linkTargets.length) {
    const linkIO = new IntersectionObserver((entries) => {
      entries.forEach((en) => {
        if (!en.isIntersecting) return;
        links.forEach((a) => a.classList.toggle('is-active', a.getAttribute('href') === '#' + en.target.id));
      });
    }, { rootMargin: '-35% 0px -55% 0px' });
    linkTargets.forEach((s) => linkIO.observe(s));
  }

  /* ---------------- Reveal on scroll ---------------- */

  const reveals = [...document.querySelectorAll('.reveal')];
  reveals.forEach((el) => {
    const parent = el.parentElement;
    if (parent && parent.classList.contains('stagger')) {
      const i = [...parent.children].indexOf(el);
      el.style.setProperty('--d', (i * 90) + 'ms');
    }
  });
  if (reduced || !('IntersectionObserver' in window)) {
    reveals.forEach((el) => el.classList.add('is-visible'));
  } else {
    const revealIO = new IntersectionObserver((entries) => {
      entries.forEach((en) => {
        if (!en.isIntersecting) return;
        en.target.classList.add('is-visible');
        revealIO.unobserve(en.target);
      });
    }, { threshold: 0.1, rootMargin: '0px 0px -6% 0px' });
    reveals.forEach((el) => revealIO.observe(el));
  }

  /* ---------------- Scenes ---------------- */

  document.querySelectorAll('[data-scene]').forEach((el) => {
    const name = el.dataset.scene;
    const factory = HoltScenes[name];
    if (!factory || typeof factory.mount !== 'function') {
      el.classList.add('scene--missing');
      console.warn('[holt] no scene registered for "' + name + '"');
      return;
    }
    let handle = null;
    try {
      handle = factory.mount(el, {
        theme,
        reducedMotion: reduced,
        variant: el.dataset.variant || 'default',
        data: HoltData,
      });
    } catch (err) {
      console.error('[holt] scene "' + name + '" failed to mount', err);
      return;
    }
    handles.push({ el, name, handle });
  });

  // A scene runs only while it is on screen and the tab is in front. Each handle remembers whether its
  // element is in view, so that a tab coming back can resume exactly the scenes that should be running.
  function tellVisible(h, visible) {
    if (!h.handle || !h.handle.setVisible) return;
    try { h.handle.setVisible(visible); }
    catch (err) { console.error('[holt] setVisible failed for', h.name, err); }
  }
  if ('IntersectionObserver' in window) {
    const visIO = new IntersectionObserver((entries) => {
      entries.forEach((en) => {
        const h = handles.find((x) => x.el === en.target);
        if (!h) return;
        h.inView = en.isIntersecting;
        tellVisible(h, h.inView && !document.hidden);
      });
    }, { rootMargin: '15% 0px 15% 0px' });
    handles.forEach((h) => visIO.observe(h.el));
  } else {
    handles.forEach((h) => { h.inView = true; tellVisible(h, true); });
  }

  document.addEventListener('visibilitychange', () => {
    handles.forEach((h) => tellVisible(h, !document.hidden && !!h.inView));
  });

  /* ---------------- Hero ---------------- */

  const hero = document.querySelector('.hero');
  const heroContent = document.querySelector('.hero__content');
  const heroCue = document.querySelector('.hero__cue');
  if (hero) {
    // A timeout rather than an animation frame, so the entrance also runs in a background tab.
    setTimeout(() => hero.classList.add('is-in'), 80);
    if (!reduced) {
      let heroTick = false;
      const heroScroll = () => {
        if (heroTick) return;
        heroTick = true;
        requestAnimationFrame(() => {
          heroTick = false;
          const y = scrollY;
          const h = innerHeight || 1;
          if (y > 2 && y < h) {
            const p = y / h;
            heroContent.style.transform = 'translateY(' + (p * 90).toFixed(1) + 'px)';
            heroContent.style.opacity = String(Math.max(0, 1 - p * 1.35));
            if (heroCue) heroCue.style.opacity = String(Math.max(0, 1 - p * 5));
          } else if (y <= 2) {
            heroContent.style.transform = '';
            heroContent.style.opacity = '';
            if (heroCue) heroCue.style.opacity = '';
          }
        });
      };
      addEventListener('scroll', heroScroll, { passive: true });
    }
  }

  /* ---------------- The grove: scroll progress through the seasons ---------------- */

  const grove = document.getElementById('grove');
  const seasonCaps = [...document.querySelectorAll('.grove__season')];
  const seasonDots = [...document.querySelectorAll('.grove__dot')];
  let lastSeason = -1;
  let groveTick = false;

  function updateGrove() {
    if (!grove) return;
    const r = grove.getBoundingClientRect();
    const total = Math.max(1, r.height - innerHeight);
    const p = Math.min(1, Math.max(0, -r.top / total));
    const h = handles.find((x) => x.name === 'seasons');
    if (h && h.handle && h.handle.setProgress) {
      try { h.handle.setProgress(p); } catch (err) { console.error('[holt] seasons.setProgress', err); }
    }
    // The sound layer follows the season too, and listens for this rather than reading the scroll again.
    document.dispatchEvent(new CustomEvent('holt:grove', { detail: { p } }));
    // Four seasons, with the first held a little longer so the scene has time to settle.
    const idx = p < 0.27 ? 0 : p < 0.52 ? 1 : p < 0.77 ? 2 : 3;
    if (idx !== lastSeason) {
      lastSeason = idx;
      seasonCaps.forEach((c, i) => c.classList.toggle('is-active', i === idx));
      seasonDots.forEach((d, i) => d.classList.toggle('is-active', i === idx));
    }
  }
  const onGroveScroll = () => {
    if (groveTick) return;
    groveTick = true;
    requestAnimationFrame(() => { groveTick = false; updateGrove(); });
  };
  addEventListener('scroll', onGroveScroll, { passive: true });
  addEventListener('resize', onGroveScroll);
  updateGrove();

  /* ---------------- Counters ---------------- */

  function formatNumber(n, decimals) {
    const s = n.toFixed(decimals);
    const parts = s.split('.');
    parts[0] = parts[0].replace(/\B(?=(\d{3})+(?!\d))/g, ' ');
    return parts.join('.');
  }

  const counters = [...document.querySelectorAll('[data-count]')];
  function runCounter(el) {
    const target = parseFloat(el.dataset.count);
    const decimals = parseInt(el.dataset.decimals || '0', 10);
    const dur = reduced ? 0 : 1900;
    const t0 = performance.now();
    const tick = (t) => {
      const p = dur ? Math.min(1, (t - t0) / dur) : 1;
      const e = 1 - Math.pow(1 - p, 4);
      el.textContent = formatNumber(target * e, decimals);
      if (p < 1) requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  }
  if ('IntersectionObserver' in window) {
    const countIO = new IntersectionObserver((entries) => {
      entries.forEach((en) => {
        if (!en.isIntersecting) return;
        countIO.unobserve(en.target);
        runCounter(en.target);
      });
    }, { threshold: 0.5 });
    counters.forEach((el) => countIO.observe(el));
  } else {
    counters.forEach(runCounter);
  }

  /* ---------------- Cards: a spotlight that follows the pointer ---------------- */

  if (finePointer) {
    document.querySelectorAll('.card').forEach((card) => {
      card.addEventListener('pointermove', (e) => {
        const r = card.getBoundingClientRect();
        card.style.setProperty('--mx', (e.clientX - r.left) + 'px');
        card.style.setProperty('--my', (e.clientY - r.top) + 'px');
      });
    });
  }

  /* ---------------- Buttons lean towards the pointer ---------------- */

  if (finePointer && !reduced) {
    document.querySelectorAll('.btn').forEach((btn) => {
      btn.addEventListener('pointermove', (e) => {
        const r = btn.getBoundingClientRect();
        const dx = (e.clientX - (r.left + r.width / 2)) / r.width;
        const dy = (e.clientY - (r.top + r.height / 2)) / r.height;
        btn.style.transform = 'translate(' + (dx * 6).toFixed(1) + 'px, ' + (dy * 6 - 2).toFixed(1) + 'px)';
      });
      btn.addEventListener('pointerleave', () => { btn.style.transform = ''; });
    });
  }

  /* ---------------- Terminal: Holt answering UCI, replayed from a real session ---------------- */

  const termBody = document.getElementById('terminal-body');
  const termScript = Array.isArray(HoltData.terminal) ? HoltData.terminal : [];
  if (termBody && termScript.length) {
    let started = false;
    const sleep = (ms) => new Promise((res) => setTimeout(res, reduced ? 0 : ms));
    const cursor = document.createElement('span');
    cursor.className = 'terminal__cursor';

    async function typeLine(line) {
      const div = document.createElement('div');
      div.className = line.type || 'out';
      termBody.appendChild(div);
      termBody.appendChild(cursor);
      if (line.type === 'in' && !reduced) {
        for (const ch of line.text) {
          div.textContent += ch;
          await sleep(38 + Math.random() * 50);
        }
      } else {
        div.textContent = line.text;
      }
      termBody.scrollTop = termBody.scrollHeight;
      await sleep(line.delay != null ? line.delay : (line.type === 'in' ? 420 : 70));
    }

    async function run() {
      termBody.textContent = '';
      for (const line of termScript) await typeLine(line);
      termBody.appendChild(cursor);
    }

    const startTerminal = () => {
      if (started) return;
      started = true;
      run();
    };
    if ('IntersectionObserver' in window) {
      const termIO = new IntersectionObserver((entries) => {
        if (entries.some((en) => en.isIntersecting)) { termIO.disconnect(); startTerminal(); }
      }, { threshold: 0.35 });
      termIO.observe(termBody.parentElement);
    } else {
      startTerminal();
    }
    termBody.parentElement.addEventListener('click', () => { if (started) { started = false; startTerminal(); } });
  }
})();
