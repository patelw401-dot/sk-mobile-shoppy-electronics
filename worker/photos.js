import {downloadRoute} from './downloads.js';
import {verifyFirebaseToken} from './auth.js';
import {isStoreOwner} from './orders.js';

const maxBytes = 850000;
async function digest(bytes) {
  const hash = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(hash), b => b.toString(16).padStart(2,'0')).join('');
}
function imageType(b) {
  if (b.length < 12) return null;
  if (b[0]===255 && b[1]===216 && b[2]===255 && b.at(-2)===255 && b.at(-1)===217) return 'image/jpeg';
  if ([137,80,78,71,13,10,26,10].every((x,i)=>b[i]===x)) return 'image/png';
  if (String.fromCharCode(...b.slice(0,4))==='RIFF' && String.fromCharCode(...b.slice(8,12))==='WEBP') return 'image/webp';
  return null;
}
async function persist(bucket, key, bytes, type) {
  if (!await bucket.head(key)) {
    await bucket.put(key, bytes, {httpMetadata:{contentType:type}, onlyIf:{etagDoesNotMatch:'*'}});
  }
  const copy = await bucket.get(key);
  if (!copy || copy.size !== bytes.length || await digest(await copy.arrayBuffer()) !== key) throw Error('Verification failed');
}
export async function handlePhoto(request, env, verify = verifyFirebaseToken) {
  const path = new URL(request.url).pathname;
  const headers = {'X-Content-Type-Options':'nosniff', 'Cache-Control':'no-store'};
  const reply = (status, data) => new Response(data ? JSON.stringify(data) : null, {status, headers});
  if (env.FIREBASE_PROJECT_ID !== 'gen-lang-client-0232823199' || !env.PHOTOS || !env.ARCHIVE) return reply(503);
  try {
    if (request.method === 'GET' && /^\/photos\/[a-f0-9]{64}$/.test(path)) {
      const object = await env.PHOTOS.get(path.slice(8));
      if (!object) return reply(404);
      const type = object.httpMetadata?.contentType;
      if (!['image/jpeg','image/png','image/webp'].includes(type)) return reply(415);
      return new Response(object.body, {headers:{...headers,'Content-Type':type,
        'Cache-Control':'public,max-age=31536000,immutable','Access-Control-Allow-Origin':'*'}});
    }
    if (path.startsWith('/downloads/')) return await downloadRoute(request,env,verify);
    if (path !== '/photos') return reply(404);
    const origin = request.headers.get('Origin');
    if (origin && origin !== env.WEB_ORIGIN) return reply(403);
    if (origin) Object.assign(headers, {'Access-Control-Allow-Origin':origin, Vary:'Origin'});
    if (request.method === 'OPTIONS') {
      Object.assign(headers, {'Access-Control-Allow-Methods':'POST','Access-Control-Allow-Headers':'Authorization, Content-Type'});
      return reply(204);
    }
    if (request.method !== 'POST') return reply(405);
    let claims;
    try { claims = await verify(request,env); } catch { return reply(401); }
    if (!isStoreOwner(claims)) return reply(403);
    const length = Number(request.headers.get('Content-Length'));
    if (!Number.isSafeInteger(length) || length < 1 || length > maxBytes) return reply(413);
    const bytes = new Uint8Array(await request.arrayBuffer());
    if (bytes.length !== length) return reply(400);
    const type = imageType(bytes);
    if (!type) return reply(415);
    const key = await digest(bytes);
    await persist(env.ARCHIVE,key,bytes,type);
    await persist(env.PHOTOS,key,bytes,type);
    headers['Content-Type']='application/json';
    return reply(200,{key});
  } catch { return reply(503); }
}
export default {fetch:(request,env)=>handlePhoto(request,env)};
