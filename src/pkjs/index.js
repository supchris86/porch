// Porch, phone side: your parcels and your 17TRACK key live here (in the Pebble app's storage on your phone), and
// 17TRACK is asked about them. The watch gets one message per parcel, then each parcel's history when it's opened.
//
// 17TRACK: a number is registered once (that uses one unit of your 17TRACK quota), then its latest is read with
// gettrackinfo (free). Results are kept for 5 minutes so opening Porch again is instant; a long press on the watch's
// Select button asks again straight away.

var settingsPage = require('./settings-page');

var API = 'https://api.17track.net/track/v2.4/';
// Sync with Post: your packages from Post (Mailflare's Package Tracking), signed in with your Post email and password (Porch keeps a device key).
var POST_BASE = 'https://mail.williamsfyi.com';
var POST_STATUS = { ordered: 1, in_transit: 2, out_for_delivery: 4, delivered: 5, exception: 7 };
var CACHE_MS = 5 * 60 * 1000;
var MAX_PARCELS = 12;
var MAX_EVENTS = 16;

// Status codes shared with the watch (main.c).
var ST = { NotFound: 0, InfoReceived: 1, InTransit: 2, AvailableForPickup: 3, OutForDelivery: 4, Delivered: 5, DeliveryFailure: 6, Exception: 7, Expired: 8 };
var ST_TEXT = ['Waiting for the carrier', 'Label made', 'On its way', 'Ready for pickup', 'Out for delivery', 'Delivered', 'Delivery attempt failed', 'Problem', 'Tracking expired'];

function load(key, fallback) {
  try { var v = localStorage.getItem(key); return v ? JSON.parse(v) : fallback; } catch (e) { return fallback; }
}
function store(key, value) { try { localStorage.setItem(key, JSON.stringify(value)); } catch (e) { /* full */ } }

function settings() { return load('porch_settings', { key: '', parcels: [] }); }
function post() { return load('porch_post', null); }   // { token, email } once signed in with Post

// ----- talking to the watch: one message at a time -----

var queue = [];
var sending = false;
function send(msg) { queue.push(msg); pump(); }
function pump() {
  if (sending || !queue.length) return;
  sending = true;
  var msg = queue.shift(), tries = 0;
  (function attempt() {
    Pebble.sendAppMessage(msg, function () { sending = false; pump(); }, function () {
      if (++tries < 3) setTimeout(attempt, 300); else { sending = false; pump(); }
    });
  })();
}

// ----- 17TRACK -----

function api(op, items, done) {
  var xhr = new XMLHttpRequest();
  xhr.open('POST', API + op, true);
  xhr.setRequestHeader('Content-Type', 'application/json');
  xhr.setRequestHeader('17token', settings().key);
  xhr.timeout = 20000;
  xhr.onload = function () {
    var out = null;
    try { out = JSON.parse(xhr.responseText); } catch (e) { /* not JSON */ }
    if (xhr.status === 401 || xhr.status === 403 || (out && out.code === -18010002)) return done('Check your 17TRACK key');
    if (xhr.status !== 200 || !out || out.code !== 0) return done('17TRACK said no (' + (out && out.code !== undefined ? out.code : xhr.status) + ')');
    done(null, out.data || {});
  };
  xhr.onerror = xhr.ontimeout = function () { done('No connection'); };
  xhr.send(JSON.stringify(items));
}

/** Registers the numbers not registered yet (once each), in batches of 40. */
function registerNew(numbers, done) {
  var registered = load('porch_registered', {});
  var fresh = numbers.filter(function (n) { return !registered[n]; });
  if (!fresh.length) return done(null);
  var batch = fresh.slice(0, 40);
  api('register', batch.map(function (n) { return { number: n, auto_detection: true, lang: 'en' }; }), function (err, data) {
    if (err) return done(err);
    (data.accepted || []).forEach(function (a) { registered[a.number] = 1; });
    // Already registered on this 17TRACK account counts as registered; a number it can't read is left alone.
    (data.rejected || []).forEach(function (r) { registered[r.number] = /already/i.test((r.error && r.error.message) || '') ? 1 : -1; });
    store('porch_registered', registered);
    if (fresh.length > 40) registerNew(numbers, done); else done(null);
  });
}

function pad(n) { return (n < 10 ? '0' : '') + n; }
var DAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
var MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

function sameDay(a, b) { return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate(); }

/** "Today", "Tomorrow", "Yesterday" or "Fri, Dec 27" for a calendar day. */
function dayName(d) {
  var now = new Date(), tom = new Date(now.getTime() + 86400000), yes = new Date(now.getTime() - 86400000);
  if (sameDay(d, now)) return 'Today';
  if (sameDay(d, tom)) return 'Tomorrow';
  if (sameDay(d, yes)) return 'Yesterday';
  return DAYS[d.getDay()] + ', ' + MONTHS[d.getMonth()] + ' ' + d.getDate();
}
function clock(d) {
  var h = d.getHours(), m = pad(d.getMinutes());
  return (h % 12 || 12) + ':' + m + (h < 12 ? ' AM' : ' PM');
}
/** An ETA's calendar day ("2026-12-27T..." means Dec 27 wherever you are). */
function etaDay(iso) {
  var m = /^(\d{4})-(\d\d)-(\d\d)/.exec(iso || '');
  return m ? new Date(+m[1], +m[2] - 1, +m[3]) : null;
}
function eventTime(ev) {
  var t = Date.parse(ev.time_utc || ev.time_iso || '');
  return isNaN(t) ? null : new Date(t);
}
function cut(s, n) { s = String(s || '').replace(/\s+/g, ' ').trim(); return s.length > n ? s.slice(0, n - 1) + '\u2026' : s; }

/** One parcel as the watch sees it, from 17TRACK's answer (or none yet). */
function parcelView(p, item) {
  var info = item && item.track_info;
  var status = ST.NotFound, place = '', eta = '', today = false, events = [];
  if (info) {
    var s = info.latest_status && info.latest_status.status;
    if (ST[s] !== undefined) status = ST[s];
    var ev = info.latest_event || {};
    place = ev.location || (ev.address && [ev.address.city, ev.address.state].filter(Boolean).join(', ')) || '';
    var edd = info.time_metrics && info.time_metrics.estimated_delivery_date;
    var day = edd && etaDay(edd.to || edd.from);
    if (status === ST.Delivered) {
      var at = eventTime(ev);
      eta = at ? 'Delivered ' + dayName(at).replace(/^(Today|Tomorrow|Yesterday)$/, function (w) { return w.toLowerCase(); }) : 'Delivered';
    } else if (status === ST.OutForDelivery) {
      eta = 'Arriving today'; today = true;
    } else if (day) {
      eta = 'Arriving ' + dayName(day).replace(/^(Today|Tomorrow)$/, function (w) { return w.toLowerCase(); });
      today = sameDay(day, new Date());
    }
    var providers = (info.tracking && info.tracking.providers) || [];
    providers.forEach(function (pr) { (pr.events || []).forEach(function (e) { events.push(e); }); });
    events.sort(function (a, b) { return (eventTime(b) || 0) - (eventTime(a) || 0); });
    events = events.slice(0, MAX_EVENTS).map(function (e) {
      var t = eventTime(e);
      return { day: t ? dayName(t) : '', time: t ? clock(t) : '', text: cut(e.description, 90), place: cut(e.location || (e.address && e.address.city) || '', 40) };
    });
  }
  var line = ST_TEXT[status];
  if (!info) line = 'Asking 17TRACK\u2026';
  return { name: cut(p.name || p.number, 30), number: p.number, status: status, line: line, place: cut(place, 40), eta: eta, today: today, events: events };
}

/** Your packages from Post, as the watch sees them (done(err, views)). */
function postPackages(done) {
  var p = post();
  if (!p || !p.token) return done(null, []);
  var xhr = new XMLHttpRequest();
  xhr.open('GET', POST_BASE + '/packages/api/list', true);
  xhr.setRequestHeader('Authorization', 'Bearer ' + p.token);
  xhr.setRequestHeader('Accept', 'application/json');
  xhr.timeout = 20000;
  xhr.onload = function () {
    if (xhr.status === 401 || xhr.status === 403) return done('Sign in with Post again in Porch\u2019s settings');
    var out = null;
    try { out = JSON.parse(xhr.responseText); } catch (e) { /* not JSON */ }
    if (xhr.status !== 200 || !out) return done('Post said no (' + xhr.status + ')');
    done(null, (out.packages || []).filter(function (k) { return !k.archived; }).map(postView));
  };
  xhr.onerror = xhr.ontimeout = function () { done('No connection'); };
  xhr.send();
}

/** One Post package as the watch sees it. */
function postView(k) {
  var status = POST_STATUS[k.status] !== undefined ? POST_STATUS[k.status] : ST.InTransit;
  var eta = '', today = false;
  if (status === ST.Delivered) {
    var at = new Date(k.deliveredAt || k.updated || Date.now());
    eta = 'Delivered ' + dayName(at).replace(/^(Today|Yesterday)$/, function (w) { return w.toLowerCase(); });
  } else if (status === ST.OutForDelivery) { eta = 'Arriving today'; today = true; }
  else if (k.eta) {
    var d = new Date(k.eta), day = new Date(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate());
    eta = 'Arriving ' + dayName(day).replace(/^(Today|Tomorrow)$/, function (w) { return w.toLowerCase(); });
    today = sameDay(day, new Date());
  }
  var events = (k.events || []).slice().sort(function (a, b) { return (b.at || 0) - (a.at || 0); }).slice(0, MAX_EVENTS).map(function (e) {
    var t = new Date(e.at || 0);
    var text = String(e.text || ''), place = '';
    var m = /^(.*) \u00b7 ([^\u00b7]+)$/.exec(text);   // 17TRACK scans read "what \u00b7 where"
    if (m) { text = m[1]; place = m[2]; }
    return { day: dayName(t), time: clock(t), text: cut(text, 90), place: cut(place, 40) };
  });
  var latest = events[0];
  return { name: cut(k.title || 'Package', 30), number: k.number || '', status: status, line: k.statusText || ST_TEXT[status], place: latest ? latest.place : '', eta: eta, today: today, events: events, from: 'post' };
}

/** Fetches every parcel's latest (Post's packages, then your 17TRACK parcels), or uses the 5-minute cache. */
function refresh(force) {
  var s = settings();
  var signedIn = !!(post() && post().token);
  if (!s.key && !signedIn) return send({ ERR: 'Sign in with Post or add a 17TRACK key in Porch\u2019s settings' });
  var cache = load('porch_cache', null);
  var sig = signature((s.parcels || []).slice(0, MAX_PARCELS)) + (signedIn ? '|post' : '');
  if (!force && cache && Date.now() - cache.at < CACHE_MS && cache.sig === sig) return show(cache.parcels, cache.at);
  postPackages(function (perr, fromPost) {
    if (perr && !s.key) return fallback(perr, cache);
    track17(s, force, function (terr, fromKey) {
      var views = (fromPost || []).concat(fromKey || []);
      // A number in both (Post already tracks it) shows once, as Post has it.
      var seenNumbers = {};
      views = views.filter(function (v) { if (!v.number) return true; if (seenNumbers[v.number]) return false; seenNumbers[v.number] = 1; return true; }).slice(0, MAX_PARCELS);
      var err = perr || terr;
      if (!views.length && err) return fallback(err, cache);
      var at = Date.now();
      store('porch_cache', { at: at, sig: sig, parcels: views });
      show(views, at);
      if (err) send({ ERR: err });
    });
  });
}

/**
 * Signed in with Post: the parcels typed into Porch's settings go to your Post Packages (Post follows them through its
 * own 17TRACK key, so you don't need one), and ones you remove from Porch are archived there. done() when all answered.
 */
function syncParcelsToPost(parcels, done) {
  var p = post();
  if (!p || !p.token) return done();
  var added = load('porch_added', {});   // number -> 1 (in Post) or the reason Post refused it
  var want = {};
  parcels.forEach(function (x) { want[x.number] = 1; });
  var jobs = parcels.filter(function (x) { return added[x.number] !== 1; })
    .map(function (x) { return { op: 'add', number: x.number, body: { number: x.number, title: x.name } }; });
  var gone = Object.keys(added).filter(function (n) { return added[n] === 1 && !want[n]; });

  function request(method, op, body, cb) {
    var xhr = new XMLHttpRequest();
    xhr.open(method, POST_BASE + '/packages/api/' + op, true);
    xhr.setRequestHeader('Authorization', 'Bearer ' + p.token);
    xhr.setRequestHeader('Accept', 'application/json');
    if (body) xhr.setRequestHeader('Content-Type', 'application/json');
    xhr.timeout = 20000;
    xhr.onload = function () { var out = null; try { out = JSON.parse(xhr.responseText); } catch (e) { /* not JSON */ } cb(xhr.status, out); };
    xhr.onerror = xhr.ontimeout = function () { cb(0, null); };
    xhr.send(body ? JSON.stringify(body) : null);
  }
  function run() {
    var j = jobs.shift();
    if (!j) { store('porch_added', added); return done(); }
    request('POST', j.op, j.body, function (status, out) {
      var ok = status >= 200 && status < 300;
      if (j.op === 'add') added[j.number] = ok ? 1 : ((out && out.error) || 'not added');
      else if (ok) delete added[j.number];
      run();
    });
  }
  if (!gone.length) return run();
  // Ones removed from Porch: find them in Post's list and archive them there (Post keeps their history).
  request('GET', 'list', null, function (status, out) {
    var list = (out && out.packages) || [];
    gone.forEach(function (n) {
      var k = list.filter(function (x) { return String(x.number || '').toUpperCase() === n && x.source === 'manual'; })[0];
      if (k) jobs.push({ op: 'update', number: n, body: { id: k.id, archived: true } });
      else delete added[n];
    });
    run();
  });
}

/** Your own 17TRACK parcels (done(err, views)); none without a key. Signed in with Post, only ones Post couldn't take. */
function track17(s, force, done) {
  var inPost = post() && post().token ? load('porch_added', {}) : {};
  var parcels = (s.parcels || []).filter(function (p) { return inPost[p.number] !== 1; }).slice(0, MAX_PARCELS);
  if (!s.key || !parcels.length) return done(null, []);
  var numbers = parcels.map(function (p) { return p.number; });
  registerNew(numbers, function (err) {
    if (err) return done(err, []);
    api('gettrackinfo', numbers.slice(0, 40).map(function (n) { return { number: n }; }), function (err2, data) {
      if (err2) return done(err2, []);
      var byNumber = {};
      (data.accepted || []).forEach(function (a) { byNumber[String(a.number).toUpperCase()] = a; });
      done(null, parcels.map(function (p) { return parcelView(p, byNumber[p.number]); }));
    });
  });
}
function signature(parcels) { return parcels.map(function (p) { return p.number + '=' + p.name; }).join('|'); }

function fallback(err, cache) {
  // Offline or 17TRACK trouble: show what we last knew, and say why it's old.
  if (cache && cache.parcels && cache.parcels.length) { show(cache.parcels, cache.at); send({ ERR: err }); }
  else send({ ERR: err });
}

var shown = [];
function show(views, at) {
  shown = views;
  var today = views.filter(function (v) { return v.today && v.status !== ST.Delivered; }).length;
  send({ COUNT: views.length, TODAY: today, UPDATED: Math.floor(at / 1000) });
  views.forEach(function (v, i) {
    send({ INDEX: i, NAME: v.name, STATUS: v.status, LINE: v.line, PLACE: v.place, ETA: v.eta, NUMBER: v.number, IS_TODAY: v.today ? 1 : 0 });
  });
}

function sendHistory(i) {
  var v = shown[i];
  if (!v) return;
  send({ INDEX: i, EV_COUNT: v.events.length });
  v.events.forEach(function (e, k) {
    send({ INDEX: i, EV_INDEX: k, EV_DAY: e.day, EV_TIME: e.time, EV_TEXT: e.text, EV_PLACE: e.place });
  });
}

// ----- events -----

/** Background updates (how often the watch wakes Porch, and when it may), kept on the watch. */
function sendBackground() {
  var bg = settings().bg || {};
  send({ BG_MINUTES: bg.minutes == null ? 60 : bg.minutes, BG_DAYTIME: bg.daytime === false ? 0 : 1, BG_BATTERY: bg.battery === false ? 0 : 1, BG_BUZZ: bg.buzz === false ? 0 : 1 });
}

Pebble.addEventListener('ready', function () { refresh(false); sendBackground(); });

Pebble.addEventListener('appmessage', function (e) {
  var cmd = e.payload.CMD;
  if (cmd === 1) refresh(false);
  else if (cmd === 2) refresh(true);
  else if (cmd === 3) sendHistory(e.payload.INDEX);
});

Pebble.addEventListener('showConfiguration', function () {
  var s = settings(), p = post();
  s.postEmail = p && p.token ? (p.email || 'your Post account') : '';
  var pend = load('porch_post_pending', null) || {};
  s.postLast = pend.email || '';
  s.postNeedsCode = !!pend.challenge;
  s.postError = pend.error || '';
  Pebble.openURL(settingsPage.pageUrl(s, 'pebblejs://close#'));
});

/**
 * Signs in to Post with email and password (and the 2-step code when asked), the way Post for Android does:
 * Mailflare hands back a device key, which Porch keeps instead of the password.
 */
function signInToPost(email, password, code) {
  var pend = load('porch_post_pending', null) || {};
  var body = pend.challenge && code
    ? { challengeToken: pend.challenge, code: code.replace(/\s/g, ''), deviceName: 'Pebble (Porch)' }
    : { email: email.toLowerCase(), password: password, deviceName: 'Pebble (Porch)' };
  var xhr = new XMLHttpRequest();
  xhr.open('POST', POST_BASE + '/api/auth/device', true);
  xhr.setRequestHeader('Content-Type', 'application/json');
  xhr.setRequestHeader('Accept', 'application/json');
  xhr.timeout = 20000;
  function fail(msg) {
    store('porch_post_pending', { email: email || pend.email || '', challenge: body.challengeToken && xhr.status === 401 ? pend.challenge : null, error: msg });
    send({ ERR: msg });
  }
  xhr.onload = function () {
    var out = null;
    try { out = JSON.parse(xhr.responseText); } catch (e) { /* not JSON */ }
    if (xhr.status === 200 && out && out.mfaRequired && out.challengeToken) {
      store('porch_post_pending', { email: email, challenge: out.challengeToken, error: 'Enter the 6-digit code from your authenticator, then Save.' });
      return send({ ERR: 'Open Porch\u2019s settings and enter your 2-step code' });
    }
    if (xhr.status >= 200 && xhr.status < 300 && out && out.key) {
      localStorage.removeItem('porch_post_pending');
      store('porch_post', { token: String(out.key), email: String(out.email || email || pend.email || ''), kind: 'device' });
      // Parcels you'd already added in Porch move into your Post Packages, so no 17TRACK key is needed from now on.
      return syncParcelsToPost((settings().parcels || []).slice(0, MAX_PARCELS), function () { refresh(true); });
    }
    fail((out && out.error) ? String(out.error) : (xhr.status === 401 ? 'Wrong email or password' : 'Post said no (' + xhr.status + ')'));
  };
  xhr.onerror = xhr.ontimeout = function () { fail('Couldn\u2019t reach Post. Check your phone\u2019s connection.'); };
  xhr.send(JSON.stringify(body));
}

function signOutOfPost() {
  var p = post();
  localStorage.removeItem('porch_post');
  if (p && p.token) {                            // end Porch's Mailflare session too
    var xhr = new XMLHttpRequest();
    xhr.open(p.kind === 'device' ? 'DELETE' : 'POST', POST_BASE + (p.kind === 'device' ? '/api/auth/device' : '/api/auth/logout'), true);
    xhr.setRequestHeader('Authorization', 'Bearer ' + p.token);
    xhr.send();
  }
}

Pebble.addEventListener('webviewclosed', function (e) {
  if (!e || !e.response) return;
  var out;
  try { out = JSON.parse(/^[{\[]/.test(e.response) ? e.response : decodeURIComponent(e.response)); } catch (err) { return; }
  // Back from Mailflare's sign-in page: Porch now reads your Post packages.
  if (out.token) { store('porch_post', { token: String(out.token), email: String(out.email || '') }); refresh(true); return; }
  if (out.signout) { signOutOfPost(); refresh(true); return; }
  var parcels = (out.parcels || []).map(function (p) {
    return { name: cut(p.name, 30), number: String(p.number || '').toUpperCase().replace(/[^A-Z0-9-]/g, '') };
  }).filter(function (p) { return p.number.length >= 5 && p.number.length <= 50; }).slice(0, MAX_PARCELS);
  var bg = out.bg || {};
  var minutes = [0, 30, 60, 180, 720].indexOf(+bg.minutes) >= 0 ? +bg.minutes : 60;
  store('porch_settings', { key: String(out.key || '').trim(), parcels: parcels, bg: { minutes: minutes, daytime: bg.daytime !== false, battery: bg.battery !== false, buzz: bg.buzz !== false } });
  sendBackground();
  if (out.postSignOut) signOutOfPost();
  if ((out.postEmail && out.postPassword) || out.postCode) { signInToPost(String(out.postEmail || ''), String(out.postPassword || ''), String(out.postCode || '')); return; }
  syncParcelsToPost(parcels, function () { refresh(true); });
});

module.exports = { parcelView: parcelView, dayName: dayName, ST: ST };
