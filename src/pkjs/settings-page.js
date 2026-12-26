// Porch's settings page, opened from the Pebble phone app: your 17TRACK key and your parcels (a name and the
// tracking number). Built as a data: URL with the current settings filled in; Save returns them as JSON. Nothing on
// this page goes anywhere but back to Porch on your phone.

var HTML = [
'<!doctype html><html lang="en"><head><meta charset="utf-8">',
'<meta name="viewport" content="width=device-width, initial-scale=1">',
'<title>Porch</title>',
'<style>',
':root { --box:#c98b4a; --box-d:#a96d30; --bg:#fbf6ee; --fg:#2b2118; --sub:#7a6a5a; --line:#eadfce; }',
'* { box-sizing:border-box; }',
'body { margin:0; background:var(--bg); color:var(--fg); font:17px/1.5 -apple-system, "Segoe UI", Roboto, Helvetica, Arial, sans-serif; }',
'main { max-width:520px; margin:0 auto; padding:22px 22px 40px; }',
'header { display:flex; align-items:center; gap:14px; }',
'h1 { font-size:36px; line-height:1; margin:0; font-weight:800; letter-spacing:-.01em; }',
'.kicker { margin:4px 0 0; color:var(--sub); font-size:15px; }',
'.card { background:#fff; border:2px solid var(--line); border-radius:18px; padding:16px 18px; margin-top:18px; }',
'.card h2 { font-size:13.5px; font-weight:800; color:#8a6a48; letter-spacing:.07em; text-transform:uppercase; margin:0 0 10px; }',
'input { width:100%; font:inherit; padding:12px 14px; border:2px solid var(--line); border-radius:12px; background:#fffdf9; color:var(--fg); }',
'input:focus { outline:none; border-color:var(--box); }',
'.row { display:grid; grid-template-columns:1fr 1.3fr auto; gap:8px; margin-top:8px; align-items:center; }',
'.x { width:44px; height:44px; border:0; border-radius:12px; background:#f3e8da; color:#8a6a48; font-size:22px; cursor:pointer; }',
'.add { width:100%; margin-top:10px; padding:12px; border:2px dashed var(--box); border-radius:12px; background:none; color:var(--box-d); font:inherit; font-weight:700; cursor:pointer; }',
'.save { width:100%; min-height:58px; border:0; border-radius:16px; background:var(--box); color:#fff; font:inherit; font-size:20px; font-weight:800; cursor:pointer; margin-top:20px; box-shadow:0 4px 0 var(--box-d); }',
'.save:active { transform:translateY(2px); box-shadow:0 2px 0 var(--box-d); }',
'.tip { color:var(--sub); font-size:14px; margin:8px 0 0; }',
'.opt { display:flex; align-items:center; gap:10px; margin-top:10px; font-weight:600; } .opt input { width:20px; height:20px; accent-color:var(--box); }',
'a { color:var(--box-d); }',
'</style></head><body><main>',
'<header><svg width="64" height="64" viewBox="0 0 64 64" aria-hidden="true"><path d="M8 26 32 8l24 18" fill="none" stroke="#2b2118" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/><path d="M14 27v27M50 27v27M10 55h44" fill="none" stroke="#2b2118" stroke-width="3" stroke-linecap="round"/><path d="M23 38l10-5 10 5v11l-10 5-10-5z" fill="#c98b4a" stroke="#2b2118" stroke-width="2.5" stroke-linejoin="round"/><path d="M23 38l10 5 10-5M33 43v11" fill="none" stroke="#2b2118" stroke-width="2"/><path d="M28 35.5l10 5" stroke="#f3e2c2" stroke-width="3"/></svg>',
'<div><h1>Porch</h1><p class="kicker">Your parcels, hand-drawn on your wrist</p></div></header>',
'<section class="card"><h2>Sync with Post</h2>',
'<div id="post-in" hidden><p class="tip" style="margin-top:0">Signed in as <b id="post-who"></b>. Your Post packages show in Porch, along with any parcels below.</p>',
'<label class="opt"><input type="checkbox" id="post-out"> Sign out of Post</label></div>',
'<div id="post-off"><p class="tip" style="margin-top:0">Use Post (Mailflare)? Sign in and Porch shows the packages Post finds in your shipping emails, live. No 17TRACK key needed.</p>',
'<label class="opt"><input type="checkbox" id="post-sign"> Sign in with Post when I save</label></div>',
'</section>',
'<section class="card"><h2>17TRACK key</h2>',
'<input id="key" type="password" autocomplete="off" spellcheck="false" placeholder="Paste your 17TRACK API key">',
'<p class="tip">Optional with Post. Free at <a href="https://api.17track.net/en">api.17track.net</a> &rarr; Settings &rarr; Security. It stays on your phone and is only sent to 17TRACK. Each new tracking number uses one unit of your 17TRACK quota.</p>',
'</section>',
'<section class="card"><h2>Parcels</h2>',
'<div id="rows"></div>',
'<button class="add" id="add" type="button">+ Add a parcel</button>',
'<p class="tip">A name you&rsquo;ll recognise (&ldquo;New boots&rdquo;) and the tracking number. 17TRACK works out the carrier. Up to 12.</p>',
'</section>',
'<button class="save" id="save" type="button">Save</button>',
'</main>',
'<script>',
'var RETURN_TO = "$$RETURN_TO$$";',
'var settings = $$SETTINGS$$;',
'(function () { var m = /[?&]return_to=([^&#]*)/.exec(location.href); if (m) RETURN_TO = decodeURIComponent(m[1]); })();',
'var rows = document.getElementById("rows");',
'function esc(s) { return String(s || "").replace(/&/g, "&amp;").replace(/"/g, "&quot;").replace(/</g, "&lt;"); }',
'function addRow(p) {',
'  if (rows.children.length >= 12) return;',
'  var d = document.createElement("div"); d.className = "row";',
'  d.innerHTML = \'<input class="n" placeholder="Name" value="\' + esc(p && p.name) + \'"><input class="t" placeholder="Tracking number" autocapitalize="characters" spellcheck="false" value="\' + esc(p && p.number) + \'"><button class="x" type="button" aria-label="Remove">&times;</button>\';',
'  d.querySelector(".x").addEventListener("click", function () { d.remove(); });',
'  rows.appendChild(d);',
'}',
'document.getElementById("key").value = settings.key || "";',
'if (settings.postEmail) { document.getElementById("post-in").hidden = false; document.getElementById("post-off").hidden = true; document.getElementById("post-who").textContent = settings.postEmail; }',
'(settings.parcels || []).forEach(addRow);',
'if (!rows.children.length) addRow();',
'document.getElementById("add").addEventListener("click", function () { addRow(); });',
'document.getElementById("save").addEventListener("click", function () {',
'  var parcels = [].map.call(rows.children, function (r) { return { name: r.querySelector(".n").value.trim(), number: r.querySelector(".t").value.trim() }; }).filter(function (p) { return p.number; });',
'  var out = { key: document.getElementById("key").value.trim(), parcels: parcels, postSignIn: document.getElementById("post-sign").checked, postSignOut: document.getElementById("post-out").checked };',
'  location.href = RETURN_TO + encodeURIComponent(JSON.stringify(out));',
'});',
'</script></body></html><!--'
].join('\n');

/** The settings page as a data: URL, with these settings and this return address. */
function pageUrl(settings, returnTo) {
  var html = HTML
    .replace('$$RETURN_TO$$', function () { return returnTo; })
    .replace('$$SETTINGS$$', function () { return JSON.stringify(settings || {}).replace(/</g, '\\u003c'); });
  return 'data:text/html;charset=utf-8,' + encodeURIComponent(html);
}

module.exports = { pageUrl: pageUrl };
