/* Holt — ambient sound: wind through the birch trunks, birds in the grove, the fire in the
   stove. Every sound is synthesised here with the Web Audio API, as the scenes are painted with code:
   no file is fetched and no library is used. The sound is off until the visitor turns it on with the
   button in the nav, because browsers hold sound back until a gesture and nobody should be met by a
   crackling fire from a tab. The choice is remembered under 'holt-sound', and a remembered "on" still
   waits silently for the first click, pointer or key before it plays.

   Each voice is a few nodes: looping white noise through filters whose frequency and gain drift on slow
   oscillators, oscillators for the tonal parts, and short events (crackles, chirps, rustles, a creak)
   written a little ahead onto gains that are there all the time, from a timer rather than per frame, so
   an event costs no nodes. What plays is mixed by what is on screen: an IntersectionObserver on the
   sections gives each a weight from how much of the viewport it covers, and the grove's voices follow the
   season from the scroll progress main.js reports as 'holt:grove'. Every level is ramped with
   setTargetAtTime, so sections, seasons and themes crossfade instead of switching. The whole thing is
   meant to stay at the level of a quiet room and under a couple of percent of a core: about eighty
   nodes, no ScriptProcessor and no worklet. window.HoltSound exposes enabled(), set(on), cue(name) and level(), the
   last read from an analyser on the master output so a test can see that something plays. */
(() => {
  'use strict';

  const KEY = 'holt-sound';
  const button = document.getElementById('sound-toggle');
  const Ctx = window.AudioContext || window.webkitAudioContext;
  if (!Ctx) {
    if (button) button.hidden = true;
    return;
  }

  const MASTER = 0.25;   // the master level: a quiet room
  const RAMP = 0.5;      // the crossfades' time constant; setTargetAtTime is within 5 percent after three
  const LOOKAHEAD = 0.6; // how far ahead events are written, in seconds
  const TICK = 200;      // the scheduler's period, in milliseconds
  // How loud each voice is at full weight, before the master. The filters pass very different shares of the
  // noise, so these bring the voices to the same quiet room.
  const LEVEL = { wind: 2.5, birds: 0.8, cuckoo: 0.8, insects: 0.35, leaves: 1.2, creak: 1.2, fire: 2 };

  let ctx = null;
  let graph = null;      // the voices, once the context exists
  let on = false;        // the visitor's choice
  let timer = 0;
  let offTimer = 0;
  let warned = false;
  const events = [];     // { next, fire(t) }: fire writes the event at t and returns the gap to the next

  const rand = (a, b) => a + Math.random() * (b - a);
  const expo = (mean) => -Math.log(1 - Math.random()) * mean; // Poisson gaps: irregular, never a rhythm
  const clamp01 = (x) => Math.min(1, Math.max(0, x));

  /* ---------------- What is on screen ---------------- */

  // The front page's sections, and the play page's one, which sounds like the front page's quiet sections.
  const SECTIONS = ['top', 'name', 'engine', 'game', 'grove', 'kaffe', 'get', 'play-section'];
  const weights = { footer: 0 };
  SECTIONS.forEach((id) => { weights[id] = 0; });
  const watched = SECTIONS.map((id) => document.getElementById(id)).filter(Boolean);
  const footer = document.querySelector('.footer');
  if (footer) watched.push(footer);

  let p = 0; // the grove's progress through the year, as main.js computes it
  const grove = document.getElementById('grove');
  if (grove) {
    const r = grove.getBoundingClientRect();
    p = clamp01(-r.top / Math.max(1, r.height - innerHeight));
  }
  let theme = document.documentElement.dataset.theme === 'day' ? 'day' : 'night';

  if ('IntersectionObserver' in window) {
    const steps = [];
    for (let i = 0; i <= 50; i++) steps.push(i / 50);
    // The weight is how much of the viewport the section fills, not the section's own ratio: the grove is
    // several screens tall and would otherwise never count for much, however much of the screen it has.
    const io = new IntersectionObserver((entries) => {
      entries.forEach((en) => {
        const key = en.target.id || 'footer';
        weights[key] = en.isIntersecting ? clamp01(en.intersectionRect.height / Math.max(1, innerHeight)) : 0;
      });
      remix();
    }, { threshold: steps, rootMargin: '15% 0px 15% 0px' });
    watched.forEach((el) => io.observe(el));
  } else {
    weights.top = 1;
  }

  document.addEventListener('holt:grove', (e) => {
    if (e.detail && typeof e.detail.p === 'number') { p = e.detail.p; remix(); }
  });
  document.addEventListener('holt:theme', (e) => {
    theme = e.detail && e.detail.theme === 'day' ? 'day' : 'night';
    remix();
  });

  // The seasons sit on main.js's marks, 0.27, 0.52 and 0.77, and crossfade over 0.08 around each one.
  function seasons(prog) {
    const edge = (x) => clamp01(0.5 + x / 0.08);
    const a = edge(prog - 0.27);
    const b = edge(prog - 0.52);
    const c = edge(prog - 0.77);
    return [1 - a, a - b, b - c, c];
  }

  // The scroll fires remix many times a second in the grove; a short hold keeps the automation timelines
  // from filling with ramps that are replaced before they begin.
  let remixPending = false;
  function remix() {
    if (!graph || remixPending) return;
    remixPending = true;
    setTimeout(() => { remixPending = false; mix(); }, 80);
  }

  function mix() {
    if (!graph) return;
    const t = ctx.currentTime;
    const w = weights;
    const g = w.grove;
    const [sp, su, au, wi] = seasons(p);
    const night = theme === 'night' ? 1 : 0;
    // The quiet sections keep the wind far off, at a tenth, so the sound never falls to nothing between them.
    const room = 0.1 * (w.name + w.engine + w.game + w.get + w['play-section']);
    const wind = Math.min(1, w.top + w.footer + room + g * (0.25 * sp + 0.6 * su + 0.7 * au + 0.7 * wi));
    // How cold the wind sounds: thin by night, and in the grove the winter's is thin whatever the theme.
    const cold = clamp01(night * (1 - g) + g * (0.15 * sp + 0.45 * au + wi));
    graph.wind.set(wind, cold, w.top + w.footer, t);
    graph.birds.set(g * (0.6 * sp + su + 0.15 * au), g * (0.6 * sp / 4 + su / 2.5 + 0.15 * au / 10), t);
    graph.cuckoo.set(g * su, t);
    graph.insects.set(g * su, t);
    graph.leaves.set(g * au, t);
    graph.creak.set(g * wi, t);
    graph.fire.set(w.kaffe, 1 - night, t);
  }

  /* ---------------- Building blocks ---------------- */

  function gain(v) {
    const g = ctx.createGain();
    g.gain.value = v;
    return g;
  }

  function filter(type, f, q) {
    const b = ctx.createBiquadFilter();
    b.type = type;
    b.frequency.value = f;
    b.Q.value = q;
    return b;
  }

  function noiseBuffer() {
    const n = ctx.sampleRate * 2;
    const buf = ctx.createBuffer(1, n, ctx.sampleRate);
    const d = buf.getChannelData(0);
    for (let i = 0; i < n; i++) d[i] = Math.random() * 2 - 1;
    return buf;
  }

  // Every noise source loops the same two seconds, started at its own offset so that no two are in step.
  function noise(buf) {
    const src = ctx.createBufferSource();
    src.buffer = buf;
    src.loop = true;
    src.start(0, Math.random() * buf.duration);
    return src;
  }

  // A slow sine added onto parameters, each through its own depth.
  function lfo(hz, targets) {
    const osc = ctx.createOscillator();
    osc.frequency.value = hz;
    targets.forEach(([param, depth]) => {
      const g = gain(depth);
      osc.connect(g);
      g.connect(param);
    });
    osc.start();
  }

  function tone(type, f) {
    const osc = ctx.createOscillator();
    osc.type = type;
    osc.frequency.value = f;
    osc.start();
    return osc;
  }

  // A short envelope on a gain that is otherwise silent: up over `attack`, then down with the time
  // constant `tail`. Events on one gain are written in time order, so a late tail is simply cut.
  function burst(g, t, level, attack, tail) {
    g.gain.setValueAtTime(0, t);
    g.gain.linearRampToValueAtTime(level, t + attack);
    g.gain.setTargetAtTime(0, t + attack, tail);
  }

  const ramp = (param, v, t) => param.setTargetAtTime(v, t, RAMP);

  /* ---------------- The voices ---------------- */

  // Wind through the trunks: a broad band swelling and falling on two slow rates that share no period, a
  // thin resonant band for the whistle in the gusts, and now and then a rustle of leaves.
  function windVoice(buf, dest) {
    const out = gain(0);
    out.connect(dest);
    const body = filter('bandpass', 420, 0.8);
    const swell = gain(0.4);
    noise(buf).connect(body);
    body.connect(swell);
    swell.connect(out);
    const whistle = filter('bandpass', 1500, 9);
    const wg = gain(0.04);
    noise(buf).connect(whistle);
    whistle.connect(wg);
    wg.connect(out);
    // The two depths together stay under the night's base, so the wind falls to a breath, never to nothing.
    lfo(0.05, [[swell.gain, 0.14], [body.frequency, 130], [wg.gain, 0.03]]);
    lfo(0.13, [[swell.gain, 0.09], [body.frequency, 60]]);
    const rustle = filter('bandpass', 4500, 1.2);
    const rg = gain(0);
    noise(buf).connect(rustle);
    rustle.connect(rg);
    rg.connect(out);
    let cold = 0;
    let near = 0; // the hero's and the footer's weight: the rustles belong to them, not to the room tone
    events.push({
      next: 0,
      fire(t) {
        if (near < 0.1) return 1;
        rustle.frequency.setValueAtTime(rand(3500, 6000), t);
        burst(rg, t, rand(0.15, 0.3) * (1 - 0.4 * cold), rand(0.06, 0.1), rand(0.1, 0.2));
        return rand(6, 15) * (0.85 + 0.3 * cold);
      },
    });
    return {
      set(level, c, n, t) {
        cold = c;
        near = n;
        ramp(out.gain, level * LEVEL.wind, t);
        ramp(body.frequency, 380 + 300 * c, t);
        ramp(swell.gain, 0.42 - 0.14 * c, t);
        ramp(wg.gain, 0.03 + 0.05 * c, t);
      },
    };
  }


  // Two birds, each an oscillator that calls in short glides; the rate of calling follows the season.
  function birdVoice(dest) {
    const out = gain(0);
    out.connect(dest);
    let rate = 0; // calls a second, shared by the two
    [[2600, 'triangle'], [3600, 'sine']].forEach(([base, type]) => {
      const osc = tone(type, base);
      const g = gain(0);
      osc.connect(g);
      g.connect(out);
      events.push({
        next: 0,
        fire(t) {
          if (rate < 0.01) return 1;
          const n = 2 + Math.floor(Math.random() * 4);
          let tt = t;
          for (let k = 0; k < n; k++) {
            const f0 = base * rand(0.8, 1.3);
            const d = rand(0.05, 0.12);
            osc.frequency.setValueAtTime(f0, tt);
            osc.frequency.exponentialRampToValueAtTime(f0 * rand(0.7, 1.45), tt + d);
            burst(g, tt, rand(0.15, 0.3), 0.012, d / 3);
            tt += d + rand(0.06, 0.16);
          }
          return tt - t + expo(2 / rate);
        },
      });
    });
    return {
      set(level, r, t) {
        rate = r;
        ramp(out.gain, level * LEVEL.birds, t);
      },
    };
  }

  // The cuckoo: two sine notes a minor third apart, a few times over, every twenty to forty seconds of summer.
  function cuckooVoice(dest) {
    const out = gain(0);
    out.connect(dest);
    const osc = tone('sine', 740);
    const g = gain(0);
    osc.connect(g);
    g.connect(out);
    let active = 0;
    const note = (t, f, d) => {
      osc.frequency.setValueAtTime(f, t);
      g.gain.setValueAtTime(0, t);
      g.gain.setTargetAtTime(0.25, t, 0.02);
      g.gain.setTargetAtTime(0, t + d, 0.04);
    };
    events.push({
      next: 0,
      fire(t) {
        if (active < 0.3) return 2;
        const reps = 2 + Math.floor(Math.random() * 3);
        let tt = t;
        for (let k = 0; k < reps; k++) {
          note(tt, 740, 0.2);
          note(tt + 0.3, 622, 0.26);
          tt += rand(0.95, 1.2);
        }
        return tt - t + rand(20, 40);
      },
    });
    return {
      set(level, t) {
        active = level;
        ramp(out.gain, level * LEVEL.cuckoo, t);
      },
    };
  }

  // The insects of summer: a very quiet high band of noise, slowly waxing and waning.
  function insectVoice(buf, dest) {
    const out = gain(0);
    out.connect(dest);
    const bp = filter('bandpass', 6500, 4);
    const g = gain(1);
    noise(buf).connect(bp);
    bp.connect(g);
    g.connect(out);
    lfo(0.3, [[g.gain, 0.5]]);
    return { set(level, t) { ramp(out.gain, level * LEVEL.insects, t); } };
  }

  // Dry leaves in the autumn wind: crisp rustles, often.
  function leafVoice(buf, dest) {
    const out = gain(0);
    out.connect(dest);
    const bp = filter('bandpass', 5200, 1.5);
    const env = gain(0);
    noise(buf).connect(bp);
    bp.connect(env);
    env.connect(out);
    let active = 0;
    events.push({
      next: 0,
      fire(t) {
        if (active < 0.05) return 1;
        bp.frequency.setValueAtTime(rand(3500, 6500), t);
        burst(env, t, rand(0.3, 0.7), rand(0.02, 0.05), rand(0.05, 0.12));
        return expo(1.5 / active);
      },
    });
    return {
      set(level, t) {
        active = level;
        ramp(out.gain, level * LEVEL.leaves, t);
      },
    };
  }

  // Frozen trunks creaking in winter: a sawtooth groaning upwards through a resonance, rarely.
  function creakVoice(dest) {
    const out = gain(0);
    out.connect(dest);
    const osc = tone('sawtooth', 80);
    const bp = filter('bandpass', 400, 8);
    const env = gain(0);
    osc.connect(bp);
    bp.connect(env);
    env.connect(out);
    let active = 0;
    events.push({
      next: 0,
      fire(t) {
        if (active < 0.3) return 2;
        const d = rand(0.5, 1.1);
        const f0 = rand(60, 90);
        osc.frequency.setValueAtTime(f0, t);
        osc.frequency.linearRampToValueAtTime(f0 * rand(1.3, 1.8), t + d);
        bp.frequency.setValueAtTime(rand(250, 400), t);
        bp.frequency.linearRampToValueAtTime(rand(500, 900), t + d);
        env.gain.setValueAtTime(0, t);
        env.gain.setTargetAtTime(0.2, t, d * 0.3);
        env.gain.setTargetAtTime(0, t + d, 0.15);
        return d + rand(8, 20);
      },
    });
    return {
      set(level, t) {
        active = level;
        ramp(out.gain, level * LEVEL.creak, t);
      },
    };
  }

  // The fire in the stove: a low rumble with slow motion, a mid band for the flame's breath, and crackles
  // at irregular gaps with the odd burst as a log settles. By day the fire is embers, sparser and lower.
  function fireVoice(buf, dest) {
    const out = gain(0);
    out.connect(dest);
    const lp = filter('lowpass', 120, 1.2);
    const rg = gain(1);
    noise(buf).connect(lp);
    lp.connect(rg);
    rg.connect(out);
    lfo(0.08, [[rg.gain, 0.3], [lp.frequency, 35]]);
    const bp = filter('bandpass', 450, 0.9);
    const bg = gain(0.15);
    noise(buf).connect(bp);
    bp.connect(bg);
    bg.connect(out);
    lfo(0.37, [[bg.gain, 0.07]]);
    // Three crackle chains in turn, so a pop is seldom cut off by the next.
    const crackles = [0, 1, 2].map(() => {
      const f = filter('bandpass', 3000, 5);
      const env = gain(0);
      noise(buf).connect(f);
      f.connect(env);
      env.connect(out);
      return { f, env };
    });
    let k = 0;
    let active = 0;
    let embers = 0;
    let burstLeft = 0;
    events.push({
      next: 0,
      fire(t) {
        if (active < 0.05) return 1;
        const c = crackles[k++ % crackles.length];
        c.f.frequency.setValueAtTime(1500 * Math.pow(5000 / 1500, Math.random()), t);
        burst(c.env, t, rand(0.3, 1) * (1 - 0.3 * embers), 0.002, rand(0.02, 0.06) / 4);
        if (burstLeft > 0) {
          burstLeft--;
          return expo(0.07);
        }
        if (Math.random() < 0.15 * (1 - embers)) burstLeft = 2 + Math.floor(Math.random() * 4);
        return expo(0.4 + 1.0 * embers);
      },
    });
    return {
      set(level, e, t) {
        active = level;
        embers = e;
        ramp(out.gain, level * LEVEL.fire, t);
        ramp(rg.gain, 1 - 0.45 * e, t);
        ramp(bg.gain, 0.15 - 0.06 * e, t);
      },
    };
  }

  /* ---------------- The graph and the scheduler ---------------- */

  function build() {
    const buf = noiseBuffer();
    const master = gain(0);
    const soften = filter('lowpass', 9000, 0.7); // takes the digital edge off the noise
    const analyser = ctx.createAnalyser();
    analyser.fftSize = 1024;
    master.connect(soften);
    soften.connect(analyser);
    analyser.connect(ctx.destination);
    // The board's cues go in beside the master, so that fading the ambience out does not swallow a move that
    // was just made, and through the same softening.
    const cues = gain(0.9);
    cues.connect(soften);
    graph = {
      master,
      analyser,
      cues,
      buf,
      wind: windVoice(buf, master),
      birds: birdVoice(master),
      cuckoo: cuckooVoice(master),
      insects: insectVoice(buf, master),
      leaves: leafVoice(buf, master),
      creak: creakVoice(master),
      fire: fireVoice(buf, master),
    };
    events.forEach((ev) => { ev.next = ctx.currentTime + rand(0.5, 3); });
  }

  // Events are written up to LOOKAHEAD ahead of the clock, a few times a second. A voice that is off
  // screen answers with a short wait instead of an event, and is asked again.
  function tick() {
    if (!ctx || ctx.state !== 'running') return;
    const horizon = ctx.currentTime + LOOKAHEAD;
    events.forEach((ev) => {
      while (ev.next < horizon) ev.next += Math.max(0.01, ev.fire(ev.next));
    });
  }
  function startTimer() {
    if (!timer) timer = setInterval(tick, TICK);
  }
  function stopTimer() {
    clearInterval(timer);
    timer = 0;
  }

  /* ---------------- The board's cues ---------------- */

  // What the play page sounds when a piece is set down, one is taken, a check is given and a mate: a few
  // nodes each, written at the clock and gone within two seconds. A knock is a burst of the noise through a
  // bandpass, wood on wood; a thump a sine falling in pitch, the table under the piece; a bell a few partials
  // dying at their own rates, the higher the sooner.
  function knock(t, f, q, level, decay) {
    const src = ctx.createBufferSource();
    src.buffer = graph.buf;
    const band = filter('bandpass', f, q);
    const env = gain(0);
    env.gain.setValueAtTime(level, t);
    env.gain.exponentialRampToValueAtTime(0.001, t + decay);
    src.connect(band);
    band.connect(env);
    env.connect(graph.cues);
    src.start(t, Math.random());
    src.stop(t + decay + 0.05);
  }
  function thump(t, f, level, decay) {
    const osc = ctx.createOscillator();
    osc.frequency.setValueAtTime(f, t);
    osc.frequency.exponentialRampToValueAtTime(f * 0.5, t + decay);
    const env = gain(0);
    env.gain.setValueAtTime(level, t);
    env.gain.exponentialRampToValueAtTime(0.001, t + decay);
    osc.connect(env);
    env.connect(graph.cues);
    osc.start(t);
    osc.stop(t + decay + 0.05);
  }
  function bell(t, f, level, decay, partials) {
    partials.forEach(([ratio, share]) => {
      const osc = ctx.createOscillator();
      osc.frequency.value = f * ratio;
      const env = gain(0);
      env.gain.setValueAtTime(level * share, t);
      env.gain.exponentialRampToValueAtTime(0.0005, t + decay / (1 + ratio * 0.3));
      osc.connect(env);
      env.connect(graph.cues);
      osc.start(t);
      osc.stop(t + decay + 0.1);
    });
  }
  const CUES = {
    // A piece set down: a dry knock and the table's thump under it.
    move(t) { knock(t, 1900, 6, 0.5, 0.07); thump(t, 190, 0.35, 0.09); },
    // A piece taken: heavier, lower, and the taken piece's own click a moment after.
    capture(t) { knock(t, 1100, 4, 0.7, 0.1); thump(t, 120, 0.5, 0.14); knock(t + 0.045, 2400, 7, 0.35, 0.05); },
    // Check: one clear high bell.
    check(t) { bell(t, 880, 0.3, 0.5, [[1, 1], [2, 0.4], [3.01, 0.15]]); },
    // Mate: a low bell, a second lower one after it, and the table under them.
    mate(t) {
      bell(t, 330, 0.35, 1.8, [[1, 1], [1.5, 0.5], [2, 0.5], [2.76, 0.25], [4, 0.12]]);
      bell(t + 0.35, 220, 0.35, 2.2, [[1, 1], [2, 0.4], [3, 0.15]]);
      thump(t, 70, 0.4, 0.5);
    },
  };
  function cue(name) {
    if (!on || !ctx || !graph || ctx.state !== 'running' || !CUES[name]) return;
    CUES[name](ctx.currentTime + 0.01);
  }

  /* ---------------- On and off ---------------- */

  function fail(err) {
    if (!warned) {
      warned = true;
      console.warn('[holt] the sound could not start', err);
    }
    on = false;
    paint();
  }

  // Called from a gesture, or on a tab coming back: makes the context the first time, and lets it run.
  function start() {
    if (!ctx) {
      try {
        ctx = new Ctx();
        build();
      } catch (err) {
        fail(err);
        return;
      }
    }
    clearTimeout(offTimer);
    ctx.resume().then(() => {
      if (!on || document.hidden) return;
      graph.master.gain.setTargetAtTime(MASTER, ctx.currentTime, 0.2);
      mix();
      startTimer();
    }).catch(fail);
  }

  // Sound off: the master fades over about 0.6 s, then the context is suspended and costs nothing.
  function stop() {
    stopTimer();
    if (!ctx || !graph) return;
    graph.master.gain.setTargetAtTime(0, ctx.currentTime, 0.15);
    clearTimeout(offTimer);
    offTimer = setTimeout(() => { if (!on && ctx) ctx.suspend().catch(() => {}); }, 700);
  }

  // A remembered "on" waits for the first gesture anywhere on the page; one listener, gone once it fires.
  const GESTURES = ['pointerdown', 'keydown', 'click'];
  let armed = false;
  function onGesture() {
    disarm();
    if (on) start();
  }
  function arm() {
    if (armed) return;
    armed = true;
    GESTURES.forEach((n) => document.addEventListener(n, onGesture, true));
  }
  function disarm() {
    if (!armed) return;
    armed = false;
    GESTURES.forEach((n) => document.removeEventListener(n, onGesture, true));
  }

  function paint() {
    if (button) button.setAttribute('aria-pressed', on ? 'true' : 'false');
  }

  function setOn(next, gesture) {
    on = !!next;
    try { localStorage.setItem(KEY, on ? 'on' : 'off'); } catch (e) { /* storage may be unavailable */ }
    paint();
    if (on) {
      if (ctx || gesture) start(); else arm();
    } else {
      disarm();
      stop();
    }
  }

  if (button) button.addEventListener('click', () => setOn(!on, true));

  document.addEventListener('visibilitychange', () => {
    if (!ctx || !on) return;
    if (document.hidden) {
      stopTimer();
      ctx.suspend().catch(() => {});
    } else {
      start();
    }
  });

  let saved = null;
  try { saved = localStorage.getItem(KEY); } catch (e) { /* ignore */ }
  if (saved === 'on') {
    on = true;
    paint();
    arm();
  }

  const samples = new Float32Array(1024);
  window.HoltSound = {
    enabled: () => on,
    set: (v) => setOn(v, false),
    cue,
    level() {
      if (!graph || ctx.state !== 'running') return 0;
      graph.analyser.getFloatTimeDomainData(samples);
      let sum = 0;
      for (let i = 0; i < samples.length; i++) sum += samples[i] * samples[i];
      return Math.sqrt(sum / samples.length);
    },
  };
})();
