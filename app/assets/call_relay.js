/* Voice through the hangout (call.html): what the party call sends when two devices can't reach each other directly.
   Plain functions, no page: 16 kHz mono speech as IMA ADPCM (4 bits a sample, 8 KB a second), 60 ms a packet. Every
   packet starts with the coder's state, so one that is lost, late or left out (quiet) never garbles the next. */
var CallRelay = (function () {
  'use strict';
  var RATE = 16000, PACKET = 960; // 60 ms
  var STEP = [7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130,
    143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411,
    1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442,
    11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767];
  var MOVE = [-1, -1, -1, -1, 2, 4, 6, 8];

  function step(st, code) { // the decoder's step, shared by both sides so they never drift
    var s = STEP[st.i], d = s >> 3;
    if (code & 4) d += s;
    if (code & 2) d += s >> 1;
    if (code & 1) d += s >> 2;
    st.p += code & 8 ? -d : d;
    if (st.p > 32767) st.p = 32767; else if (st.p < -32768) st.p = -32768;
    st.i += MOVE[code & 7];
    if (st.i < 0) st.i = 0; else if (st.i > 88) st.i = 88;
  }

  /** Int16Array (an even count) -> Uint8Array: [state: sample low, sample high, index][two samples a byte]. st is kept by the caller. */
  function enc(pcm, st) {
    var n = pcm.length & ~1, out = new Uint8Array(3 + n / 2);
    out[0] = st.p & 255; out[1] = (st.p >> 8) & 255; out[2] = st.i;
    for (var k = 0; k < n; k++) {
      var diff = pcm[k] - st.p, s = STEP[st.i], code = 0;
      if (diff < 0) { code = 8; diff = -diff; }
      if (diff >= s) { code |= 4; diff -= s; }
      if (diff >= s >> 1) { code |= 2; diff -= s >> 1; }
      if (diff >= s >> 2) code |= 1;
      step(st, code);
      if (k & 1) out[3 + (k >> 1)] |= code << 4; else out[3 + (k >> 1)] = code;
    }
    return out;
  }

  /** Uint8Array from enc -> Int16Array. Empty when it is no packet of ours. */
  function dec(b) {
    if (!b || b.length < 4 || b[2] > 88) return new Int16Array(0);
    var p = b[0] | (b[1] << 8);
    var st = { p: p > 32767 ? p - 65536 : p, i: b[2] }, n = (b.length - 3) * 2, out = new Int16Array(n);
    for (var k = 0; k < n; k++) {
      var byte = b[3 + (k >> 1)];
      step(st, k & 1 ? byte >> 4 : byte & 15);
      out[k] = st.p;
    }
    return out;
  }

  function b64(u8) { var s = ''; for (var k = 0; k < u8.length; k++) s += String.fromCharCode(u8[k]); return btoa(s); }
  function unb64(t) {
    try { var s = atob(String(t)), u = new Uint8Array(s.length); for (var k = 0; k < s.length; k++) u[k] = s.charCodeAt(k); return u; }
    catch (e) { return new Uint8Array(0); }
  }

  /** The microphone's sound at its own rate -> 16 kHz, each output sample the average of the input under it. */
  function down(rateIn) {
    var ratio = rateIn / RATE, phase = 0, sum = 0, cnt = 0;
    return function (f32, each) {
      for (var k = 0; k < f32.length; k++) {
        sum += f32[k]; cnt++; phase += 1;
        if (phase >= ratio) {
          phase -= ratio;
          var v = Math.round(sum / cnt * 32767);
          each(v > 32767 ? 32767 : v < -32768 ? -32768 : v);
          sum = 0; cnt = 0;
        }
      }
    };
  }

  /** Is someone speaking? Open from the first packet louder than `floor`, and for `hold` packets after the last one. */
  function gate(floor, hold) {
    var left = 0;
    return function (pcm) {
      var peak = 0;
      for (var k = 0; k < pcm.length; k++) { var a = pcm[k] < 0 ? -pcm[k] : pcm[k]; if (a > peak) peak = a; }
      if (peak > floor) { left = hold; return true; }
      if (left > 0) { left--; return true; }
      return false;
    };
  }

  /**
   * When a packet stamped t (the sender's clock, ms) is played, on the receiver's clock (now, seconds). A new stretch of
   * speech (the first packet, or more than GAP after the newest) is anchored CUSHION ahead; the rest keep that anchor,
   * so packets that arrive out of order still play in order. One that would be late is dropped (-1); three late in a
   * row mean the path got slower, and the next is anchored afresh.
   */
  function clock() {
    var off = null, newest = 0, late = 0, CUSHION = 0.15, GAP = 400;
    return function (t, now) {
      if (off === null || t - newest > GAP || newest - t > 5000 || late >= 3) { off = now + CUSHION - t / 1000; late = 0; }
      if (t > newest || newest - t > 5000) newest = t;
      var at = off + t / 1000;
      if (at < now) { late++; return -1; }
      late = 0;
      return at;
    };
  }

  return { RATE: RATE, PACKET: PACKET, enc: enc, dec: dec, b64: b64, unb64: unb64, down: down, gate: gate, clock: clock };
})();
if (typeof module !== 'undefined') module.exports = CallRelay;
