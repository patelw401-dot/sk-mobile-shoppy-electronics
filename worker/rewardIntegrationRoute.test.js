import {test} from 'node:test';
import assert from 'node:assert/strict';
import worker from './index.js';
import {rewardIntegrationRoute} from './rewardIntegrationRoute.js';

const env={BACKEND_ENV:'staging',ENABLE_REWARD_INTEGRATION_TEST:'true',FIREBASE_PROJECT_ID:'sk-mobile-staging',STAGING_FIREBASE_PROJECT_ID:'sk-mobile-staging',FIRESTORE_DATABASE:'(default)'};
const reply=(data,status=200)=>new Response(JSON.stringify(data),{status});
const request=(body={wheel:1},method='POST')=>new Request('https://api.example/rewards/free-entry/claim',{method,headers:{'Content-Type':'application/json'},...(method==='POST'?{body:JSON.stringify(body)}:{})});
test('live and disabled environments cannot reach claim allocation',async()=>{
  for(const e of [{...env,BACKEND_ENV:'production'},{...env,ENABLE_REWARD_INTEGRATION_TEST:'false'},{...env,FIREBASE_PROJECT_ID:'other'},{}]){
    const r=await worker.fetch(request(),e);
    assert.equal(r.status,503);
  }
});
test('enabled integration still requires authentication',async()=>{
  assert.equal((await worker.fetch(request(),env)).status,401);
});
test('strict request schema and identity checks occur before database access',async()=>{
 const deps={verify:async()=>({sub:'u',firebase:{sign_in_provider:'google.com'}}),database:async()=>{throw Error('Must not access DB')}};
 for(const body of [{wheel:1,orderId:'x'},{wheel:1,productId:'premium'},{wheel:5},{wheel:'1'},null]){
   assert.equal((await rewardIntegrationRoute(request(body),env,reply,deps)).status,400);
 }
 assert.equal((await rewardIntegrationRoute(request({},'GET'),env,reply,deps)).status,405);
 assert.equal((await rewardIntegrationRoute(request(),env,reply,{...deps,verify:async()=>({sub:'u',firebase:{sign_in_provider:'anonymous'}})})).status,401);
});
test('successful integration passes verified identity and redacts private plan',async()=>{
 const db={};
 const result={claimId:'claim1',wheel:1,productId:'prize',premium:false,status:'ALLOCATED',replay:false,plan:[0],position:1,batchId:'secret'};
 const r=await rewardIntegrationRoute(request(),env,reply,{
  verify:async()=>({sub:'verified_user',firebase:{sign_in_provider:'google.com'}}),
  database:async()=>db,
  allocate:async(d,c,i)=>{assert.equal(d,db);assert.equal(c.sub,'verified_user');assert.deepEqual(i,{wheel:1});return result;}
 });
 assert.equal(r.status,200);
 assert.deepEqual(await r.json(),{data:{claimId:'claim1',wheel:1,productId:'prize',premium:false,status:'ALLOCATED',replay:false}});
});
