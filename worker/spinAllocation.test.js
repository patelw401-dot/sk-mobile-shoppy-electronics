import { test } from 'node:test';
import assert from 'node:assert/strict';
import { fields, unpack } from './firestore.js';
import { CAMPAIGN_ID } from './rewardEligibility.js';
import { planStockedBatch, allocateFreeSpinDraft } from './spinAllocation.js';

const now=1500;
const prizeIds=Array.from({length:7},(_,i)=>'prize_'+i);
const invId=CAMPAIGN_ID+'_1';
const config={id:CAMPAIGN_ID,active:true,releaseApproved:true,mode:'FREE_ENTRY',
  startsAt:1000,endsAt:2000,termsVersion:'v1',
  wheels:Array.from({length:4},(_,i)=>({wheel:i+1,prizeIds}))};
const claims=uid=>({sub:uid,firebase:{sign_in_provider:'google.com'}});
const claimId=uid=>CAMPAIGN_ID+'_'+uid+'_1';
const stock=[2,198,0,0,0,0,0];
function mockDb(remaining=stock) {
  const docs=new Map();
  const put=(c,k,d)=>docs.set(c+'/'+k,{fields:fields(d)});
  const read=(c,k)=>unpack(docs.get(c+'/'+k));
  put('offerSpinConfigs',CAMPAIGN_ID,config);
  put('spinInventory',invId,{campaignId:CAMPAIGN_ID,wheel:1,stockSource:'DEDICATED_RESERVED',
    prizeIds,remaining,reserved:[0,0,0,0,0,0,0],nextBatchNumber:1,activeBatchId:''});
  for(let i=0;i<205;i++) {
    const uid='user'+i;
    put('spinFreeEntries',claimId(uid),{customerId:uid,campaignId:CAMPAIGN_ID,wheel:1,
      entryType:'FREE_ENTRY',approved:true,termsVersion:'v1',expiresAt:2000});
  }
  let tail=Promise.resolve();
  const db={docs,put,read,failNext:false,name:(c,k)=>c+'/'+k,transaction(fn){
    const run=tail.then(async()=>{
      const {writes,result}=await fn(async(c,k)=>docs.get(c+'/'+k)||null);
      if(db.failNext){db.failNext=false;throw Error('Simulated commit failure');}
      const next=new Map(docs);
      for(const w of writes){
        const previous=next.get(w.update.name);
        if(w.currentDocument.exists!==!!previous) throw Error('Precondition');
        next.set(w.update.name,{fields:w.updateMask?{...previous.fields,...w.update.fields}:w.update.fields});
      }
      for(const [k,v] of next)docs.set(k,v);
      return result;
    });
    tail=run.catch(()=>{});
    return run;
  }};
  return db;
}
const alloc=(db,i,random=max=>max===100?73:0)=>allocateFreeSpinDraft(db,claims('user'+i),{wheel:1},now,random);

test('all premium positions with stock-weighted normal allocation have exactly one premium',()=>{
  for(let slot=0;slot<100;slot++){
    const plan=planStockedBatch([1,20,20,20,20,20,20],max=>max===100?slot:0);
    assert.equal(plan.length,100);
    assert.equal(plan[slot],0);
    assert.equal(plan.filter(v=>v===0).length,1);
    for(let i=1;i<7;i++)assert.ok(plan.filter(v=>v===i).length<=20);
  }
});
test('two complete batches have one premium each, exactly 200 stock deductions and history rows',async()=>{
  const db=mockDb();
  const results=await Promise.all(Array.from({length:200},(_,i)=>alloc(db,i)));
  assert.equal(results.slice(0,100).filter(r=>r.premium).length,1);
  assert.equal(results.slice(100).filter(r=>r.premium).length,1);
  assert.equal(results[73].premium,true);
  assert.equal(results[173].premium,true);
  assert.deepEqual(db.read('spinInventory',invId).remaining,[0,0,0,0,0,0,0]);
  assert.deepEqual(db.read('spinInventory',invId).reserved,[0,0,0,0,0,0,0]);
  assert.equal(db.read('spinBatches',invId+'_1').cursor,100);
  assert.equal(db.read('spinBatches',invId+'_2').complete,true);
  assert.equal([...db.docs.keys()].filter(k=>k.startsWith('customerRewards/')).length,200);
  assert.equal([...db.docs.keys()].filter(k=>k.startsWith('spinClaims/')).length,200);
  assert.ok(results.every(r=>!('plan' in r)&&!('position' in r)&&!('batchId' in r)));
  await assert.rejects(alloc(db,200),/Insufficient stock/);
});
test('simultaneous duplicate requests return the same winner without a second deduction',async()=>{
  const db=mockDb();
  const results=await Promise.all(Array.from({length:15},()=>alloc(db,0)));
  assert.equal(results.filter(r=>!r.replay).length,1);
  assert.ok(results.every(r=>r.productId===results[0].productId));
  assert.equal(db.read('spinBatches',invId+'_1').cursor,1);
  assert.equal(db.read('spinInventory',invId).remaining.reduce((a,b)=>a+b,0),199);
  assert.equal([...db.docs.keys()].filter(k=>k.startsWith('customerRewards/')).length,1);
});
test('no opening batch when premium or normal stock is insufficient',async()=>{
  for(const remaining of [[0,100,0,0,0,0,0],[1,98,0,0,0,0,0]]){
    const db=mockDb(remaining);
    await assert.rejects(alloc(db,0),/Insufficient stock/);
    assert.deepEqual(db.read('spinInventory',invId).remaining,remaining);
    assert.equal(db.read('spinInventory',invId).nextBatchNumber,1);
  }
});
test('commit failure consumes neither stock nor claim; retry can allocate once',async()=>{
  const db=mockDb();
  db.failNext=true;
  await assert.rejects(alloc(db,0),/Simulated commit failure/);
  assert.deepEqual(db.read('spinInventory',invId).remaining,stock);
  assert.equal(db.docs.has('spinClaims/'+claimId('user0')),false);
  await alloc(db,0);
  assert.equal(db.read('spinBatches',invId+'_1').cursor,1);
});
test('active batch cannot be rerolled or have its prize configuration swapped',async()=>{
  const db=mockDb();
  await alloc(db,0);
  const before=db.read('spinBatches',invId+'_1').plan;
  await alloc(db,1,()=>{throw Error('Must not reroll');});
  assert.deepEqual(db.read('spinBatches',invId+'_1').plan,before);
  db.put('offerSpinConfigs',CAMPAIGN_ID,{...config,termsVersion:'v2'});
  await assert.rejects(alloc(db,2),/Free entry unavailable/);
  assert.equal(db.read('spinBatches',invId+'_1').cursor,2);
});
test('unapproved entry and client supplied winning choice are rejected',async()=>{
  const db=mockDb();
  await assert.rejects(allocateFreeSpinDraft(db,claims('unknown'),{wheel:1},now));
  await assert.rejects(allocateFreeSpinDraft(db,claims('user0'),{wheel:1,productId:'prize_0'},now));
  await assert.rejects(allocateFreeSpinDraft(db,{sub:'user0',firebase:{sign_in_provider:'anonymous'}},{wheel:1},now));
  assert.deepEqual(db.read('spinInventory',invId).remaining,stock);
});
