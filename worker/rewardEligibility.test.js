import { test } from 'node:test';
import assert from 'node:assert/strict';
import { fields } from './firestore.js';
import { CAMPAIGN_ID, guaranteedPurchaseLevels, reserveFreeSpinClaimDraft } from './rewardEligibility.js';

const now = 1500;
const uid = 'customer_a';
const claims = {sub: uid, firebase: {sign_in_provider:'google.com'}};
const config = {id:CAMPAIGN_ID, active:true, releaseApproved:true, mode:'FREE_ENTRY', startsAt:1000, endsAt:2000, termsVersion:'v1'};
const claimId = CAMPAIGN_ID + '_' + uid + '_1';
const entry = {customerId:uid, campaignId:CAMPAIGN_ID, wheel:1, entryType:'FREE_ENTRY', approved:true, termsVersion:'v1', expiresAt:2000};

// In-memory serialized mock, not a real Firestore concurrency test.
function fakeDb({campaign=config, entitlement=entry}={}) {
  const docs = new Map();
  if (campaign) docs.set('offerSpinConfigs/'+CAMPAIGN_ID,{fields:fields(campaign)});
  if (entitlement) docs.set('spinFreeEntries/'+claimId,{fields:fields(entitlement)});
  let tail=Promise.resolve();
  const db = {docs, name:(c,id)=>c+'/'+id, transaction(fn) {
    const run=tail.then(async ()=>{
      const {writes,result}=await fn(async(c,id)=>docs.get(c+'/'+id)||null);
      for(const w of writes) {
        assert.equal(w.currentDocument.exists,false);
        if(docs.has(w.update.name)) throw Error('Already exists');
      }
      for(const w of writes) docs.set(w.update.name,w.update);
      return result;
    });
    tail=run.catch(()=>{});
    return run;
  }};
  return db;
}

test('retries and simultaneous requests reserve only one pending claim',async()=>{
  const db=fakeDb();
  const results=await Promise.all(Array.from({length:12},()=>reserveFreeSpinClaimDraft(db,claims,{wheel:1},now)));
  assert.equal(results.filter(x=>!x.replay).length,1);
  assert.ok(results.every(x=>x.claimId===claimId && x.status==='PENDING_ALLOCATION' && !('prize' in x)));
  assert.equal([...db.docs.keys()].filter(k=>k.startsWith('spinClaims/')).length,1);
});

test('rejects missing free entry, other user, wrong wheel, anonymous or forged request',async()=>{
  const db=fakeDb();
  for(const [c,i] of [[{sub:'other'},{wheel:1}],[claims,{wheel:2}],[claims,{wheel:5}],
    [claims,{wheel:1,orderId:'fake'}],[claims,{wheel:1,amount:9999}],
    [null,{wheel:1}],[{...claims,firebase:{sign_in_provider:'anonymous'}},{wheel:1}]]) {
    await assert.rejects(reserveFreeSpinClaimDraft(db,c,i,now));
  }
  await assert.rejects(reserveFreeSpinClaimDraft(fakeDb({entitlement:null}),claims,{wheel:1},now));
  assert.equal([...db.docs.keys()].filter(k=>k.startsWith('spinClaims/')).length,0);
});
test('inactive, unapproved, expired, purchase-based or stale terms cannot open spin',async()=>{
  for(const campaign of [null,{...config,active:false},{...config,releaseApproved:false},{...config,endsAt:now},
    {...config,mode:'GUARANTEED_PURCHASE'},{...config,termsVersion:'v2'}]){
    await assert.rejects(reserveFreeSpinClaimDraft(fakeDb({campaign}),claims,{wheel:1},now));
  }
});

const purchase = {uid,now,config:{...config,mode:'GUARANTEED_PURCHASE',thresholds:[499,999,2027,5027]},
  order:{id:'order1',orderId:'order1',customerId:uid,createdAt:1100,status:'Delivered',orderStatus:'Delivered',
    paymentStatus:'Paid',stockTracking:true,stockDeducted:true,subtotal:1599,discount:100,total:1499},
  settlement:{orderId:'order1',customerId:uid,verified:true,testMode:false,status:'FINAL_PAID',refundedPaise:0,paidAmountPaise:149900}};
test('guaranteed purchase levels use verified net spend, not gross cart',()=>{
  assert.deepEqual(guaranteedPurchaseLevels(purchase),[1,2]);
});
test('fake, unpaid, cancelled, refunded, test, mismatched or unsettled order fails closed',()=>{
  for(const patch of [{customerId:'other'},{status:'Cancelled'},{orderStatus:'Order Placed'},
    {paymentStatus:'Pending'},{testMode:true},{refundState:'processed'},{stockDeducted:false},
    {createdAt:999},{total:99999},{discount:-1}]) {
    assert.deepEqual(guaranteedPurchaseLevels({...purchase,order:{...purchase.order,...patch}}),[]);
  }
  for(const settlement of [null,{...purchase.settlement,verified:false},{...purchase.settlement,refundedPaise:1},
    {...purchase.settlement,testMode:true},{...purchase.settlement,paidAmountPaise:1}]) {
    assert.deepEqual(guaranteedPurchaseLevels({...purchase,settlement}),[]);
  }
  assert.deepEqual(guaranteedPurchaseLevels({...purchase,config}),[]);
});
