package com.nuvio.tv.core.server

import android.content.Context
import com.nuvio.tv.R
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The phone page that adds search sources. */
object SearchSourcesWebPage {
    /** Offered here because this page uses code under the AGPL over the network. */
    private const val SOURCE_CODE = "https://github.com/DudeInTheWood/Neovio"

    fun html(context: Context): String {
        fun s(id: Int) = context.getString(id).html()
        fun js(id: Int) = context.getString(id).js()
        return """
<!DOCTYPE html>
<html ${WebPageDirection.htmlAttributes(context)}>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<meta name="referrer" content="no-referrer">
<title>${s(R.string.app_name)} - ${s(R.string.search_sources_title)}</title>
<style>
  * { margin: 0; padding: 0; box-sizing: border-box; }
  body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #000; color: #fff; line-height: 1.5; }
  .page { max-width: 560px; margin: 0 auto; padding: 2rem 1.25rem 5rem; }
  h1 { font-size: 1.4rem; margin-bottom: 0.4rem; }
  h2 { font-size: 1rem; margin: 2rem 0 0.4rem; }
  p { color: rgba(255,255,255,0.6); font-size: 0.9rem; margin-bottom: 1rem; }
  label { display: block; font-size: 0.8rem; color: rgba(255,255,255,0.6); margin-bottom: 0.3rem; }
  input, select { width: 100%; background: transparent; border: 1px solid rgba(255,255,255,0.25); border-radius: 12px;
    padding: 0.8rem; color: #fff; font: inherit; font-size: 1rem; margin-bottom: 1rem; }
  select option { color: #000; }
  button { width: 100%; background: #fff; color: #000; border: 0; border-radius: 100px; padding: 0.85rem 1rem; font: inherit; font-weight: 600; }
  button:disabled { opacity: 0.4; }
  .item { display: flex; align-items: center; gap: 0.75rem; border: 1px solid rgba(255,255,255,0.12); border-radius: 14px; padding: 0.7rem 0.9rem; margin-bottom: 0.5rem; }
  .item div { flex: 1; min-width: 0; overflow-wrap: anywhere; }
  .item small { display: block; color: rgba(255,255,255,0.5); }
  .item button { width: auto; background: transparent; color: #fff; border: 1px solid rgba(255,255,255,0.3); font-size: 0.8rem; padding: 0.4rem 0.8rem; }
  .source { margin-top: 2.5rem; text-align: center; font-size: 0.8rem; }
  a { color: inherit; }
  #status { position: fixed; inset-inline: 0; bottom: 0; padding: 1rem; text-align: center; background: #14532d; display: none; }
  #status.error { background: #7f1d1d; }
</style>
</head>
<body>
<div class="page">
  <h1>${s(R.string.search_sources_title)}</h1>
  <p>${s(R.string.search_sources_phone_intro)}</p>
  <form id="linkForm">
    <label for="link">${s(R.string.search_sources_link)}</label>
    <input id="link" type="text" inputmode="url" autocomplete="off" autocapitalize="none" spellcheck="false" required placeholder="https://">
    <button>${s(R.string.search_sources_import)}</button>
  </form>
  <h2>${s(R.string.search_sources_server)}</h2>
  <p>${s(R.string.search_sources_server_desc)}</p>
  <form id="serverForm">
    <label for="kind">${s(R.string.search_sources_server_type)}</label>
    <select id="kind"><option value="JACKETT">Jackett</option><option value="PROWLARR">Prowlarr</option></select>
    <label for="url">${s(R.string.search_sources_address)}</label>
    <input id="url" type="text" inputmode="url" autocomplete="off" autocapitalize="none" spellcheck="false" required placeholder="http://192.168.1.10:9117">
    <label for="key">${s(R.string.search_sources_key)}</label>
    <input id="key" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" required>
    <button>${s(R.string.search_sources_add)}</button>
  </form>
  <h2>${s(R.string.search_sources_added)}</h2>
  <div id="list"></div>
  <p class="source"><a href="$SOURCE_CODE" rel="noreferrer">${s(R.string.search_sources_source_code)}</a></p>
</div>
<div id="status" role="status"></div>
<script>
const token = new URLSearchParams(location.search).get('t') || '';
const by = id => document.getElementById(id);
let hide;
function show(ok, message) {
  clearTimeout(hide);
  const el = by('status'); el.textContent = message; el.className = ok ? '' : 'error'; el.style.display = 'block';
  hide = setTimeout(() => el.style.display = 'none', 8000);
}
async function call(path, body) {
  const response = await fetch(path, { method: body ? 'POST' : 'GET', headers: { '${SearchSourcesConfigServer.TOKEN_HEADER}': token, 'Content-Type': 'application/json' },
    body: body ? JSON.stringify(body) : undefined });
  return response.json();
}
async function send(path, body, button) {
  button.disabled = true;
  show(true, ${js(R.string.search_sources_working)});
  try {
    const result = await call(path, body);
    show(result.ok, result.message);
    if (result.ok) await load();
    return result.ok;
  } catch (e) { show(false, ${js(R.string.web_connection_lost)}); return false; }
  finally { button.disabled = false; }
}
async function load() {
  const sources = await call('/api/sources');
  if (!Array.isArray(sources)) { show(false, sources.message); return; }
  const list = by('list'); list.textContent = '';
  if (!sources.length) { const p = document.createElement('p'); p.textContent = ${js(R.string.search_sources_empty)}; list.append(p); }
  for (const source of sources) {
    const row = document.createElement('div'); row.className = 'item';
    const text = document.createElement('div'); text.textContent = source.name;
    const detail = document.createElement('small'); detail.textContent = source.detail; text.append(detail);
    const remove = document.createElement('button'); remove.type = 'button'; remove.textContent = ${js(R.string.web_btn_remove)};
    remove.onclick = () => send('/api/remove', { id: source.id }, remove);
    row.append(text, remove); list.append(row);
  }
}
by('linkForm').onsubmit = async e => { e.preventDefault(); if (await send('/api/import', { link: by('link').value }, e.submitter)) by('link').value = ''; };
by('serverForm').onsubmit = async e => { e.preventDefault();
  if (await send('/api/server', { kind: by('kind').value, url: by('url').value, key: by('key').value }, e.submitter)) { by('url').value = ''; by('key').value = ''; } };
load().catch(() => show(false, ${js(R.string.web_connection_lost)}));
</script>
</body>
</html>
""".trim()
    }

    private fun String.html(): String = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** As a quoted JavaScript string. */
    private fun String.js(): String = Json.encodeToString(this).replace("<", "\\u003c")
}
