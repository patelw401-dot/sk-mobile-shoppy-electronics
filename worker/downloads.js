import {isStoreOwner} from './orders.js';

const prefix = 'apk-starts/v1/';
const day = ms => new Date(ms + 330 * 60000).toISOString().slice(0,10);

async function countDay(bucket, date) {
  let cursor, count = 0;
  do {
    const result = await bucket.list({prefix:prefix + date + '/', cursor, limit:1000});
    count += result.objects.length;
    cursor = result.truncated ? result.cursor : undefined;
  } while (cursor);
  return count;
}

export async function downloadRoute(request, env, verify, now = Date.now()) {
  const path = new URL(request.url).pathname;
  const origin = request.headers.get('Origin');
  const headers = {'Content-Type':'application/json','Cache-Control':'no-store','Vary':'Origin'};
  const reply = (status, data) => new Response(data ? JSON.stringify(data) : null, {status,headers});
  if (origin && origin !== env.WEB_ORIGIN) return reply(403);
  if (origin) headers['Access-Control-Allow-Origin'] = origin;
  const report = path === '/downloads/report';
  if (!report && path !== '/downloads/start') return reply(404);
  if (request.method === 'OPTIONS') {
    headers['Access-Control-Allow-Methods'] = report ? 'GET' : 'POST';
    headers['Access-Control-Allow-Headers'] = 'Authorization, Content-Type';
    return reply(204);
  }
  const bucket = env.ARCHIVE;
  if (!report) {
    if (request.method !== 'POST') return reply(405);
    if (!origin || origin !== env.WEB_ORIGIN) return reply(403);
    if (Number(request.headers.get('Content-Length')) !== 36) return reply(400);
    const id = await request.text();
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(id)) return reply(400);
    // A single empty object per browser-day makes concurrent retries idempotent.
    await bucket.put(prefix + day(now) + '/' + id, '', {onlyIf:{etagDoesNotMatch:'*'}});
    return reply(204);
  }
  if (request.method !== 'GET') return reply(405);
  let claims;
  try { claims = await verify(request,env); } catch { return reply(401); }
  if (!isStoreOwner(claims)) return reply(403);
  const earliest = await bucket.list({prefix,limit:1});
  if (!earliest.objects.length) await bucket.put(prefix+day(now), "", {onlyIf:{etagDoesNotMatch:"*"}});
  const first = earliest.objects[0]?.key.slice(prefix.length,prefix.length+10);
  const days = await Promise.all(Array.from({length:7},async (_,i)=>{
    const date = day(now-i*86400000);
    const count = first && date >= first ? await countDay(bucket,date) : (i === 0 ? 0 : null);
    return {date,count};
  }));
  return reply(200,{days});
}
