// 디버그판 시험용 모의 Spotify 서버. 실행: node tools/mock-spotify.mjs  (휴대폰 연결: adb reverse tcp:8787 tcp:8787)
// 2026년 12월 문서의 제약(검색 10개, 라이브러리 40개, 없어진 주소 404)을 그대로 흉내 낸다.
import { createServer } from 'node:http';
import { createHash } from 'node:crypto';
import { deflateSync, crc32 } from 'node:zlib';

const BASE = 'http://127.0.0.1:8787';
const titles = [
  ['夜に駆ける', 'YOASOBI'], ['アイドル', 'YOASOBI'], ['怪獣の花唄', 'Vaundy'], ['ケセラセラ', 'Mrs. GREEN APPLE'],
  ['春泥棒', 'ヨルシカ'], ['KICK BACK', '米津玄師'], ['青と夏', 'Mrs. GREEN APPLE'], ['晩餐歌', 'tuki.'],
  ['좋은 날', '아이유'], ['ただ君に晴れ', 'ヨルシカ'], ['死ぬのがいいわ', '藤井風'], ['正しくなれない', 'ずっと真夜中でいいのに。'],
  ['アスノヨゾラ哨戒班', 'Orangestar'], ['はじめてのMrs. GREEN APPLE', 'Mrs. GREEN APPLE'],
  ['オレンジ - from THE FIRST TAKE', 'SPYAIR'], ['ライラック', 'Mrs. GREEN APPLE'],
];
const tracks = Array.from({ length: 130 }, (_, i) => {
  const [name, artist] = titles[i % titles.length];
  const images = [640, 300, 64].map((w) => ({ url: `${BASE}/cover/${i % titles.length}.png`, width: w, height: w }));
  return { type: 'track', uri: `spotify:track:t${i}`, name, duration_ms: 180000 + i * 1000, is_local: i === 9,
    artists: [{ name: artist }], album: { name: '앨범', images } };
});
const playlists = ['출근길 J-POP', '夏の夜のプレイリスト', '운동', '작업용 BGM', '表示テスト', '夜更かしの歌', '드라이브'].map((name, i) => ({
  id: `p${i}`, uri: `spotify:playlist:p${i}`, name, owner: { display_name: 'me' },
  images: i === 3 ? null : [{ url: `${BASE}/cover/${i + 3}.png` }], items: { total: tracks.length },
}));
const liked = new Set(tracks.filter((_, i) => i % 3 === 0).map((t) => t.uri));
let active = false;
const player = { index: 0, playing: false, at: Date.now(), pos: 0, shuffle: false, repeat: 'off' };
const position = () => player.pos + (player.playing ? Date.now() - player.at : 0);
const set = (change) => { player.pos = position(); player.at = Date.now(); Object.assign(player, change); };
let challenge = '';

function png(seed) {
  const n = 96, raw = Buffer.alloc((n * 3 + 1) * n);
  const hue = (seed * 67) % 360, rgb = (l) => [0, 8, 4].map((k) => { const a = (k + hue / 30) % 12; return Math.round(255 * (l - 0.35 * Math.max(-1, Math.min(a - 3, 9 - a, 1)))); });
  for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) {
    const inside = (x - n / 2) ** 2 + (y - n / 2) ** 2 < 700;
    rgb(inside ? 0.62 : 0.4).forEach((v, c) => { raw[y * (n * 3 + 1) + 1 + x * 3 + c] = v; });
  }
  const chunk = (type, data) => { const body = Buffer.concat([Buffer.from(type), data]); const out = Buffer.alloc(body.length + 8);
    out.writeUInt32BE(data.length); body.copy(out, 4); out.writeUInt32BE(crc32(body), body.length + 4); return out; };
  const head = Buffer.alloc(13); head.writeUInt32BE(n); head.writeUInt32BE(n, 4); head[8] = 8; head[9] = 2;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', head), chunk('IDAT', deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

createServer(async (req, res) => {
  const url = new URL(req.url, BASE), q = url.searchParams;
  let text = ''; for await (const part of req) text += part;
  const send = (status, body) => { console.log(req.method, decodeURIComponent(req.url), text.slice(0, 160), '→', status);
    res.writeHead(status, { 'content-type': 'application/json' }); res.end(body === undefined ? '' : JSON.stringify(body)); };
  const fail = (status, message, reason) => send(status, { error: { status, message, reason } });
  if (url.pathname.startsWith('/cover/')) { res.writeHead(200, { 'content-type': 'image/png' }); return res.end(png(parseInt(url.pathname.slice(7)))); }
  if (url.pathname === '/authorize') {
    challenge = q.get('code_challenge');
    res.writeHead(302, { location: `${q.get('redirect_uri')}?code=mock&state=${encodeURIComponent(q.get('state'))}` }); return res.end();
  }
  if (url.pathname === '/api/token') {
    const form = new URLSearchParams(text);
    if (form.get('grant_type') === 'authorization_code' &&
      createHash('sha256').update(form.get('code_verifier')).digest('base64url') !== challenge) return send(400, { error: 'invalid_grant' });
    return send(200, { access_token: 'mock', token_type: 'Bearer', expires_in: 3600, refresh_token: 'mock-refresh' });
  }
  if (req.headers.authorization !== 'Bearer mock') return fail(401, 'bad token');
  const route = `${req.method} ${url.pathname.replace('/v1', '')}`;
  const page = (list, max) => { const limit = Number(q.get('limit')), offset = Number(q.get('offset') ?? 0);
    if (!(limit >= 1 && limit <= max)) return fail(400, 'Invalid limit');
    const items = list.slice(offset, offset + limit);
    return { items, total: list.length, next: offset + limit < list.length ? 'more' : null }; };
  const reply = (body) => body && send(200, body);
  const uris = () => (q.get('uris') ?? '').split(',');
  if (route.startsWith('PUT /me/player') || route.startsWith('POST /me/player')) {
    if (!active && !q.get('device_id') && route !== 'PUT /me/player') return fail(404, 'No active device found', 'NO_ACTIVE_DEVICE');
    active = true;
  }
  switch (route) {
    case 'GET /me/playlists': return reply(page(playlists, 50));
    case 'GET /me/tracks': return reply(page(tracks.filter((t) => liked.has(t.uri)).map((track) => ({ track })), 50));
    case 'GET /me/player/recently-played': return send(200, { items: [4, 0, 3, 0, 7, 12, 1].map((i) => ({ track: tracks[i], played_at: '' })), next: null });
    case 'GET /me/top/tracks': return reply(page(tracks, 50));
    case 'GET /search': return reply({ tracks: page(tracks.filter((t) => (t.name + t.artists[0].name).toLowerCase().includes(q.get('q').toLowerCase())), 10) });
    case 'GET /me/library/contains': return uris().length > 40 ? fail(400, 'Too many uris') : send(200, uris().map((u) => liked.has(u)));
    case 'PUT /me/library': uris().forEach((u) => liked.add(u)); return send(200);
    case 'DELETE /me/library': uris().forEach((u) => liked.delete(u)); return send(200);
    case 'GET /me/player': return !active ? send(204) : send(200, { device: { id: 'pc', name: 'MY-PC', type: 'Computer', is_active: true },
      shuffle_state: player.shuffle, repeat_state: player.repeat, progress_ms: position(), is_playing: player.playing, item: tracks[player.index], context: player.context });
    case 'GET /me/player/devices': return send(200, { devices: [{ id: 'pc', name: 'MY-PC', type: 'Computer', is_active: active, is_restricted: false },
      { id: 'tv', name: '거실 TV', type: 'TV', is_active: false, is_restricted: false }] });
    case 'GET /me/player/queue': return send(200, { queue: tracks.slice(player.index + 1, player.index + 11) });
    case 'PUT /me/player/play': { const body = text ? JSON.parse(text) : null;
      const uri = body?.offset?.uri ?? body?.uris?.[0];
      if (body) player.context = body.context_uri ? { type: body.context_uri.split(':')[1], uri: body.context_uri } : null;
      set({ playing: true, ...(uri ? { index: tracks.findIndex((t) => t.uri === uri), pos: 0 } : {}) }); return send(204); }
    case 'PUT /me/player/pause': set({ playing: false }); return send(204);
    case 'POST /me/player/next': set({ index: player.index + 1, pos: 0 }); return send(204);
    case 'POST /me/player/previous': set({ index: Math.max(0, player.index - 1), pos: 0 }); return send(204);
    case 'PUT /me/player/seek': set({ pos: Number(q.get('position_ms')) }); player.pos = Number(q.get('position_ms')); return send(204);
    case 'PUT /me/player/shuffle': set({ shuffle: q.get('state') === 'true' }); return send(204);
    case 'PUT /me/player/repeat': set({ repeat: q.get('state') }); return send(204);
    case 'PUT /me/player': return send(204);
  }
  if (/^GET \/playlists\/p\d\/items$/.test(route)) return reply(page(tracks.map((item) => ({ item })), 100));
  return fail(404, 'Not found');
}).listen(8787, '127.0.0.1', () => console.log('mock spotify on 8787'));
