/*
 * Sentry's orb — the same particle sphere and shape morph the app uses on its voice screen
 * (sentry/src/main/assets/orb/orb.html), reduced to what the site needs: one orb, six moods,
 * a pointer that pulls it and a ripple on tap.
 *
 * No audio, no microphone, no network. Only three.js and a shader.
 */
(function () {
  "use strict";

  var COUNT = 2800;
  var FOV = 45;

  /* Moods: the six lines of the intro each lean on a different one. */
  var MOODS = {
    idle:      { scale: 1.00, speed: 0.28, bright: 1.00, ring: 0.15, morph: 0.00, wob: 0.05, glow: 0.45, pull: 0.10 },
    wave:      { scale: 1.03, speed: 0.55, bright: 1.05, ring: 0.35, morph: 0.18, wob: 0.22, glow: 0.60, pull: 0.16 },
    bright:    { scale: 1.03, speed: 0.45, bright: 1.35, ring: 0.30, morph: 0.06, wob: 0.10, glow: 1.00, pull: 0.13 },
    plain:     { scale: 1.00, speed: 0.32, bright: 1.05, ring: 0.18, morph: 0.02, wob: 0.06, glow: 0.50, pull: 0.11 },
    steady:    { scale: 1.02, speed: 0.60, bright: 1.10, ring: 0.24, morph: 0.34, wob: 0.08, glow: 0.70, pull: 0.15 },
    alive:     { scale: 1.04, speed: 0.85, bright: 1.16, ring: 0.55, morph: 0.12, wob: 0.18, glow: 0.85, pull: 0.18 },
    breathing: { scale: 1.01, speed: 0.22, bright: 1.02, ring: 0.20, morph: 0.00, wob: 0.05, glow: 0.55, pull: 0.09 }
  };

  var UNI =
    "uniform float uTime,uAmp,uCyan,uPurple,uBright,uPx,uCamZ,uMix,uWob;" +
    "uniform vec3 DEEP,BLUE,CYAN,PURP;uniform vec2 uPointer;uniform float uRipple;";

  var PART_V = UNI +
    "attribute float aRnd;attribute vec3 aTo;varying vec3 vC;varying float vA;" +
    "void main(){" +
    " vec3 basePos=mix(position,aTo,uMix);" +
    " float base=max(length(basePos),0.001);vec3 d=basePos/base;float t=uTime;" +
    " float n=sin(d.x*3.+t*.8+aRnd*6.)*sin(d.y*3.-t*.6)*sin(d.z*3.+t*.5);" +
    " float r=base*(1.+uRipple*.22*sin(base*9.-t*14.)+n*(.04+uWob*.10)+uAmp*.10*aRnd+.015*sin(t*2.+aRnd*20.));" +
    " vec4 mv=modelViewMatrix*vec4(d*r,1.);" +
    " float depth=smoothstep(-1.,1.,mv.z+uCamZ);" +
    " vA=mix(.65,1.,depth);" +
    " vec3 c=mix(BLUE,CYAN,smoothstep(-.5,.9,d.y+n)*uCyan);" +
    " c=mix(c,PURP,smoothstep(.1,.9,d.x*.6-d.y*.3+aRnd*.4)*uPurple);" +
    " c=mix(DEEP,c,.5+.5*aRnd);" +
    " vC=c*uBright*mix(.8,1.,depth);" +
    " gl_PointSize=max((.012+aRnd*.020)*(1.+uAmp*.5)*uPx/(-mv.z)*mix(.85,1.2,depth),1.8);" +
    " gl_Position=projectionMatrix*mv;" +
    "}";

  var DOT_F =
    "precision mediump float;varying vec3 vC;varying float vA;" +
    "void main(){float d=length(gl_PointCoord-.5);gl_FragColor=vec4(vC,smoothstep(.5,.05,d)*vA);}";

  /* A flat shape, drawn once on a hidden canvas and sampled into points. */
  function shape(draw) {
    var c = document.createElement("canvas"); c.width = c.height = 100;
    var x = c.getContext("2d"); x.fillStyle = "#fff"; x.beginPath(); draw(x); x.fill();
    var d = x.getImageData(0, 0, 100, 100).data, on = [], out = new Float32Array(COUNT * 3);
    for (var p = 0; p < 10000; p++) if (d[p * 4 + 3] > 128) on.push(p);
    for (var i = 0; i < COUNT; i++) {
      var q = on[Math.random() * on.length | 0];
      out[i * 3] = (q % 100 + Math.random() - 50) / 42;
      out[i * 3 + 1] = (50 - (q / 100 | 0) - Math.random()) / 42;
      out[i * 3 + 2] = (Math.random() - 0.5) * 0.18;
    }
    return out;
  }
  function path(x, pts) { x.moveTo(pts[0], pts[1]); for (var i = 2; i < pts.length; i += 2) x.lineTo(pts[i], pts[i + 1]); x.closePath(); }
  var SHAPES = {
    bright: function (x) { x.font = "800 104px sans-serif"; x.textAlign = "center"; x.fillText("A", 50, 88); },
    plain: function (x) { x.moveTo(50, 88); x.bezierCurveTo(-18, 46, 18, -4, 50, 30); x.bezierCurveTo(82, -4, 118, 46, 50, 88); },
    steady: function (x) { x.moveTo(50, 6); x.lineTo(88, 20); x.quadraticCurveTo(86, 74, 50, 95); x.quadraticCurveTo(14, 74, 12, 20); x.closePath(); },
    alive: function (x) { path(x, [58,2, 20,56, 45,56, 38,98, 82,40, 55,40, 70,2]); },
    breathing: function (x) { path(x, [50,8, 94,46, 82,46, 82,90, 60,90, 60,64, 40,64, 40,90, 18,90, 18,46, 6,46]); }
  };
  var TINT = { idle: "#7a5cff", wave: "#3fd0ff", bright: "#ffb454", plain: "#ff5c9a", steady: "#3ee6a8", alive: "#ffe45c", breathing: "#8f7bff" };

  function mount(canvas, options) {
    options = options || {};
    var reduced = !!options.reducedMotion;
    var renderer = new THREE.WebGLRenderer({ canvas: canvas, antialias: false, alpha: true, powerPreference: "high-performance" });
    renderer.setClearColor(0x000000, 0);
    var scene = new THREE.Scene();
    var camera = new THREE.PerspectiveCamera(FOV, 1, 0.1, 50);
    camera.position.set(0, 0, 6);

    /* The app's dark palette, not the light one the HTML demo starts in. */
    var U = {
      uTime: { value: 0 }, uAmp: { value: 0 }, uCyan: { value: 0.55 }, uPurple: { value: 0.85 },
      uBright: { value: 1 }, uPx: { value: 300 }, uCamZ: { value: 6 }, uMix: { value: 0 },
      uWob: { value: 0.05 }, uPointer: { value: new THREE.Vector2(0, 0) }, uRipple: { value: 0 },
      DEEP: { value: new THREE.Color(0.08, 0.06, 0.22) },
      BLUE: { value: new THREE.Color(0.28, 0.30, 0.95) },
      CYAN: { value: new THREE.Color(0.45, 0.85, 1.0) },
      PURP: { value: new THREE.Color(0.72, 0.45, 1.0) }
    };

    function buildParticles() {
      var pos = new Float32Array(COUNT * 3), tri = new Float32Array(COUNT * 3), rnd = new Float32Array(COUNT);
      for (var i = 0; i < COUNT; i++) {
        var y = 1 - 2 * (i + 0.5) / COUNT, rad = Math.sqrt(1 - y * y), th = i * 2.39996;
        pos[i * 3] = Math.cos(th) * rad; pos[i * 3 + 1] = y; pos[i * 3 + 2] = Math.sin(th) * rad;
        rnd[i] = Math.random();
      }
      sphere = pos.slice();
      tri.set(sphere);
      /* starts as scattered dust, which gathers into the orb */
      for (var j = 0; j < pos.length; j++) pos[j] *= 2 + Math.random() * 3;
      var g = new THREE.BufferGeometry();
      g.setAttribute("position", new THREE.BufferAttribute(pos, 3));
      g.setAttribute("aTo", new THREE.BufferAttribute(tri, 3));
      g.setAttribute("aRnd", new THREE.BufferAttribute(rnd, 1));
      var p = new THREE.Points(g, new THREE.ShaderMaterial({
        vertexShader: PART_V, fragmentShader: DOT_F, uniforms: U, transparent: true, depthWrite: false
      }));
      p.frustumCulled = false;
      return p;
    }

    var sphere, mix = 0, loud = 0, said = 0;
    var tint = new THREE.Color(TINT.idle);
    var orb = new THREE.Group();
    var points = buildParticles();
    orb.add(points);
    scene.add(orb);

    var cur = {}, tgt = {};
    Object.keys(MOODS.idle).forEach(function (k) { cur[k] = MOODS.idle[k]; tgt[k] = MOODS.idle[k]; });

    var pointer = { x: 0, y: 0, tx: 0, ty: 0 };
    var ripple = 0, rippleAt = 0, amp = 0, ampAt = 0, time = 0, running = true, visible = true;

    function resize() {
      var w = canvas.clientWidth || 1, h = canvas.clientHeight || 1;
      var dpr = Math.min(window.devicePixelRatio || 1, 2);
      renderer.setPixelRatio(dpr);
      renderer.setSize(w, h, false);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      U.uPx.value = h * 0.55;
    }

    function frame(now) {
      if (!running) return;
      requestAnimationFrame(frame);
      var dt = Math.min((now - (frame.last || now)) / 1000, 0.05);
      frame.last = now;
      if (!visible || reduced) { renderer.render(scene, camera); return; }

      time += dt * (0.6 + cur.speed);
      U.uTime.value = time;

      /* everything eases, so a mood change is a drift rather than a cut */
      Object.keys(cur).forEach(function (k) {
        cur[k] += (tgt[k] - cur[k]) * Math.min(1, dt * 2.2);
      });

      var breathe = 1 + Math.sin(time * 0.9) * 0.014;
      orb.scale.setScalar(cur.scale * breathe);
      U.uBright.value = cur.bright;
      U.uWob.value = cur.wob;
      mix = Math.min(1, mix + dt * 0.9);
      U.uMix.value = mix * mix * (3 - 2 * mix);
      U.BLUE.value.lerp(tint, Math.min(1, dt * 3));
      U.uCyan.value = 0.35 + cur.glow * 0.35;
      U.uPurple.value = 0.45 + cur.glow * 0.45;

      pointer.x += (pointer.tx - pointer.x) * Math.min(1, dt * 4);
      pointer.y += (pointer.ty - pointer.y) * Math.min(1, dt * 4);
      orb.rotation.y += (pointer.x * 0.6 - orb.rotation.y) * Math.min(1, dt * 2);
      orb.rotation.x += (-pointer.y * 0.4 - orb.rotation.x) * Math.min(1, dt * 2);
      U.uPointer.value.set(pointer.x, -pointer.y);

      /* a tap: a short pulse of the particles plus a ring that fades away */
      var since = (now - rippleAt) / 1000;
      ripple = since < 0.9 ? Math.max(0, 1 - since / 0.9) : 0;
      U.uRipple.value = ripple;
      amp = (now - ampAt) / 1000 < 0.6 ? Math.max(0, 0.55 * (1 - (now - ampAt) / 600)) : 0;
      said += (loud - said) * Math.min(1, dt * 18);
      amp += said * 1.3;
      orb.scale.multiplyScalar(1 + said * 0.09);
      U.uAmp.value = amp;

      renderer.render(scene, camera);
    }

    window.addEventListener("resize", resize, { passive: true });
    document.addEventListener("visibilitychange", function () { visible = !document.hidden; });
    resize();

    return {
      level: function (v) { loud = v; },
      mood: function (name) {
        var m = MOODS[name] || MOODS.idle;
        Object.keys(tgt).forEach(function (k) { if (m[k] !== undefined) tgt[k] = m[k]; });
        var a = points.geometry.attributes, from = a.position.array, to = a.aTo.array, e = U.uMix.value;
        for (var i = 0; i < from.length; i++) from[i] += (to[i] - from[i]) * e;
        to.set(SHAPES[name] ? shape(SHAPES[name]) : sphere);
        a.position.needsUpdate = a.aTo.needsUpdate = true;
        mix = 0; U.uMix.value = 0;
        tint.set(TINT[name] || TINT.idle);
        document.body.style.setProperty("--tint", TINT[name] || TINT.idle);
        if (reduced) { U.uMix.value = 1; U.BLUE.value.copy(tint); renderer.render(scene, camera); }
      },
      look: function (nx, ny) { pointer.tx = Math.max(-1, Math.min(1, nx)); pointer.ty = Math.max(-1, Math.min(1, ny)); },
      ripple: function () { rippleAt = performance.now(); ampAt = performance.now(); },
      start: function () {
        if (reduced) { renderer.render(scene, camera); return; }
        requestAnimationFrame(frame);
      }
    };
  }

  window.SentryOrb = { mount: mount };
})();
