// API between the Baserow table, the family page and Dad's phone.
//
// Environment variables (set in Netlify):
//   BASEROW_TOKEN     Baserow database token with read/create/update on the table
//   BASEROW_TABLE_ID  numeric id of the reminders table
//   BASEROW_URL       optional, defaults to https://api.baserow.io
//   FAMILY_PASSWORD   password for the family page
//   DEVICE_KEY        key typed once into the launcher on the phone

const crypto = require('crypto');

const MAX_ON_SCREEN = 7;
const PROMINENCES = ['big', 'normal', 'quiet'];
const STATUSES = ['active', 'done', 'removed'];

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

async function baserow(method, path, body) {
  const base = baserowBase();
  const table = process.env.BASEROW_TABLE_ID;
  const res = await fetch(
    `${base}/api/database/rows/table/${table}/${path}?user_field_names=true&size=200`,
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
  };
}

async function listAll() {
  const data = await baserow('GET', '');
  return (data.results || [])
    .map(fromRow)
    .filter((r) => r.text.trim() !== '')
    .sort((a, b) => a.position - b.position || a.id - b.id);
}

function nextPosition(all) {
  return all.reduce((max, r) => Math.max(max, r.position), 0) + 1;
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
        const active = (await listAll()).filter((r) => r.status === 'active');
        return json(200, {
          reminders: active
            .slice(0, MAX_ON_SCREEN)
            .map(({ id, text, detail, image, prominence, addedBy, createdAt }) => ({
              id, text, detail, image, prominence, addedBy, createdAt,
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
        if (row.status === 'active') {
          await baserow('PATCH', `${id}/`, {
            Status: 'done',
            'Completed at': body.completedAt || new Date().toISOString(),
          });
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
        return json(200, { reminders: await listAll(), maxOnScreen: MAX_ON_SCREEN });
      }
      if (method === 'POST' && path === '/family/upload') {
        return json(200, { url: await uploadImage(body.data, body.type) });
      }
      if (method === 'POST' && path === '/family/reminders') {
        const text = String(body.text || '').trim();
        if (!text) return json(400, { error: 'The reminder needs some text' });
        const all = await listAll();
        const row = await baserow('POST', '', {
          Text: text,
          Detail: String(body.detail || '').trim(),
          Image: cleanImage(body.image),
          Prominence: PROMINENCES.includes(body.prominence) ? body.prominence : 'normal',
          Position: String(nextPosition(all)),
          Status: 'active',
          'Added by': String(body.addedBy || '').trim(),
          'Created at': new Date().toISOString(),
          'Completed at': null, // null, not '': Baserow may have made this a date column
        });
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
        if (PROMINENCES.includes(body.prominence)) patch['Prominence'] = body.prominence;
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
        return json(200, { reminder: fromRow(row) });
      }
      return json(404, { error: 'Not found' });
    }

    return json(404, { error: 'Not found' });
  } catch (err) {
    const userError = /^The photo|^Photo upload gave/.test(err.message);
    return json(userError ? 400 : 502, { error: err.message });
  }
};
