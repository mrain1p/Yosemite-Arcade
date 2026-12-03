// Original low-poly 3D game worlds for the Yosemite Arcade trailer (made-up games, drawn from code).
// Each world: build(THREE, opts) -> { scene, update(t), camera(name, t, aspect, i) }.
import * as THREE from './node_modules/three/build/three.module.js';

// ---------- helpers ----------
const rand = (seed => () => (seed = (seed * 16807) % 2147483647) / 2147483647);
const mat = (c, o = {}) => new THREE.MeshStandardMaterial({ color: c, flatShading: true, roughness: .85, metalness: 0, ...o });
const add = (p, m, x = 0, y = 0, z = 0) => { m.position.set(x, y, z); p.add(m); m.castShadow = true; m.receiveShadow = true; return m; };

function sky(scene, top, bottom, fogC, fogNear = 80, fogFar = 420) {
  const g = new THREE.SphereGeometry(900, 32, 16);
  const m = new THREE.ShaderMaterial({ side: THREE.BackSide, depthWrite: false, fog: false,
    uniforms: { a: { value: new THREE.Color(top) }, b: { value: new THREE.Color(bottom) } },
    vertexShader: 'varying float h; void main(){ h = normalize(position).y; gl_Position = projectionMatrix*modelViewMatrix*vec4(position,1.); }',
    fragmentShader: 'uniform vec3 a; uniform vec3 b; varying float h; void main(){ gl_FragColor = vec4(mix(b, a, smoothstep(-.05, .5, h)), 1.); }' });
  scene.add(new THREE.Mesh(g, m));
  scene.fog = new THREE.Fog(fogC, fogNear, fogFar);
}

function lights(scene, sunC = 0xfff1d6, skyC = 0xbfe3ff, groundC = 0x4a6b3a, dir = [60, 120, 40], intensity = 2.6) {
  scene.add(new THREE.HemisphereLight(skyC, groundC, 1.1));
  const s = new THREE.DirectionalLight(sunC, intensity);
  s.position.set(...dir); s.castShadow = true;
  s.shadow.mapSize.set(2048, 2048);
  const c = s.shadow.camera; c.left = -160; c.right = 160; c.top = 160; c.bottom = -160; c.far = 500;
  s.shadow.bias = -0.0008;
  scene.add(s); scene.add(s.target);
  return s;
}

function cloud(r, x, y, z, s = 1) {
  const g = new THREE.Group();
  const m = mat(0xffffff, { roughness: 1 });
  for (let i = 0; i < 5; i++) { const b = new THREE.Mesh(new THREE.IcosahedronGeometry((3 + r() * 3) * s, 0), m); b.position.set((i - 2) * 3.4 * s, r() * 2 * s, r() * 2 * s); g.add(b); }
  g.position.set(x, y, z); return g;
}

function tree(r, kind = 'pine', c1 = 0x2f8f4e, c2 = 0x6b4226) {
  const g = new THREE.Group();
  add(g, new THREE.Mesh(new THREE.CylinderGeometry(.35, .5, 2.2, 6), mat(c2)), 0, 1.1, 0);
  if (kind === 'pine') {
    for (let i = 0; i < 3; i++) add(g, new THREE.Mesh(new THREE.ConeGeometry(2.4 - i * .55, 3, 7), mat(c1)), 0, 3 + i * 1.6, 0);
  } else {
    add(g, new THREE.Mesh(new THREE.IcosahedronGeometry(2.4, 0), mat(c1)), 0, 4, 0);
    add(g, new THREE.Mesh(new THREE.IcosahedronGeometry(1.6, 0), mat(c1)), 1.2, 5, .6);
  }
  const s = .8 + r() * .7; g.scale.set(s, s, s); g.rotation.y = r() * 6;
  return g;
}

// A little round-eared racer / mascot. col = body colour.
function critter(col, opts = {}) {
  const g = new THREE.Group();
  const fur = mat(col), light = mat(opts.belly || 0xf6ead2), dark = mat(0x2a1f1a);
  const head = add(g, new THREE.Mesh(new THREE.IcosahedronGeometry(1, 1), fur), 0, 0, 0);
  head.scale.set(1, .92, .95);
  add(g, new THREE.Mesh(new THREE.IcosahedronGeometry(.55, 1), light), 0, -.2, .62).scale.set(1, .7, .6);
  for (const s of [-1, 1]) {
    add(g, new THREE.Mesh(new THREE.ConeGeometry(.32, .55, 5), fur), s * .6, .85, 0).rotation.z = -s * .35;
    add(g, new THREE.Mesh(new THREE.SphereGeometry(.13, 8, 6), dark), s * .34, .12, .86);
    add(g, new THREE.Mesh(new THREE.SphereGeometry(.05, 6, 4), mat(0xffffff)), s * .31, .17, .97);
    // mask around the eyes (tanuki)
    if (opts.mask !== false) add(g, new THREE.Mesh(new THREE.SphereGeometry(.26, 8, 6), mat(opts.maskC || 0x4a3426)), s * .34, .1, .74).scale.set(1, .7, .4);
  }
  add(g, new THREE.Mesh(new THREE.SphereGeometry(.12, 8, 6), dark), 0, -.12, 1.02);
  if (opts.goggles) {
    add(g, new THREE.Mesh(new THREE.TorusGeometry(.95, .12, 6, 16), mat(opts.goggles)), 0, .45, 0).rotation.x = Math.PI / 2 - .3;
  }
  return g;
}

function kart(col, who) {
  const g = new THREE.Group();
  const body = mat(col, { roughness: .45, metalness: .15 }), black = mat(0x1d1d24), chrome = mat(0xd9dde6, { roughness: .3, metalness: .6 });
  add(g, new THREE.Mesh(new THREE.BoxGeometry(2.4, .55, 3.6), body), 0, .65, 0);
  add(g, new THREE.Mesh(new THREE.BoxGeometry(2.0, .5, 1.3), body), 0, 1.05, 1.05).rotation.x = -.25; // nose
  add(g, new THREE.Mesh(new THREE.BoxGeometry(1.5, .9, .3), black), 0, 1.35, -1.0); // seat back
  add(g, new THREE.Mesh(new THREE.BoxGeometry(2.8, .15, .6), body), 0, 1.6, -1.75); // spoiler
  for (const s of [-1, 1]) add(g, new THREE.Mesh(new THREE.BoxGeometry(.12, .5, .4), black), s * 1.1, 1.35, -1.75);
  add(g, new THREE.Mesh(new THREE.CylinderGeometry(.2, .28, .6, 8), chrome), .55, .95, -1.95).rotation.x = Math.PI / 2;
  add(g, new THREE.Mesh(new THREE.CylinderGeometry(.2, .28, .6, 8), chrome), -.55, .95, -1.95).rotation.x = Math.PI / 2;
  const wheels = [];
  for (const [x, z, r] of [[-1.35, 1.2, .5], [1.35, 1.2, .5], [-1.4, -1.25, .62], [1.4, -1.25, .62]]) {
    const w = add(g, new THREE.Mesh(new THREE.CylinderGeometry(r, r, .55, 12), black), x, r, z); w.rotation.z = Math.PI / 2; wheels.push(w);
    add(g, new THREE.Mesh(new THREE.CylinderGeometry(r * .5, r * .5, .58, 8), chrome), x, r, z).rotation.z = Math.PI / 2;
  }
  const driver = critter(who.c, { goggles: who.g, maskC: who.m });
  driver.position.set(0, 2.15, -.35); driver.scale.setScalar(.82); g.add(driver);
  add(g, new THREE.Mesh(new THREE.CylinderGeometry(.55, .7, .8, 8), mat(who.c)), 0, 1.35, -.35);
  // steering wheel
  add(g, new THREE.Mesh(new THREE.TorusGeometry(.32, .07, 6, 12), black), 0, 1.55, .55).rotation.x = -.9;
  g.userData = { wheels, driver };
  return g;
}

// ---------- world 1: kart racer ----------
export function racer(o = {}) {
  const P = Object.assign({ skyTop: 0x3d8bff, skyBot: 0xcfeaff, fog: 0xbfe0ff, grass: 0x5cbf4a, grass2: 0x4aa83c, road: 0x4b4a55, night: false, snow: false, seed: 3 }, o);
  const r = rand(P.seed);
  const scene = new THREE.Scene();
  sky(scene, P.skyTop, P.skyBot, P.fog, 90, 520);
  const sun = lights(scene, P.night ? 0x9fb6ff : 0xfff1d6, P.night ? 0x5a4c9a : 0xbfe3ff, P.night ? 0x1a1430 : 0x4a6b3a, [80, 140, 30], P.night ? 1.2 : 2.6);

  // track: a closed loop with hills
  const pts = [];
  for (let i = 0; i < 14; i++) {
    const a = i / 14 * Math.PI * 2;
    const rr = 150 + Math.sin(a * 3) * 38 + Math.cos(a * 2) * 22;
    pts.push(new THREE.Vector3(Math.cos(a) * rr, 6 + Math.sin(a * 2 + .7) * 7 + Math.cos(a * 5) * 2.5, Math.sin(a) * rr * .8));
  }
  const curve = new THREE.CatmullRomCurve3(pts, true, 'centripetal');
  const N = 900, W = 9;
  const frames = curve.computeFrenetFrames(N, true);
  const P0 = [], SIDE = [];
  for (let i = 0; i <= N; i++) {
    const p = curve.getPointAt(i / N), tan = curve.getTangentAt(i / N);
    const side = new THREE.Vector3(tan.z, 0, -tan.x).normalize();
    P0.push(p); SIDE.push(side);
  }
  function ribbon(off0, off1, colorFn, y = 0) {
    const pos = [], col = [], idx = [];
    for (let i = 0; i <= N; i++) {
      const p = P0[i], s = SIDE[i];
      const a = p.clone().addScaledVector(s, off0), b = p.clone().addScaledVector(s, off1);
      pos.push(a.x, a.y + y, a.z, b.x, b.y + y, b.z);
      const c = new THREE.Color(colorFn(i)); col.push(c.r, c.g, c.b, c.r, c.g, c.b);
      if (i < N) { const k = i * 2; idx.push(k, k + 1, k + 2, k + 1, k + 3, k + 2); }
    }
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
    g.setAttribute('color', new THREE.Float32BufferAttribute(col, 3));
    g.setIndex(idx); g.computeVertexNormals();
    const m = new THREE.Mesh(g, new THREE.MeshStandardMaterial({ vertexColors: true, roughness: .9, side: THREE.DoubleSide }));
    m.receiveShadow = true; scene.add(m); return m;
  }
  ribbon(-W, W, i => (Math.floor(i / 2) % 2 ? P.road : new THREE.Color(P.road).offsetHSL(0, 0, .02).getHex()), .05);
  ribbon(W, W + 1.6, i => (Math.floor(i / 4) % 2 ? 0xe8394d : 0xffffff), .12);
  ribbon(-W - 1.6, -W, i => (Math.floor(i / 4) % 2 ? 0xe8394d : 0xffffff), .12);
  ribbon(-.25, .25, i => (Math.floor(i / 6) % 2 ? 0xfff3a0 : P.road), .1);
  // shoulders down to the ground
  ribbon(W + 1.6, W + 6, () => P.snow ? 0xdfe9f5 : 0xc9a86a, -.4);
  ribbon(-W - 6, -W - 1.6, () => P.snow ? 0xdfe9f5 : 0xc9a86a, -.4);

  // ground: rolling hills, flat near the road
  const G = 140, S = 900;
  const gg = new THREE.PlaneGeometry(S, S, G, G); gg.rotateX(-Math.PI / 2);
  const gp = gg.attributes.position, gcol = [];
  const samp = P0.filter((_, i) => i % 6 === 0);
  for (let i = 0; i < gp.count; i++) {
    const x = gp.getX(i), z = gp.getZ(i);
    let d = 1e9, hy = 0;
    for (const q of samp) { const dd = (q.x - x) ** 2 + (q.z - z) ** 2; if (dd < d) { d = dd; hy = q.y; } }
    d = Math.sqrt(d);
    const hills = (Math.sin(x * .02) * Math.cos(z * .025) * 14 + Math.sin(x * .05 + z * .03) * 5 + 6);
    const k = THREE.MathUtils.smoothstep(d, 12, 60);
    const y = THREE.MathUtils.lerp(hy - 1.2, hills + (d > 300 ? (d - 300) * .35 : 0), k);
    gp.setY(i, y);
    const c = new THREE.Color(P.snow ? (y > 20 ? 0xffffff : 0xe6eef8) : (r() > .5 ? P.grass : P.grass2));
    if (!P.snow && y > 26) c.set(0x8a8f7a);
    gcol.push(c.r, c.g, c.b);
  }
  gg.setAttribute('color', new THREE.Float32BufferAttribute(gcol, 3)); gg.computeVertexNormals();
  const ground = new THREE.Mesh(gg, new THREE.MeshStandardMaterial({ vertexColors: true, flatShading: true, roughness: 1 }));
  ground.receiveShadow = true; scene.add(ground);
  const heightAt = (x, z) => { // rough lookup via raycast
    const rc = new THREE.Raycaster(new THREE.Vector3(x, 200, z), new THREE.Vector3(0, -1, 0)); const h = rc.intersectObject(ground)[0]; return h ? h.point.y : 0;
  };

  // scenery
  for (let i = 0; i < 260; i++) {
    const a = r() * Math.PI * 2, d = 40 + r() * 330;
    const x = Math.cos(a) * d * 1.2, z = Math.sin(a) * d;
    let near = 1e9; for (const q of samp) near = Math.min(near, Math.hypot(q.x - x, q.z - z));
    if (near < 22) continue;
    const t = tree(r, r() > .45 ? 'pine' : 'round', P.snow ? 0x2f6f5e : (r() > .5 ? 0x2f8f4e : 0x3aa35a));
    t.position.set(x, heightAt(x, z) - .2, z); scene.add(t);
  }
  for (let i = 0; i < 9; i++) {
    const a = i / 9 * Math.PI * 2 + .3, d = 520;
    const h = 120 + r() * 90;
    const m = new THREE.Mesh(new THREE.ConeGeometry(90 + r() * 40, h, 6), mat(P.night ? 0x2a2550 : 0x6f7fa8));
    m.position.set(Math.cos(a) * d, h / 2 - 10, Math.sin(a) * d); scene.add(m);
    const cap = new THREE.Mesh(new THREE.ConeGeometry(34, h * .32, 6), mat(0xffffff)); cap.position.set(m.position.x, h - 10 - h * .16 + 1, m.position.z); scene.add(cap);
  }
  if (!P.night) for (let i = 0; i < 14; i++) scene.add(cloud(r, (r() - .5) * 900, 90 + r() * 50, (r() - .5) * 900, 2 + r() * 1.5));
  if (P.night) {
    const sg = new THREE.BufferGeometry(), sp = [];
    for (let i = 0; i < 1500; i++) { const v = new THREE.Vector3(r() - .5, r() * .6 + .05, r() - .5).normalize().multiplyScalar(850); sp.push(v.x, v.y, v.z); }
    sg.setAttribute('position', new THREE.Float32BufferAttribute(sp, 3));
    scene.add(new THREE.Points(sg, new THREE.PointsMaterial({ color: 0xffffff, size: 1.6, fog: false })));
  }
  // start/finish arch + banners + boost pads + gems
  const arch = new THREE.Group();
  const p0 = P0[0], s0 = SIDE[0];
  for (const s of [-1, 1]) add(arch, new THREE.Mesh(new THREE.BoxGeometry(1.4, 12, 1.4), mat(0xffffff)), s * (W + 3), 6, 0);
  add(arch, new THREE.Mesh(new THREE.BoxGeometry(2 * W + 8, 2.6, 1.2), mat(0xff3d7f)), 0, 12, 0);
  arch.position.copy(p0); arch.lookAt(p0.clone().add(s0.clone().cross(new THREE.Vector3(0, 1, 0)))); arch.rotateY(Math.PI / 2); scene.add(arch);
  const pads = [], gems = [];
  for (const k of [120, 340, 560, 760]) {
    const p = P0[k], tan = curve.getTangentAt(k / N);
    const pad = new THREE.Mesh(new THREE.PlaneGeometry(5, 7), new THREE.MeshBasicMaterial({ color: 0xff9a1f }));
    pad.position.copy(p).add(new THREE.Vector3(0, .2, 0)).addScaledVector(SIDE[k], (k % 2 ? 3 : -3));
    pad.rotation.x = -Math.PI / 2; pad.rotation.z = Math.atan2(tan.x, tan.z) + Math.PI; scene.add(pad); pads.push(pad);
  }
  for (const k of [60, 250, 470, 680]) for (const o of [-5, 0, 5]) {
    const gm = new THREE.Mesh(new THREE.OctahedronGeometry(1.2, 0), new THREE.MeshStandardMaterial({ color: 0x7af0ff, emissive: 0x1fb6ff, emissiveIntensity: .8, roughness: .2, transparent: true, opacity: .9 }));
    gm.position.copy(P0[k]).add(new THREE.Vector3(0, 2.2, 0)).addScaledVector(SIDE[k], o); scene.add(gm); gems.push(gm);
  }
  // racers
  const WHO = [{ c: 0xc9783e, g: 0xff3d5a, m: 0x4a3426 }, { c: 0x8fa3b8, g: 0x2f9bff, m: 0x3a4250 }, { c: 0xe0b050, g: 0x3ddc84, m: 0x6a4a20 }, { c: 0xb05a8a, g: 0xffc42e, m: 0x4a2440 }];
  const KC = [0xff3d5a, 0x2f8bff, 0x3ddc84, 0xffb020];
  const karts = WHO.map((w, i) => { const k = kart(KC[i], w); scene.add(k); return k; });
  const lane = [-3.5, 3.5, -1, 4.5];
  const base = [0, -.012, -.025, -.04];
  function kartAt(i, t) {
    const u = ((base[i] + t * (0.052 + i * 0.0009) + Math.sin(t * .7 + i) * .004) % 1 + 1) % 1;
    const p = curve.getPointAt(u), tan = curve.getTangentAt(u);
    const side = new THREE.Vector3(tan.z, 0, -tan.x).normalize();
    const off = lane[i] + Math.sin(t * 1.3 + i * 2) * 2.2;
    return { p: p.clone().addScaledVector(side, off), tan, u, side };
  }
  function update(t) {
    karts.forEach((k, i) => {
      const a = kartAt(i, t), b = kartAt(i, t + .05);
      k.position.copy(a.p).add(new THREE.Vector3(0, .15 + Math.abs(Math.sin(t * 9 + i)) * .06, 0));
      k.lookAt(b.p.clone().add(new THREE.Vector3(0, .15, 0)));
      const turn = a.tan.clone().cross(b.tan).y;
      k.rotateZ(THREE.MathUtils.clamp(-turn * 40, -.25, .25));
      k.userData.wheels.forEach(w => (w.rotation.x = t * 30));
      k.userData.driver.rotation.y = THREE.MathUtils.clamp(turn * 60, -.4, .4);
      k.userData.driver.position.y = 2.15 + Math.sin(t * 10 + i) * .04;
    });
    gems.forEach((g, i) => { g.rotation.y = t * 2 + i; g.position.y += Math.sin(t * 3 + i) * .01; });
    pads.forEach((p, i) => (p.material.color.setHSL(.08, 1, .5 + .15 * Math.sin(t * 12 + i))));
    sun.target.position.copy(karts[0].position); sun.position.copy(karts[0].position).add(new THREE.Vector3(60, 120, 30));
  }
  function camera(name, t, aspect, i = 0) {
    const cam = new THREE.PerspectiveCamera(name === 'cover' ? 50 : 62, aspect, .5, 2000);
    const a = kartAt(i, t), ahead = kartAt(i, t + .08);
    const fwd = ahead.p.clone().sub(a.p).normalize();
    if (name === 'chase') {
      cam.position.copy(a.p).addScaledVector(fwd, -10.5).add(new THREE.Vector3(0, 4.6, 0));
      cam.lookAt(a.p.clone().addScaledVector(fwd, 6).add(new THREE.Vector3(0, 2, 0)));
    } else if (name === 'cover') {
      cam.position.copy(a.p).addScaledVector(fwd, 9).addScaledVector(a.side, 4).add(new THREE.Vector3(0, 2.2, 0));
      cam.lookAt(a.p.clone().add(new THREE.Vector3(0, 2.2, 0)).addScaledVector(fwd, -3));
    } else if (name === 'side') {
      cam.position.copy(a.p).addScaledVector(a.side, 14).addScaledVector(fwd, 3).add(new THREE.Vector3(0, 3, 0));
      cam.lookAt(a.p.clone().add(new THREE.Vector3(0, 1.5, 0)));
    } else { // wide
      cam.position.copy(a.p).addScaledVector(fwd, -40).addScaledVector(a.side, 30).add(new THREE.Vector3(0, 28, 0));
      cam.lookAt(a.p.clone().addScaledVector(fwd, 20));
    }
    return cam;
  }
  return { scene, update, camera, racers: 4 };
}

// ---------- world 2: floating-island platformer ----------
export function islands(o = {}) {
  const P = Object.assign({ skyTop: 0x5aa8ff, skyBot: 0xffe1f0, fog: 0xffd9ec, top: 0x6ad44f, rock: 0xb08a6a, hero: 0xff5a5f, seed: 7, lava: false, ice: false }, o);
  const r = rand(P.seed), scene = new THREE.Scene();
  sky(scene, P.skyTop, P.skyBot, P.fog, 60, 380);
  lights(scene, 0xfff1e0, 0xcfe6ff, 0x6a4a6a, [50, 100, 60], 2.4);
  const isl = [];
  const spots = [[0, 0, 0, 14], [26, 6, -10, 9], [48, 12, 6, 10], [70, 8, -18, 8], [-30, -4, -20, 11], [10, 18, -46, 12], [-20, 26, -70, 9], [40, 30, -80, 13]];
  for (const [x, y, z, s] of spots) {
    const g = new THREE.Group();
    add(g, new THREE.Mesh(new THREE.CylinderGeometry(s, s * .92, 2.4, 9), mat(P.top)), 0, 0, 0);
    add(g, new THREE.Mesh(new THREE.ConeGeometry(s * .92, s * 1.5, 9), mat(P.rock)), 0, -s * .75 - 1.2, 0).rotation.x = Math.PI;
    for (let k = 0; k < 3; k++) { const t = tree(r, 'round', P.ice ? 0x9fe3ff : (P.lava ? 0xff7a3a : 0x2faa5a)); t.position.set((r() - .5) * s, 1.2, (r() - .5) * s); t.scale.multiplyScalar(.7); g.add(t); }
    // flowers / crystals
    for (let k = 0; k < 6; k++) add(g, new THREE.Mesh(new THREE.OctahedronGeometry(.45, 0), mat(P.ice ? 0xc9f6ff : [0xffd34d, 0xff6fb5, 0x7af0ff][k % 3], { emissive: 0x222222 })), (r() - .5) * s * 1.5, 1.5, (r() - .5) * s * 1.5);
    g.position.set(x, y, z); scene.add(g); isl.push(g);
  }
  // waterfall
  const wf = new THREE.Mesh(new THREE.PlaneGeometry(4, 40), new THREE.MeshStandardMaterial({ color: P.lava ? 0xff7a1a : 0x7fd8ff, emissive: P.lava ? 0xff4a00 : 0x2266aa, emissiveIntensity: .5, transparent: true, opacity: .8 }));
  wf.position.set(-30 + 9, -24, -20 + 5); scene.add(wf);
  for (let i = 0; i < 16; i++) scene.add(cloud(r, (r() - .5) * 400, -40 + r() * 20, (r() - .5) * 400, 3));
  // stars to collect
  const star = new THREE.Shape(); for (let i = 0; i < 10; i++) { const a = i / 10 * Math.PI * 2 - Math.PI / 2, rr = i % 2 ? .45 : 1.1; i ? star.lineTo(Math.cos(a) * rr, Math.sin(a) * rr) : star.moveTo(Math.cos(a) * rr, Math.sin(a) * rr); }
  const sg = new THREE.ExtrudeGeometry(star, { depth: .35, bevelEnabled: true, bevelSize: .08, bevelThickness: .08, bevelSegments: 1 });
  const stars = [];
  for (let i = 0; i < 14; i++) { const s = new THREE.Mesh(sg, mat(0xffd84d, { emissive: 0xffa500, emissiveIntensity: .5, roughness: .3 })); const k = spots[i % spots.length]; s.position.set(k[0] + (r() - .5) * 8, k[1] + 4 + r() * 2, k[2] + (r() - .5) * 8); scene.add(s); stars.push(s); }
  // hero
  const hero = new THREE.Group();
  add(hero, new THREE.Mesh(new THREE.CapsuleGeometry(1, 1.2, 4, 8), mat(P.hero)), 0, 1.6, 0);
  const head = critter(0xf2c49b, { mask: false }); head.position.set(0, 3.6, 0); head.scale.setScalar(1.05); hero.add(head);
  add(hero, new THREE.Mesh(new THREE.ConeGeometry(1.2, .9, 8), mat(P.hero)), 0, 4.6, 0); // cap
  const cape = add(hero, new THREE.Mesh(new THREE.PlaneGeometry(2, 2.8), mat(0x3d6bff, { side: THREE.DoubleSide })), 0, 2, -1.05);
  for (const s of [-1, 1]) add(hero, new THREE.Mesh(new THREE.CapsuleGeometry(.35, .6, 3, 6), mat(0x3a2a7a)), s * .5, .5, 0);
  scene.add(hero);
  const path = [[0, 1.2, 0], [26, 7.2, -10], [48, 13.2, 6], [70, 9.2, -18]];
  const heroAt = t => {
    const L = path.length, u = (t * .35) % (L - 1), k = Math.floor(u), f = u - k;
    const a = path[k], b = path[k + 1];
    return new THREE.Vector3(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f + Math.sin(f * Math.PI) * 10, a[2] + (b[2] - a[2]) * f);
  };
  function update(t) {
    const p = heroAt(t), q = heroAt(t + .05);
    hero.position.copy(p); hero.lookAt(q.x, p.y, q.z); cape.rotation.x = .3 + Math.sin(t * 8) * .2;
    stars.forEach((s, i) => { s.rotation.y = t * 2 + i; });
    isl.forEach((g, i) => (g.position.y = spots[i][1] + Math.sin(t * .8 + i) * .4));
  }
  function camera(name, t, aspect) {
    const cam = new THREE.PerspectiveCamera(name === 'cover' ? 48 : 58, aspect, .5, 2000), p = heroAt(t);
    if (name === 'cover') { cam.position.set(p.x + 6, p.y + 4, p.z + 12); cam.lookAt(p.x, p.y + 4.5, p.z); }
    else if (name === 'wide') { cam.position.set(p.x - 40, p.y + 30, p.z + 55); cam.lookAt(p.x + 10, p.y, p.z - 10); }
    else { cam.position.set(p.x - 9, p.y + 6, p.z + 12); cam.lookAt(p.x + 4, p.y + 2.5, p.z - 2); }
    return cam;
  }
  return { scene, update, camera };
}

// ---------- world 3: kaiju arena brawler ----------
export function kaiju(o = {}) {
  const P = Object.assign({ night: true, a: 0x3ddc84, b: 0xb04aff, seed: 11 }, o);
  const r = rand(P.seed), scene = new THREE.Scene();
  sky(scene, P.night ? 0x120a2e : 0xff9a6a, P.night ? 0x5a2a6e : 0xffe0b0, P.night ? 0x2a1640 : 0xffc9a0, 40, 300);
  lights(scene, P.night ? 0xc0a8ff : 0xffd9b0, P.night ? 0x5a4cff : 0xffc0a0, 0x221133, [-60, 90, 40], P.night ? 1.6 : 2.4);
  const ground = new THREE.Mesh(new THREE.PlaneGeometry(600, 600), mat(0x2a2838)); ground.rotation.x = -Math.PI / 2; ground.receiveShadow = true; scene.add(ground);
  const neon = [0xff3d9a, 0x3dd6ff, 0xffd23d, 0x9a6bff];
  for (let x = -6; x <= 6; x++) for (let z = -6; z <= 6; z++) {
    if (Math.abs(x) < 2 && Math.abs(z) < 2) continue; if (z > -1 && Math.abs(x) < 4) continue;
    const h = 6 + r() * 30, b = add(scene, new THREE.Mesh(new THREE.BoxGeometry(8, h, 8), mat(new THREE.Color().setHSL(.7, .25, .18 + r() * .12).getHex())), x * 13, h / 2, z * 13);
    if (r() > .4) add(scene, new THREE.Mesh(new THREE.BoxGeometry(8.2, .6, 8.2), new THREE.MeshBasicMaterial({ color: neon[(x + z + 20) % 4] })), x * 13, h * (.4 + r() * .5), z * 13);
    for (let k = 0; k < 4; k++) add(scene, new THREE.Mesh(new THREE.PlaneGeometry(1, 1.2), new THREE.MeshBasicMaterial({ color: r() > .5 ? 0xffe9a0 : 0x8fd8ff })), x * 13 + (r() - .5) * 5, 2 + r() * (h - 4), z * 13 + 4.05);
    void b;
  }
  function monster(col, kind) {
    const g = new THREE.Group(), m = mat(col, { emissive: col, emissiveIntensity: .18 }), d = mat(new THREE.Color(col).multiplyScalar(.6).getHex(), { emissive: col, emissiveIntensity: .08 }), w = mat(0xffffff);
    if (kind === 'dino') {
      add(g, new THREE.Mesh(new THREE.CapsuleGeometry(3, 4, 4, 8), m), 0, 7, 0);
      add(g, new THREE.Mesh(new THREE.BoxGeometry(3.6, 3, 4.6), m), 0, 13, 1.4);
      add(g, new THREE.Mesh(new THREE.BoxGeometry(3.2, 1, 3), d), 0, 11.6, 2.4);
      for (const s of [-1, 1]) { add(g, new THREE.Mesh(new THREE.SphereGeometry(.5, 8, 6), w), s * 1.2, 14, 3.5); add(g, new THREE.Mesh(new THREE.CapsuleGeometry(1.2, 3, 3, 6), m), s * 2, 2.5, 0); add(g, new THREE.Mesh(new THREE.CapsuleGeometry(.8, 2.5, 3, 6), m), s * 3.3, 8.5, 1.6).rotation.x = -1; }
      for (let i = 0; i < 6; i++) add(g, new THREE.Mesh(new THREE.ConeGeometry(.8, 2.2, 4), d), 0, 6 + i * 1.6, -2.8 + i * .2);
      add(g, new THREE.Mesh(new THREE.ConeGeometry(1.8, 8, 6), m), 0, 3.5, -5).rotation.x = -1.9;
    } else {
      add(g, new THREE.Mesh(new THREE.BoxGeometry(6, 6, 4), m), 0, 8, 0);
      add(g, new THREE.Mesh(new THREE.BoxGeometry(3.4, 2.6, 3.2), d), 0, 12.5, 0);
      add(g, new THREE.Mesh(new THREE.BoxGeometry(2.8, .7, .3), new THREE.MeshBasicMaterial({ color: 0x7affff })), 0, 12.7, 1.65);
      add(g, new THREE.Mesh(new THREE.CylinderGeometry(.15, .15, 3, 6), d), 1, 15, 0);
      for (const s of [-1, 1]) { add(g, new THREE.Mesh(new THREE.BoxGeometry(2, 5, 2.4), d), s * 1.8, 2.5, 0); add(g, new THREE.Mesh(new THREE.BoxGeometry(1.8, 6, 1.8), m), s * 4.2, 8, .8); add(g, new THREE.Mesh(new THREE.BoxGeometry(2.4, 2.4, 2.4), d), s * 4.2, 4.6, 1.2); }
    }
    return g;
  }
  const A = monster(P.a, 'dino'), B = monster(P.b, 'robot'); scene.add(A); scene.add(B);
  const dust = [];
  for (let i = 0; i < 30; i++) { const d = new THREE.Mesh(new THREE.IcosahedronGeometry(.8 + r(), 0), mat(0x8a7f9a, { transparent: true, opacity: .7 })); scene.add(d); dust.push([d, r() * 6, r() * 6 - 3, r()]); }
  function update(t) {
    A.position.set(-7 + Math.sin(t * 2) * 1.5, 0, 0); A.rotation.y = Math.PI / 2 + Math.sin(t * 3) * .1;
    B.position.set(7 - Math.max(0, Math.sin(t * 2.2)) * 2, 0, 0); B.rotation.y = -Math.PI / 2;
    A.rotation.z = Math.sin(t * 4) * .05; B.rotation.z = Math.sin(t * 5 + 1) * .06;
    dust.forEach(([d, a, z, s]) => { const k = (t * .8 + s) % 1; d.position.set(a - 3, k * 6, z); d.scale.setScalar(1 + k * 2); d.material.opacity = .7 * (1 - k); });
  }
  function camera(name, t, aspect) {
    const cam = new THREE.PerspectiveCamera(name === 'cover' ? 45 : 55, aspect, .5, 2000);
    if (name === 'cover') { cam.position.set(0, 6, 44); cam.lookAt(0, 11, 0); }
    else if (name === 'wide') { cam.position.set(30 * Math.cos(t * .2), 26, 40 * Math.sin(t * .2) + 20); cam.lookAt(0, 6, 0); }
    else { cam.position.set(Math.sin(t * .3) * 10, 9, 32); cam.lookAt(0, 9, 0); }
    return cam;
  }
  return { scene, update, camera };
}

// ---------- world 4: party board ----------
export function party(o = {}) {
  const P = Object.assign({ seed: 5, skyTop: 0x4f9dff, skyBot: 0xfff0c0 }, o);
  const r = rand(P.seed), scene = new THREE.Scene();
  sky(scene, P.skyTop, P.skyBot, 0xffe9c0, 80, 420);
  lights(scene, 0xfff3dc, 0xcfe6ff, 0x6a8a4a, [40, 100, 50], 2.4);
  // mountain with a spiral path of tiles
  const mtn = new THREE.Mesh(new THREE.ConeGeometry(48, 46, 9, 4), mat(0x5fc45a)); mtn.position.y = 23; mtn.receiveShadow = true; scene.add(mtn);
  const cap = new THREE.Mesh(new THREE.ConeGeometry(14, 13, 9), mat(0xffffff)); cap.position.y = 40; scene.add(cap);
  const ground = new THREE.Mesh(new THREE.CircleGeometry(300, 24), mat(0x7ad65a)); ground.rotation.x = -Math.PI / 2; ground.receiveShadow = true; scene.add(ground);
  const tiles = [], TC = [0x3d8bff, 0xff4d6a, 0x3ddc84, 0xffc42e];
  for (let i = 0; i < 46; i++) {
    const a = i * .42, h = i * .78, rad = 48 * (1 - h / 46) + 1.6;
    const p = new THREE.Vector3(Math.cos(a) * rad, h + .4, Math.sin(a) * rad);
    const tl = add(scene, new THREE.Mesh(new THREE.CylinderGeometry(2.1, 2.3, .8, 10), mat(TC[i % 4], { roughness: .4 })), p.x, p.y, p.z);
    tiles.push(tl);
  }
  for (let i = 0; i < 40; i++) { const a = r() * 6.28, d = 60 + r() * 120; const t = tree(r, 'round', 0x2faa5a); t.position.set(Math.cos(a) * d, 0, Math.sin(a) * d); scene.add(t); }
  for (let i = 0; i < 10; i++) scene.add(cloud(r, (r() - .5) * 400, 70 + r() * 30, (r() - .5) * 400, 2.5));
  const players = [0xff5a5f, 0x3d8bff, 0x3ddc84, 0xffc42e].map((c, i) => { const g = critter(c, { mask: i % 2 === 0, maskC: 0x3a2a30 }); g.scale.setScalar(2.3); scene.add(g); return g; });
  // dice with pips (canvas texture)
  const cv = document.createElement('canvas'); cv.width = cv.height = 128; const x = cv.getContext('2d');
  const face = n => { x.fillStyle = '#fff'; x.fillRect(0, 0, 128, 128); x.fillStyle = '#e0245e'; const P2 = { 1: [[64, 64]], 2: [[34, 34], [94, 94]], 3: [[30, 30], [64, 64], [98, 98]], 4: [[34, 34], [94, 34], [34, 94], [94, 94]], 5: [[30, 30], [98, 30], [64, 64], [30, 98], [98, 98]], 6: [[34, 28], [94, 28], [34, 64], [94, 64], [34, 100], [94, 100]] }[n]; for (const [a, b] of P2) { x.beginPath(); x.arc(a, b, 11, 0, 7); x.fill(); } return new THREE.CanvasTexture(cv); };
  const mats = [1, 6, 2, 5, 3, 4].map(n => { const t = face(n); t.colorSpace = THREE.SRGBColorSpace; return new THREE.MeshStandardMaterial({ map: t, roughness: .4 }); });
  const dice = new THREE.Mesh(new THREE.BoxGeometry(5, 5, 5), mats); dice.castShadow = true; scene.add(dice);
  const balloons = [];
  for (let i = 0; i < 12; i++) { const b = new THREE.Mesh(new THREE.SphereGeometry(1.4, 12, 10), mat([0xff5a5f, 0x3d8bff, 0xffc42e, 0xb04aff][i % 4], { roughness: .3 })); b.position.set((r() - .5) * 90, 20 + r() * 30, (r() - .5) * 90); scene.add(b); balloons.push(b); }
  function update(t) {
    players.forEach((p, i) => { const k = 6 + i * 3 + Math.floor((t * .6 + i * .3) % 4); const tl = tiles[k], nx = tiles[k + 1]; const f = (t * .6 + i * .3) % 1; p.position.lerpVectors(tl.position, nx.position, Math.min(1, f * 1.4)); p.position.y += 2.6 + Math.sin(Math.min(1, f * 1.4) * Math.PI) * 2.5; p.lookAt(nx.position.x, p.position.y, nx.position.z); });
    const d = players[0].position; dice.position.set(d.x, d.y + 8 + Math.abs(Math.sin(t * 3)) * 2, d.z); dice.rotation.set(t * 3, t * 2.3, t * 1.7);
    balloons.forEach((b, i) => (b.position.y += Math.sin(t + i) * .02));
  }
  function camera(name, t, aspect) {
    const cam = new THREE.PerspectiveCamera(name === 'cover' ? 48 : 55, aspect, .5, 2000), p = players[0].position;
    if (name === 'cover') { cam.position.set(0, 26, 118); cam.lookAt(0, 24, 0); }
    else if (name === 'wide') { cam.position.set(Math.cos(t * .15) * 110, 55, Math.sin(t * .15) * 110); cam.lookAt(0, 18, 0); }
    else { const d = new THREE.Vector3(p.x, 0, p.z).normalize(); cam.position.set(p.x + d.x * 30, p.y + 16, p.z + d.z * 30); cam.lookAt(p.x, p.y + 3, p.z); }
    return cam;
  }
  return { scene, update, camera };
}

// ---------- world 5: space shooter ----------
export function space(o = {}) {
  const P = Object.assign({ seed: 13, ship: 0x3d8bff, planet: 0xff7a5a }, o);
  const r = rand(P.seed), scene = new THREE.Scene();
  scene.background = new THREE.Color(0x070414);
  scene.add(new THREE.HemisphereLight(0x8fb0ff, 0x200a30, 1));
  const sun = new THREE.DirectionalLight(0xfff0e0, 3); sun.position.set(-50, 30, 60); scene.add(sun);
  const sg = new THREE.BufferGeometry(), sp = [], sc = [];
  for (let i = 0; i < 4000; i++) { const v = new THREE.Vector3(r() - .5, r() - .5, r() - .5).normalize().multiplyScalar(300 + r() * 500); sp.push(v.x, v.y, v.z); const c = new THREE.Color().setHSL(.6 + r() * .2, .5, .7 + r() * .3); sc.push(c.r, c.g, c.b); }
  sg.setAttribute('position', new THREE.Float32BufferAttribute(sp, 3)); sg.setAttribute('color', new THREE.Float32BufferAttribute(sc, 3));
  scene.add(new THREE.Points(sg, new THREE.PointsMaterial({ size: 1.8, vertexColors: true })));
  const planet = new THREE.Mesh(new THREE.IcosahedronGeometry(90, 3), mat(P.planet)); planet.position.set(120, -40, -320); scene.add(planet);
  const ring = new THREE.Mesh(new THREE.TorusGeometry(140, 6, 4, 48), mat(0xffd9a0)); ring.position.copy(planet.position); ring.rotation.x = 1.2; ring.rotation.y = .3; scene.add(ring);
  // nebula
  for (let i = 0; i < 8; i++) { const n = new THREE.Mesh(new THREE.SphereGeometry(60 + r() * 60, 12, 8), new THREE.MeshBasicMaterial({ color: [0x6a2aff, 0xff2a8a, 0x2a8aff][i % 3], transparent: true, opacity: .035, depthWrite: false })); n.position.set((r() - .5) * 600, (r() - .5) * 300, -400 - r() * 200); scene.add(n); }
  function ship(c) {
    const g = new THREE.Group(), m = mat(c, { roughness: .35, metalness: .3 }), w = mat(0xe8ecf5, { roughness: .3, metalness: .3 });
    add(g, new THREE.Mesh(new THREE.ConeGeometry(1.4, 7, 6), w), 0, 0, 0).rotation.x = Math.PI / 2;
    add(g, new THREE.Mesh(new THREE.SphereGeometry(.9, 10, 8), new THREE.MeshStandardMaterial({ color: 0x7af0ff, emissive: 0x2288ff, emissiveIntensity: .6, roughness: .1 })), 0, .7, .6).scale.set(1, .7, 1.6);
    for (const s of [-1, 1]) { const wg = add(g, new THREE.Mesh(new THREE.BoxGeometry(5, .25, 2.6), m), s * 2.6, -.2, -1.4); wg.rotation.z = s * .15; add(g, new THREE.Mesh(new THREE.BoxGeometry(.3, 1.6, 1.6), m), s * 4.9, .4, -1.8); }
    add(g, new THREE.Mesh(new THREE.ConeGeometry(.8, 2, 8), new THREE.MeshBasicMaterial({ color: 0xffa03a })), 0, 0, -4.4).rotation.x = -Math.PI / 2;
    const o = new THREE.Group(); g.rotation.y = Math.PI; o.add(g); return o;
  }
  const hero = ship(P.ship); scene.add(hero);
  const wing = [ship(0xff4d6a), ship(0x3ddc84)]; wing.forEach(s => scene.add(s));
  const rocks = []; for (let i = 0; i < 40; i++) { const a = new THREE.Mesh(new THREE.DodecahedronGeometry(1.5 + r() * 4, 0), mat(0x8a7a8a)); a.position.set((r() - .5) * 120, (r() - .5) * 60, -r() * 400); scene.add(a); rocks.push(a); }
  const lasers = []; for (let i = 0; i < 6; i++) { const l = new THREE.Mesh(new THREE.CylinderGeometry(.15, .15, 6, 6), new THREE.MeshBasicMaterial({ color: 0x7affc8 })); l.rotation.x = Math.PI / 2; scene.add(l); lasers.push(l); }
  function update(t) {
    hero.position.set(Math.sin(t * .9) * 6, Math.sin(t * 1.3) * 3, 0); hero.rotation.z = -Math.cos(t * .9) * .5;
    wing[0].position.set(hero.position.x - 14, hero.position.y + 3, -14); wing[1].position.set(hero.position.x + 14, hero.position.y - 1, -18);
    wing.forEach((w, i) => (w.rotation.z = Math.sin(t + i) * .3));
    rocks.forEach((a, i) => { a.position.z = ((a.position.z + 400 + t * 0) % 400) - 400; a.position.z = -((i * 37 + t * 60) % 400); a.rotation.set(t * .3 + i, t * .2, 0); });
    lasers.forEach((l, i) => { const k = (t * 2 + i / 6) % 1; l.position.set(hero.position.x + (i % 2 ? 2.6 : -2.6), hero.position.y - .2, -k * 140 - 4); });
    planet.rotation.y = t * .05;
  }
  function camera(name, t, aspect) {
    const cam = new THREE.PerspectiveCamera(name === 'cover' ? 45 : 60, aspect, .5, 3000), p = hero.position;
    if (name === 'cover') { cam.position.set(p.x - 9, p.y + 4, p.z + 19); cam.lookAt(p.x + 6, p.y, p.z - 40); }
    else if (name === 'wide') { cam.position.set(p.x + 30, p.y + 14, p.z + 30); cam.lookAt(p.x, p.y, p.z - 20); }
    else { cam.position.set(p.x * .6, p.y + 4, p.z + 16); cam.lookAt(p.x * .6, p.y + 1, p.z - 30); }
    return cam;
  }
  return { scene, update, camera };
}

// ---------- world 6: snowboarding ----------
export function snow(o = {}) {
  const P = Object.assign({ seed: 17, rider: 0xff4d6a, dusk: false }, o);
  const r = rand(P.seed), scene = new THREE.Scene();
  sky(scene, P.dusk ? 0x3a2a7a : 0x3d8bff, P.dusk ? 0xffa07a : 0xe6f4ff, P.dusk ? 0xffc0a0 : 0xe6f4ff, 60, 420);
  lights(scene, P.dusk ? 0xffc09a : 0xffffff, 0xcfe6ff, 0xaab8d0, [40, 90, -60], 2.2);
  const G = 90, S = 700, gg = new THREE.PlaneGeometry(S, S, G, G); gg.rotateX(-Math.PI / 2);
  const gp = gg.attributes.position;
  for (let i = 0; i < gp.count; i++) { const x = gp.getX(i), z = gp.getZ(i); gp.setY(i, -z * .45 + Math.sin(x * .04) * 6 + Math.cos(z * .05 + x * .02) * 4 + (Math.abs(x) > 40 ? (Math.abs(x) - 40) * .3 : 0)); }
  gg.computeVertexNormals();
  const ground = new THREE.Mesh(gg, mat(0xf4f8ff, { roughness: 1 })); ground.receiveShadow = true; scene.add(ground);
  const hAt = (x, z) => -z * .45 + Math.sin(x * .04) * 6 + Math.cos(z * .05 + x * .02) * 4 + (Math.abs(x) > 40 ? (Math.abs(x) - 40) * .3 : 0);
  for (let i = 0; i < 260; i++) { const x = (r() - .5) * 400, z = (r() - .5) * 600; if (Math.abs(x) < 26) continue; const t = tree(r, 'pine', 0x2f6f5e); t.position.set(x, hAt(x, z) - .3, z); scene.add(t); }
  const flags = []; for (let i = 0; i < 16; i++) { const z = 200 - i * 26, x = (i % 2 ? 12 : -12); const f = new THREE.Group(); add(f, new THREE.Mesh(new THREE.CylinderGeometry(.12, .12, 4, 5), mat(0x333333)), 0, 2, 0); add(f, new THREE.Mesh(new THREE.PlaneGeometry(1.8, 1.2), mat(i % 2 ? 0xff3d5a : 0x2f8bff, { side: THREE.DoubleSide })), .9, 3.3, 0); f.position.set(x, hAt(x, z), z); scene.add(f); flags.push(f); }
  const rider = new THREE.Group();
  add(rider, new THREE.Mesh(new THREE.BoxGeometry(1.2, .2, 5), mat(0x2a2a3a)), 0, .1, 0);
  add(rider, new THREE.Mesh(new THREE.CapsuleGeometry(.7, 1.6, 3, 8), mat(P.rider)), 0, 2.2, 0).rotation.z = .3;
  const hd = critter(0xe8e0d0, { mask: false, goggles: 0xffc42e }); hd.position.set(.5, 4, 0); hd.scale.setScalar(.75); rider.add(hd);
  for (const s of [-1, 1]) add(rider, new THREE.Mesh(new THREE.CapsuleGeometry(.3, 1.2, 3, 6), mat(0x2a2a5a)), 0, 1, s * .8);
  scene.add(rider);
  const spray = []; for (let i = 0; i < 24; i++) { const s = new THREE.Mesh(new THREE.IcosahedronGeometry(.4, 0), mat(0xffffff, { transparent: true, opacity: .9 })); scene.add(s); spray.push(s); }
  const at = t => { const z = 200 - (t * 26) % 380, x = Math.sin(t * 1.2) * 11; return new THREE.Vector3(x, hAt(x, z) + .2, z); };
  function update(t) {
    const p = at(t), q = at(t + .05); rider.position.copy(p); rider.lookAt(q); rider.rotateY(Math.PI / 2 * 0); rider.rotation.z = Math.cos(t * 1.2) * .35;
    spray.forEach((s, i) => { const k = ((t * 3 + i / 24) % 1); s.position.set(p.x + Math.cos(i) * k * 3, p.y + k * 2.5 * Math.sin(k * 3), p.z + k * 6); s.material.opacity = 1 - k; s.scale.setScalar(1 + k * 2); });
  }
  function camera(name, t, aspect) {
    const cam = new THREE.PerspectiveCamera(name === 'cover' ? 50 : 60, aspect, .5, 2000), p = at(t);
    if (name === 'cover') { cam.position.set(p.x + 7, p.y + 2.5, p.z - 9); cam.lookAt(p.x, p.y + 2.5, p.z); }
    else if (name === 'wide') { cam.position.set(p.x + 30, p.y + 20, p.z - 40); cam.lookAt(p.x, p.y, p.z + 10); }
    else { cam.position.set(p.x * .7, p.y + 6, p.z + 14); cam.lookAt(p.x, p.y + 1, p.z - 12); }
    return cam;
  }
  return { scene, update, camera };
}
