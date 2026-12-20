#!/usr/bin/env node
/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

// Adds every widget of the Marcade catalog to a Matrix test room, for integration testing.
//
// Usage (dry run first, it only prints what it would do):
//   MATRIX_HOMESERVER=https://matrix.example.org \
//   MATRIX_ACCESS_TOKEN=... \
//   MATRIX_ROOM_ID='!abc:example.org' \
//   node seed-marcade-widgets.mjs --store ~/projects/marcade/marcade-store [--only net.nordeck.poll,weeman.planning-poker] [--apply]
//
// The token is read from the environment only, never from the command line, so it stays out of the shell history.
// js-yaml is loaded from the marcade-store checkout: run `npm ci` there first.

import { createRequire } from 'node:module';
import { readdirSync, readFileSync, existsSync } from 'node:fs';
import { join, resolve } from 'node:path';

const args = process.argv.slice(2);
const arg = (name) => {
  const i = args.indexOf(name);
  return i >= 0 ? args[i + 1] : undefined;
};
const apply = args.includes('--apply');
const storeDir = resolve(arg('--store') ?? '../marcade-store');
const only = arg('--only')?.split(',').map((s) => s.trim()).filter(Boolean);

const catalogDir = join(storeDir, 'catalog');
if (!existsSync(catalogDir)) {
  console.error(`No catalog at ${catalogDir}. Pass --store <path to marcade-store>.`);
  process.exit(1);
}
const require = createRequire(join(storeDir, 'package.json'));
const yaml = require('js-yaml');

// Same choice as marcade-store/scripts/build-store.mjs: the newest pinned build, else the author's external_url.
const isPinned = (build) => typeof build?.commit === 'string' && /^[0-9a-f]{7,40}$/i.test(build.commit);
const compareVersions = (a, b) => {
  const pa = String(a).split(/[.-]/).map((x) => parseInt(x, 10) || 0);
  const pb = String(b).split(/[.-]/).map((x) => parseInt(x, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    if ((pa[i] ?? 0) !== (pb[i] ?? 0)) return (pa[i] ?? 0) - (pb[i] ?? 0);
  }
  return 0;
};

// Widgets built on @matrix-widget-toolkit read their context from these URL parameters.
// Element Web adds them through the "repair registration" flow; adding them up front avoids that step.
const TOOLKIT_FRAGMENT =
  '#/?theme=$org.matrix.msc2873.client_theme' +
  '&matrix_user_id=$matrix_user_id' +
  '&matrix_display_name=$matrix_display_name' +
  '&matrix_avatar_url=$matrix_avatar_url' +
  '&matrix_room_id=$matrix_room_id' +
  '&matrix_client_id=$org.matrix.msc2873.client_id' +
  '&matrix_client_language=$org.matrix.msc2873.client_language' +
  '&matrix_base_url=$org.matrix.msc4039.matrix_base_url';

/**
 * Widgets built on @matrix-widget-toolkit refuse to start without those URL parameters and offer a
 * "repair registration" step instead. The catalog has no field for the framework, so go by the vendor
 * prefix and by what the listing says about itself.
 */
function usesWidgetToolkit(id, meta) {
  if (id.startsWith('net.nordeck.')) return true;
  const text = `${meta.description ?? ''} ${meta.summary ?? ''}`;
  return /matrix-widget-toolkit/i.test(text);
}

function widgetFor(id, meta) {
  const hosting = meta.hosting ?? {};
  const widget = meta.widget ?? {};
  const builds = (hosting.builds ?? []).filter(isPinned).sort((a, b) => compareVersions(a.version, b.version));
  const hosted = builds.at(-1);
  let url;
  if (hosted && widget.backend !== 'required') {
    url = `https://marcade.store/apps/${id}/${hosted.version}/`;
  } else if (typeof hosting.external_url === 'string') {
    url = hosting.external_url;
  } else {
    return { id, skip: 'no hosted build and no external_url' };
  }
  if (usesWidgetToolkit(id, meta) && !url.includes('#')) url += TOOLKIT_FRAGMENT;
  return { id, name: meta.name ?? id, url, backend: widget.backend ?? 'unknown' };
}

const entries = readdirSync(catalogDir, { withFileTypes: true })
  .filter((d) => d.isDirectory() && existsSync(join(catalogDir, d.name, 'metadata.yml')))
  .map((d) => d.name)
  .filter((id) => !only || only.includes(id))
  .sort()
  .map((id) => widgetFor(id, yaml.load(readFileSync(join(catalogDir, id, 'metadata.yml'), 'utf8')) ?? {}));

const { MATRIX_HOMESERVER: hs, MATRIX_ACCESS_TOKEN: token, MATRIX_ROOM_ID: roomId } = process.env;
if (apply && (!hs || !token || !roomId)) {
  console.error('Set MATRIX_HOMESERVER, MATRIX_ACCESS_TOKEN and MATRIX_ROOM_ID to use --apply.');
  process.exit(1);
}

let userId = '';
if (apply) {
  const who = await fetch(`${hs.replace(/\/$/, '')}/_matrix/client/v3/account/whoami`, { headers: { Authorization: `Bearer ${token}` } });
  if (!who.ok) {
    console.error(`whoami failed: HTTP ${who.status}`);
    process.exit(1);
  }
  userId = (await who.json()).user_id;
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/**
 * Writes one widget state event. Synapse rate limits state events, so back off and retry
 * for as long as it asks us to rather than losing the widget.
 */
async function putState(stateKey, content) {
  const url =
    `${hs.replace(/\/$/, '')}/_matrix/client/v3/rooms/${encodeURIComponent(roomId)}` +
    `/state/im.vector.modular.widgets/${encodeURIComponent(stateKey)}`;
  const options = {
    method: 'PUT',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify(content),
  };
  for (let attempt = 0; ; attempt++) {
    const res = await fetch(url, options);
    if (res.status !== 429 || attempt >= RATE_LIMIT_RETRIES) return res;
    const body = await res.clone().json().catch(() => ({}));
    const waitMs = Number(body.retry_after_ms) || RATE_LIMIT_FALLBACK_MS * (attempt + 1);
    await sleep(waitMs + RATE_LIMIT_MARGIN_MS);
  }
}

const RATE_LIMIT_RETRIES = 8;
const RATE_LIMIT_FALLBACK_MS = 1_000;
const RATE_LIMIT_MARGIN_MS = 250;

let failures = 0;
for (const w of entries) {
  if (w.skip) {
    console.log(`SKIP  ${w.id}: ${w.skip}`);
    continue;
  }
  // The state key doubles as the widget id; keep it short and stable so reruns update rather than duplicate.
  const stateKey = `marcade_${w.id.replace(/[^a-zA-Z0-9]/g, '_')}`;
  const content = {
    id: stateKey,
    type: 'm.custom',
    name: w.name,
    url: w.url,
    data: { title: w.name },
    creatorUserId: userId || undefined,
    waitForIframeLoad: true,
  };
  if (!apply) {
    console.log(`WOULD ${w.id} -> ${w.url}${w.backend === 'required' ? '  (needs its backend)' : ''}`);
    continue;
  }
  const res = await putState(stateKey, content);
  if (res.ok) {
    console.log(`ADDED ${w.id} -> ${w.url}`);
  } else {
    failures++;
    console.log(`FAIL  ${w.id}: HTTP ${res.status} ${await res.text()}`);
  }
}
if (!apply) console.log('\nDry run. Add --apply to write the widgets into the room.');
process.exit(failures ? 1 : 0);
