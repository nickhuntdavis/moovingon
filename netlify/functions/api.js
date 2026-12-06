// API between the Baserow table, the family page and Dad's phone.
//
// Environment variables (set in Netlify):
//   BASEROW_TOKEN     Baserow database token with read/create/update on the table
//   BASEROW_TABLE_ID  numeric id of the reminders table
//   BASEROW_URL       optional, defaults to https://api.baserow.io
//   FAMILY_PASSWORD   password for the family page
//   DEVICE_KEY        key typed once into the launcher on the phone
//   TIME_ZONE         optional, defaults to Europe/London (when repeating reminders come round)

const crypto = require('crypto');

const MAX_ON_SCREEN = 7;
const PROMINENCES = ['big', 'normal', 'quiet', 'critical'];
// Making a reminder mission critical takes over Dad's screen, so the family member must agree to this, word for word.
const CRITICAL_AGREEMENT = 'this is mission critical and more important than anything else by far';
const agreedCritical = (body) =>
  String(body.agreement || '').trim().toLowerCase().replace(/[.'"‘’“”]/g, '') === CRITICAL_AGREEMENT;
const NEEDS_AGREEMENT = 'To make it mission critical, first agree that this is mission critical and more important than anything else by far';
const isCritical = (r) => r.prominence === 'critical';
const STATUSES = ['active', 'done', 'removed'];
const TIME_ZONE = process.env.TIME_ZONE || 'Europe/London';
const DAYS = ['sun', 'mon', 'tue', 'wed', 'thu', 'fri', 'sat'];

// ---- Repeating reminders ----
// The Repeat column holds "daily", "daily 08:00" or "mon,thu 15:00" (days, then an optional time to show it from).
// Empty means it does not repeat. A repeating reminder stays active; its Completed at is when Dad last did it.

function parseRepeat(text) {
  const [dayPart, timePart] = String(text || '').trim().toLowerCase().split(/\s+/);
  if (!dayPart) return null;
  const days = dayPart === 'daily'
    ? [0, 1, 2, 3, 4, 5, 6]
    : [...new Set(dayPart.split(',').map((d) => DAYS.indexOf(d.slice(0, 3))).filter((i) => i >= 0))].sort();
  if (days.length === 0) return null;
  const time = /^([01]\d|2[0-3]):[0-5]\d$/.test(timePart || '') ? timePart : '00:00';
  return { days, time };
}

// Tidies what the family sent into the stored form, or '' for "does not repeat".
function cleanRepeat(text) {
  if (!String(text || '').trim()) return '';
  const rule = parseRepeat(text);
  if (!rule) throw new Error('The repeat is not valid');
  const days = rule.days.length === 7 ? 'daily' : rule.days.map((d) => DAYS[d]).join(',');
  return rule.time === '00:00' ? days : `${days} ${rule.time}`;
}

// A moment as UK wall-clock time: { day: 'YYYY-MM-DD', time: 'HH:MM', weekday: 0-6 }.
function local(date) {
  const parts = {};
  new Intl.DateTimeFormat('en-GB', {
    timeZone: TIME_ZONE, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hourCycle: 'h23', weekday: 'short',
  }).formatToParts(date).forEach((p) => { parts[p.type] = p.value; });
  return {
    day: `${parts.year}-${parts.month}-${parts.day}`,
    time: `${parts.hour}:${parts.minute}`,
    weekday: DAYS.indexOf(parts.weekday.toLowerCase().slice(0, 3)),
  };
}

// The most recent time the reminder came round, as 'YYYY-MM-DD HH:MM' local, looking back a week.
function lastOccurrence(rule, now) {
  for (let back = 0; back <= 7; back++) {
    const l = local(new Date(now.getTime() - back * 86400000));
    if (!rule.days.includes(l.weekday) || (back === 0 && l.time < rule.time)) continue;
    return `${l.day} ${rule.time}`;
  }
  return null;
}

// The next time it comes round, as 'YYYY-MM-DD HH:MM' local.
function nextOccurrence(rule, now) {
  for (let ahead = 0; ahead <= 7; ahead++) {
    const l = local(new Date(now.getTime() + ahead * 86400000));
    if (!rule.days.includes(l.weekday) || (ahead === 0 && l.time >= rule.time)) continue;
    return `${l.day} ${rule.time}`;
  }
  return '';
}

// Whether Dad has done it since it last came round.
function doneSince(r, occurrence) {
  if (!r.completedAt) return false;
  const at = new Date(r.completedAt);
  if (Number.isNaN(at.getTime())) return false;
  const l = local(at);
  return `${l.day} ${l.time}` >= occurrence;
}

// Should it be on his screen now? One-off reminders: whenever active. Repeating: when due and not yet done.
function isDue(r, now) {
  if (r.status !== 'active') return false;
  const rule = parseRepeat(r.repeat);
  if (!rule) return true;
  const occurrence = lastOccurrence(rule, now);
  if (!occurrence) return false;
  // A time round before the day it was added does not count ("Thursdays", added on a Tuesday, waits for Thursday).
  const created = new Date(r.createdAt);
  if (!Number.isNaN(created.getTime()) && occurrence.slice(0, 10) < local(created).day) return false;
  return !doneSince(r, occurrence);
}

// Baserow silently ignores a field the table does not have, so say plainly what is missing.
function needsRepeatColumn(row) {
  if (!('Repeat' in row)) {
    throw new Error('Add a column called "Repeat" (single line text) to the Baserow table, then try again');
  }
}

// What the family sees: each reminder with whether it is showing now and when a repeating one comes back.
function decorate(r, now) {
  const rule = parseRepeat(r.repeat);
  const due = isDue(r, now);
  return { ...r, due, nextDue: rule && !due && r.status === 'active' ? nextOccurrence(rule, now) : '' };
}

const json = (statusCode, body) => ({
  statusCode,
  headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
  body: JSON.stringify(body),
});

function same(a, b) {
  if (!a || !b) return false;
  const x = crypto.createHash('sha256').update(String(a)).digest();
  const y = crypto.createHash('sha256').update(String(b)).digest();
  return crypto.timingSafeEqual(x, y);
}

function header(event, name) {
  const h = event.headers || {};
  return h[name] || h[name.toLowerCase()] || '';
}

function baserowBase() {
  return (process.env.BASEROW_URL || 'https://api.baserow.io').replace(/\/$/, '');
}

const MAX_IMAGE_BYTES = 4 * 1024 * 1024;
const IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];

// Stores a photo in Baserow's file storage and returns its web address.
async function uploadImage(base64, type) {
  if (!IMAGE_TYPES.includes(type)) throw new Error('The photo must be a JPEG, PNG or WebP image');
  const bytes = Buffer.from(String(base64 || ''), 'base64');
  if (bytes.length === 0) throw new Error('The photo is empty');
  if (bytes.length > MAX_IMAGE_BYTES) throw new Error('The photo is too large (4 MB at most)');
  const form = new FormData();
  const extension = type.split('/')[1].replace('jpeg', 'jpg');
  form.append('file', new Blob([bytes], { type }), `reminder.${extension}`);
  const res = await fetch(`${baserowBase()}/api/user-files/upload-file/`, {
    method: 'POST',
    headers: { Authorization: `Token ${process.env.BASEROW_TOKEN}` },
    body: form,
  });
  if (!res.ok) {
    const text = await res.text();
    throw new Error(`Photo upload failed (${res.status}): ${text.slice(0, 300)}`);
  }
  const data = await res.json();
  if (!data.url) throw new Error('Photo upload gave no address');
  return data.url;
}

function cleanImage(value) {
  const url = String(value || '').trim();
  if (url === '') return '';
  if (!/^https?:\/\//i.test(url)) throw new Error('The photo address is not a web address');
  return url;
}

async function baserow(method, path, body, page = 1) {
  const base = baserowBase();
  const table = process.env.BASEROW_TABLE_ID;
  const res = await fetch(
    `${base}/api/database/rows/table/${table}/${path}?user_field_names=true&size=200&page=${page}`,
    {
      method,
      headers: {
        Authorization: `Token ${process.env.BASEROW_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: body ? JSON.stringify(body) : undefined,
    }
  );
  if (!res.ok) {
    const text = await res.text();
    throw new Error(`Baserow ${method} failed (${res.status}): ${text.slice(0, 300)}`);
  }
  return res.json();
}

// WhatsApp numbers of the family, so Dad can message whoever added a reminder. Kept in a Netlify
// setting, not in this (public) code: FAMILY_PHONES = "Nick=+27 60 383 0969, Mum=+27 74 113 0190".
// Names match "Added by" without caring about case; a name also matches by its first word.
function phoneFor(addedBy) {
  const name = String(addedBy || '').trim().toLowerCase();
  if (!name) return '';
  for (const pair of String(process.env.FAMILY_PHONES || '').split(/[,;\n]/)) {
    const [who, number] = pair.split('=');
    if (!who || !number) continue;
    const key = who.trim().toLowerCase();
    if (key === name || key === name.split(/\s+/)[0]) {
      // Digits only, without a leading 0 after the country code: "+27 (0)60..." becomes "2760...".
      return number.replace(/\(0\)/g, '').replace(/\D/g, '');
    }
  }
  return '';
}

function fromRow(row) {
  const prominence = String(row['Prominence'] || '').trim().toLowerCase();
  const status = String(row['Status'] || '').trim().toLowerCase();
  return {
    id: row.id,
    text: row['Text'] || '',
    detail: row['Detail'] || '',
    image: typeof row['Image'] === 'string' ? row['Image'] : '',
    prominence: PROMINENCES.includes(prominence) ? prominence : 'normal',
    position: Number(row['Position']) || 0,
    status: STATUSES.includes(status) ? status : 'active',
    addedBy: row['Added by'] || '',
    createdAt: row['Created at'] || '',
    completedAt: row['Completed at'] || '',
    repeat: typeof row['Repeat'] === 'string' ? row['Repeat'].trim() : '',
  };
}

async function listAll() {
  // Every completion of a repeating reminder adds a row, so read all pages.
  let results = [];
  for (let page = 1; page <= 50; page++) {
    const data = await baserow('GET', '', undefined, page);
    results = results.concat(data.results || []);
    if (!data.next) break;
  }
  return results
    .map(fromRow)
    .filter((r) => r.text.trim() !== '')
    .sort((a, b) => a.position - b.position || a.id - b.id);
}

function nextPosition(all) {
  return all.reduce((max, r) => Math.max(max, r.position), 0) + 1;
}

// Where a new family reminder goes: 'top' (it becomes reminder 1), 'middle' (the middle of what is on his
// screen now) or 'bottom' (after everything, the old behaviour and the default).
function positionFor(place, all, now) {
  const active = all.filter((r) => r.status === 'active').sort((a, b) => a.position - b.position);
  if (place === 'critical' && active.length) return active[0].position - 1;
  if (place === 'top' && active.length) {
    // The top of the ordinary reminders: mission critical ones stay above it.
    const critical = active.filter(isCritical);
    if (!critical.length) return active[0].position - 1;
    const lastCritical = critical[critical.length - 1].position;
    const next = active.find((r) => !isCritical(r) && r.position > lastCritical);
    return next ? (lastCritical + next.position) / 2 : lastCritical + 1;
  }
  if (place === 'middle') {
    const shown = active.filter((r) => isDue(r, now)).slice(0, MAX_ON_SCREEN);
    if (shown.length) {
      const at = Math.max(1, Math.floor(shown.length / 2));
      const before = shown[at - 1].position;
      const after = at < shown.length ? shown[at].position : before + 1;
      return (before + after) / 2;
    }
  }
  return nextPosition(all);
}

exports.handler = async (event) => {
  try {
    for (const name of ['BASEROW_TOKEN', 'BASEROW_TABLE_ID', 'FAMILY_PASSWORD', 'DEVICE_KEY']) {
      if (!process.env[name]) return json(500, { error: `Missing setting: ${name}` });
    }

    const path = (event.path || '')
      .replace(/^\/\.netlify\/functions\/api/, '')
      .replace(/^\/api/, '')
      .replace(/\/$/, '');
    // Android's built-in HTTP client cannot send PATCH, so the family app sends POST with this header.
    const override = header(event, 'X-HTTP-Method-Override').toUpperCase();
    const method = event.httpMethod === 'POST' && override === 'PATCH' ? 'PATCH' : event.httpMethod;
    let body = {};
    if (event.body) {
      try {
        body = JSON.parse(event.body);
      } catch (e) {
        return json(400, { error: 'Body is not valid JSON' });
      }
    }

    // ---- Dad's phone ----
    if (path.startsWith('/device')) {
      if (!same(header(event, 'X-Device-Key'), process.env.DEVICE_KEY)) {
        return json(401, { error: 'Wrong device key' });
      }
      if (method === 'GET' && path === '/device/reminders') {
        const now = new Date();
        const due = (await listAll()).filter((r) => isDue(r, now));
        // Mission critical ones always come first, whatever their position.
        const active = [...due.filter(isCritical), ...due.filter((r) => !isCritical(r))];
        return json(200, {
          reminders: active
            .slice(0, MAX_ON_SCREEN)
            .map(({ id, text, detail, image, prominence, addedBy, createdAt }) => ({
              id, text, detail, image, prominence, addedBy, createdAt, phone: phoneFor(addedBy),
            })),
        });
      }
      if (method === 'POST' && path === '/device/reminders') {
        // Dad adds his own reminder, at the top or the bottom of the list.
        const text = String(body.text || '').trim().slice(0, 200);
        if (!text) return json(400, { error: 'The reminder needs some text' });
        const all = await listAll();
        // A retry after a lost answer must not add it twice.
        const since = Date.now() - 24 * 60 * 60 * 1000;
        const twin = all.find((r) => r.status === 'active' && r.addedBy === 'Dad' && r.text === text &&
          Date.parse(r.createdAt) > since);
        if (twin) return json(200, { ok: true, id: twin.id });
        const active = all.filter((r) => r.status === 'active');
        const position = body.top && active.length
          ? Math.min(...active.map((r) => r.position)) - 1
          : nextPosition(all);
        const row = await baserow('POST', '', {
          Text: text,
          Detail: String(body.detail || '').trim(),
          Image: '',
          Prominence: 'normal',
          Position: String(position),
          Status: 'active',
          'Added by': 'Dad',
          'Created at': body.createdAt || new Date().toISOString(),
          'Completed at': null,
        });
        return json(200, { ok: true, id: fromRow(row).id });
      }
      if (method === 'POST' && path === '/device/complete') {
        const id = Number(body.id);
        if (!id) return json(400, { error: 'Missing id' });
        const row = fromRow(await baserow('GET', `${id}/`));
        // Only an active reminder can be completed, so a late retry from the
        // phone never overwrites a reminder the family has put back or removed.
        const completedAt = body.completedAt || new Date().toISOString();
        const rule = parseRepeat(row.repeat);
        if (row.status === 'active' && rule) {
          // Repeating: it stays on the list and comes back next time. Each completion is logged as its own
          // done row, so the family sees every day in History. A retry for the same time round does nothing.
          const occurrence = lastOccurrence(rule, new Date());
          if (occurrence && !doneSince(row, occurrence)) {
            await baserow('PATCH', `${id}/`, { 'Completed at': completedAt });
            await baserow('POST', '', {
              Text: row.text,
              Detail: row.detail,
              Image: row.image,
              Prominence: row.prominence,
              Position: String(row.position),
              Status: 'done',
              'Added by': row.addedBy,
              'Created at': row.createdAt || completedAt,
              'Completed at': completedAt,
            });
          }
        } else if (row.status === 'active') {
          await baserow('PATCH', `${id}/`, { Status: 'done', 'Completed at': completedAt });
        }
        return json(200, { ok: true });
      }
      return json(404, { error: 'Not found' });
    }

    // ---- Family page ----
    if (path.startsWith('/family')) {
      if (!same(header(event, 'X-Family-Password'), process.env.FAMILY_PASSWORD)) {
        return json(401, { error: 'Wrong password' });
      }
      if (method === 'GET' && path === '/family/reminders') {
        const now = new Date();
        return json(200, {
          reminders: (await listAll()).map((r) => decorate(r, now)),
          maxOnScreen: MAX_ON_SCREEN,
          today: local(now).day,
        });
      }
      if (method === 'POST' && path === '/family/upload') {
        return json(200, { url: await uploadImage(body.data, body.type) });
      }
      if (method === 'POST' && path === '/family/reminders') {
        const text = String(body.text || '').trim();
        if (!text) return json(400, { error: 'The reminder needs some text' });
        const all = await listAll();
        const repeat = cleanRepeat(body.repeat);
        const critical = body.prominence === 'critical';
        if (critical && !agreedCritical(body)) return json(400, { error: NEEDS_AGREEMENT });
        const fields = {
          Text: text,
          Detail: String(body.detail || '').trim(),
          Image: cleanImage(body.image),
          Prominence: PROMINENCES.includes(body.prominence) ? body.prominence : 'normal',
          Position: String(positionFor(critical ? 'critical' : body.place, all, new Date())),
          Status: 'active',
          'Added by': String(body.addedBy || '').trim(),
          'Created at': new Date().toISOString(),
          'Completed at': null, // null, not '': Baserow may have made this a date column
        };
        // Only send Repeat when it is used, so tables without the column keep working.
        if (repeat) fields['Repeat'] = repeat;
        const row = await baserow('POST', '', fields);
        if (repeat) needsRepeatColumn(row);
        return json(200, { reminder: fromRow(row) });
      }
      const match = path.match(/^\/family\/reminders\/(\d+)$/);
      if (method === 'PATCH' && match) {
        const patch = {};
        if (typeof body.text === 'string') {
          if (!body.text.trim()) return json(400, { error: 'The reminder needs some text' });
          patch['Text'] = body.text.trim();
        }
        if (typeof body.detail === 'string') patch['Detail'] = body.detail.trim();
        if (typeof body.image === 'string') patch['Image'] = cleanImage(body.image);
        if (PROMINENCES.includes(body.prominence)) {
          if (body.prominence === 'critical') {
            if (!agreedCritical(body)) return json(400, { error: NEEDS_AGREEMENT });
            // It goes to the very top of the list.
            if (body.position === undefined) patch['Position'] = String(positionFor('critical', await listAll(), new Date()));
          }
          patch['Prominence'] = body.prominence;
        }
        if (typeof body.repeat === 'string') patch['Repeat'] = cleanRepeat(body.repeat);
        if (body.position !== undefined && !Number.isNaN(Number(body.position))) {
          patch['Position'] = String(Number(body.position));
        }
        if (STATUSES.includes(body.status)) {
          patch['Status'] = body.status;
          if (body.status === 'active') {
            // Putting a reminder back: it joins the end of the list.
            patch['Completed at'] = null;
            if (body.position === undefined) {
              patch['Position'] = String(nextPosition(await listAll()));
            }
          } else {
            patch['Completed at'] = new Date().toISOString();
          }
        }
        if (Object.keys(patch).length === 0) return json(400, { error: 'Nothing to change' });
        const row = await baserow('PATCH', `${match[1]}/`, patch);
        if ('Repeat' in patch) needsRepeatColumn(row);
        return json(200, { reminder: fromRow(row) });
      }
      return json(404, { error: 'Not found' });
    }

    return json(404, { error: 'Not found' });
  } catch (err) {
    const userError = /^The photo|^Photo upload gave|^The repeat|^Add a column/.test(err.message);
    return json(userError ? 400 : 502, { error: err.message });
  }
};

// For tests only.
exports._test = { agreedCritical, positionFor, phoneFor, parseRepeat, cleanRepeat, isDue, lastOccurrence, nextOccurrence, local };
