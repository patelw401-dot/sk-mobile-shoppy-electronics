import { verifyFirebaseToken } from './auth.js';
import { firestore } from './firestore.js';
import { allocateFreeSpinDraft } from './spinAllocation.js';

// Integration candidate, restricted to explicitly enabled nonproduction environment.
// No production flag can open this route. No order or payment input is accepted.
export async function rewardIntegrationRoute(request, env, reply, deps = {}) {
  if (env.BACKEND_ENV !== 'staging' ||
      env.ENABLE_REWARD_INTEGRATION_TEST !== 'true' ||
      env.FIREBASE_PROJECT_ID !== 'sk-mobile-staging' ||
      env.STAGING_FIREBASE_PROJECT_ID !== 'sk-mobile-staging' ||
      env.FIRESTORE_DATABASE !== '(default)') {
    return reply({error:'Reward campaign unavailable'},503);
  }
  if (request.method !== 'POST') return reply({error:'Method not allowed'},405);
  let claims;
  try { claims = await (deps.verify || verifyFirebaseToken)(request,env); }
  catch { return reply({error:'Authentication failed'},401); }
  const provider=claims?.firebase?.sign_in_provider;
  if(!claims?.sub || !provider || provider==='anonymous' ||
     (provider==='password' && claims.email_verified!==true)) {
    return reply({error:'Authentication failed'},401);
  }
  let input;
  try {
    if (!request.headers.get('Content-Type')?.toLowerCase().startsWith('application/json')) throw Error();
    const raw = await request.text();
    if (raw.length > 256) return reply({error:'Request too large'},413);
    input = JSON.parse(raw);
    if(!input||Array.isArray(input)||Object.keys(input).length!==1||
       !Number.isSafeInteger(input.wheel)||input.wheel<1||input.wheel>4) throw Error();
  } catch { return reply({error:'Invalid entry'},400); }
  try {
    const db=await (deps.database||firestore)(env);
    const result=await (deps.allocate||allocateFreeSpinDraft)(db,claims,input);
    // Explicit projection: no batch position, plan, stock, or other customer data.
    const {claimId,wheel,productId,premium,status,replay}=result;
    return reply({data:{claimId,wheel,productId,premium,status,replay}});
  } catch {
    return reply({error:'Reward entry unavailable; no new claim confirmed'},409);
  }
}
