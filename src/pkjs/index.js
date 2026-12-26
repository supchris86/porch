// Porch, phone side: your parcels and your 17TRACK key live here (in the Pebble app's storage on your phone), and
// 17TRACK is asked about them. The watch gets one message per parcel, then each parcel's history when it's opened.
//
// 17TRACK: a number is registered once (that uses one unit of your 17TRACK quota), then its latest is read with
// gettrackinfo (free). Results are kept for 5 minutes so opening Porch again is instant; a long press on the watch's
// Select button asks again straight away.

var settingsPage = require('./settings-page');

var API = 'https://api.17track.net/track/v2.4/';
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

/** Fetches every parcel's latest (registering new numbers first), or uses the 5-minute cache. */
function refresh(force) {
  var s = settings();
  if (!s.key) return send({ ERR: 'Add your 17TRACK key in Porch\u2019s settings' });
  var parcels = (s.parcels || []).slice(0, MAX_PARCELS);
  if (!parcels.length) return send({ COUNT: 0, TODAY: 0 });
  var cache = load('porch_cache', null);
  if (!force && cache && Date.now() - cache.at < CACHE_MS && cache.sig === signature(parcels)) return show(cache.parcels, cache.at);
  var numbers = parcels.map(function (p) { return p.number; });
  registerNew(numbers, function (err) {
    if (err) return fallback(err, cache);
    api('gettrackinfo', numbers.slice(0, 40).map(function (n) { return { number: n }; }), function (err2, data) {
      if (err2) return fallback(err2, cache);
      var byNumber = {};
      (data.accepted || []).forEach(function (a) { byNumber[String(a.number).toUpperCase()] = a; });
      var views = parcels.map(function (p) { return parcelView(p, byNumber[p.number]); });
      var at = Date.now();
      store('porch_cache', { at: at, sig: signature(parcels), parcels: views });
      show(views, at);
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

Pebble.addEventListener('ready', function () { refresh(false); });

Pebble.addEventListener('appmessage', function (e) {
  var cmd = e.payload.CMD;
  if (cmd === 1) refresh(false);
  else if (cmd === 2) refresh(true);
  else if (cmd === 3) sendHistory(e.payload.INDEX);
});

Pebble.addEventListener('showConfiguration', function () {
  Pebble.openURL(settingsPage.pageUrl(settings(), 'pebblejs://close#'));
});

Pebble.addEventListener('webviewclosed', function (e) {
  if (!e || !e.response) return;
  var out;
  try { out = JSON.parse(decodeURIComponent(e.response)); } catch (err) { return; }
  var parcels = (out.parcels || []).map(function (p) {
    return { name: cut(p.name, 30), number: String(p.number || '').toUpperCase().replace(/[^A-Z0-9-]/g, '') };
  }).filter(function (p) { return p.number.length >= 5 && p.number.length <= 50; }).slice(0, MAX_PARCELS);
  store('porch_settings', { key: String(out.key || '').trim(), parcels: parcels });
  refresh(true);
});

module.exports = { parcelView: parcelView, dayName: dayName, ST: ST };
