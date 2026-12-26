import {requireActiveCustomer} from "./customerBlocks.js";
// Unpublished FREE_ENTRY candidate. No HTTP route imports this module.
// Dedicated gift stock must be physically reserved and reconciled by an approved
// inventory process before it can be used here. Never double-deduct shop stock.
import { fields, unpack } from './firestore.js';
import { CAMPAIGN_ID } from './rewardEligibility.js';
import { createSpinBatchPlan } from './spinBatchPlan.js';

const int = Number.isSafeInteger;
const id = v => typeof v === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(v);
const same = (a,b) => Array.isArray(a) && Array.isArray(b) && a.length===b.length && a.every((v,i)=>v===b[i]);
const counts = slots => Array.from({length:7},(_,i)=>slots.filter(v=>v===i).length);
const quantity = v => int(v) && v>=0 && v<=1000000;
const create = (db,c,k,data) => ({update:{name:db.name(c,k),fields:fields(data)},currentDocument:{exists:false}});
const patch = (db,c,k,data) => ({update:{name:db.name(c,k),fields:fields(data)},updateMask:{fieldPaths:Object.keys(data)},currentDocument:{exists:true}});
function secureRandom(max) {
  if (!int(max)||max<1||max>6000000) throw Error('Invalid random bound');
  const limit=4294967296-(4294967296%max);
  const buf=new Uint32Array(1);
  do { globalThis.crypto.getRandomValues(buf); } while(buf[0]>=limit);
  return buf[0]%max;
}
function draw(random,max) {
  const n=random(max);
  if(!int(n)||n<0||n>=max) throw Error('Invalid random result');
  return n;
}

// Reserve one premium plus 99 normal units without replacement from dedicated stock.
// No reroll of an already persisted batch, even when the next prize is unavailable.
export function planStockedBatch(remaining, random=secureRandom) {
  if(!Array.isArray(remaining)||remaining.length!==7||!remaining.every(quantity)||
     remaining[0]<1||remaining.slice(1).reduce((a,b)=>a+b,0)<99)
    throw Error('Insufficient stock for a complete batch');
  const pool=remaining.slice(1);
  return createSpinBatchPlan(max=>{
    if(max===100) return draw(random,100);
    let n=draw(random,pool.reduce((a,b)=>a+b,0));
    for(let i=0;i<6;i++){
      if(n<pool[i]) { pool[i]--; return i; }
      n-=pool[i];
    }
    throw Error('Invalid inventory');
  });
}

function checkConfig(config,now,wheel) {
  if(config.id!==CAMPAIGN_ID||config.active!==true||config.releaseApproved!==true||
     config.mode!=='FREE_ENTRY'||!id(config.termsVersion)||!int(now)||
     !int(config.startsAt)||!int(config.endsAt)||config.startsAt<=0||
     now<config.startsAt||now>=config.endsAt||!Array.isArray(config.wheels)||config.wheels.length!==4)
    throw Error('Promotion unavailable');
  const w=config.wheels[wheel-1];
  if(w?.wheel!==wheel||!Array.isArray(w.prizeIds)||w.prizeIds.length!==7||
     !w.prizeIds.every(id)||new Set(w.prizeIds).size!==7) throw Error('Invalid prize configuration');
  return w.prizeIds;
}
function validateInventory(inv,wheel,prizeIds) {
  if(inv.campaignId!==CAMPAIGN_ID||inv.wheel!==wheel||inv.stockSource!=='DEDICATED_RESERVED'||
     !same(inv.prizeIds,prizeIds)||!Array.isArray(inv.remaining)||!Array.isArray(inv.reserved)||
     inv.remaining.length!==7||inv.reserved.length!==7||
     !inv.remaining.every(quantity)||!inv.reserved.every(quantity)||
     inv.reserved.some((v,i)=>v>inv.remaining[i])||
     !int(inv.nextBatchNumber)||inv.nextBatchNumber<1||inv.nextBatchNumber>=1000000000||
     typeof inv.activeBatchId!=='string') throw Error('Gift stock unavailable');
}
function validateBatch(batch,inv,wheel,prizeIds,termsVersion) {
  if(batch.campaignId!==CAMPAIGN_ID||batch.wheel!==wheel||batch.id!==inv.activeBatchId||
     batch.id!==CAMPAIGN_ID+'_'+wheel+'_'+(inv.nextBatchNumber-1)||
     batch.termsVersion!==termsVersion||!same(batch.prizeIds,prizeIds)||
     !Array.isArray(batch.plan)||batch.plan.length!==100||
     !batch.plan.every(v=>int(v)&&v>=0&&v<=6)||counts(batch.plan)[0]!==1||
     !int(batch.cursor)||batch.cursor<1||batch.cursor>=100||
     !same(inv.reserved,counts(batch.plan.slice(batch.cursor)))) throw Error('Batch conflict');
}
function publicResult(record,replay) {
  return {claimId:record.claimId,wheel:record.wheel,productId:record.productId,
    premium:record.premium,status:record.status,replay};
}

// Caller must supply verified Firebase claims, never client JSON.
// Writes inventory, batch cursor, claim and customer reward together.
// No route, entitlement issuance, physical stock funding or delivery integration yet.
export async function allocateFreeSpinDraft(db,verifiedClaims,input,now=Date.now(),random=secureRandom) {
  const uid=verifiedClaims?.sub;
  const provider=verifiedClaims?.firebase?.sign_in_provider;
  if(!id(uid)||!provider||provider==='anonymous'||
     (provider==='password'&&verifiedClaims.email_verified!==true)||
     !int(input?.wheel)||input.wheel<1||input.wheel>4||
     Object.keys(input).some(k=>k!=='wheel')) throw Error('Invalid entry');
  const wheel=input.wheel;
  const claimId=CAMPAIGN_ID+'_'+uid+'_'+wheel;
  const inventoryId=CAMPAIGN_ID+'_'+wheel;
  return db.transaction(async get=>{
    const existing=await get('spinClaims',claimId);
    if(existing){
      const c=unpack(existing);
      if(c.claimId!==claimId||c.customerId!==uid||c.campaignId!==CAMPAIGN_ID||c.wheel!==wheel||
         c.entryType!=='FREE_ENTRY'||c.status!=='ALLOCATED'||!id(c.productId)||typeof c.premium!=='boolean')
        throw Error('Claim conflict');
      const reward=unpack(await get('customerRewards',claimId));
      if(reward.claimId!==claimId||reward.customerId!==uid||reward.productId!==c.productId||
         reward.campaignId!==CAMPAIGN_ID||reward.wheel!==wheel||reward.premium!==c.premium)
        throw Error('Reward history conflict');
      return {writes:[],result:publicResult(c,true)};
    }
  await requireActiveCustomer(get,uid);
    const config=unpack(await get('offerSpinConfigs',CAMPAIGN_ID));
    const prizeIds=checkConfig(config,now,wheel);
    const entry=unpack(await get('spinFreeEntries',claimId));
    if(entry.customerId!==uid||entry.campaignId!==CAMPAIGN_ID||entry.wheel!==wheel||
       entry.entryType!=='FREE_ENTRY'||entry.approved!==true||entry.termsVersion!==config.termsVersion||
       !int(entry.expiresAt)||entry.expiresAt<=now) throw Error('Free entry unavailable');
    const inv=unpack(await get('spinInventory',inventoryId));
    validateInventory(inv,wheel,prizeIds);
    let batch, fresh=false;
    const remaining=inv.remaining.slice();
    let reserved=inv.reserved.slice();
    let nextBatchNumber=inv.nextBatchNumber;
    if(inv.activeBatchId){
      batch=unpack(await get('spinBatches',inv.activeBatchId));
      validateBatch(batch,inv,wheel,prizeIds,config.termsVersion);
    } else {
      if(reserved.some(v=>v!==0)) throw Error('Orphan stock reservation');
      const batchId=inventoryId+'_'+nextBatchNumber;
      if(await get('spinBatches',batchId)) throw Error('Batch already exists');
      const plan=planStockedBatch(remaining,random);
      reserved=counts(plan);
      batch={id:batchId,campaignId:CAMPAIGN_ID,wheel,termsVersion:config.termsVersion,
        prizeIds,plan:[...plan],cursor:0,createdAt:now};
      nextBatchNumber++;
      fresh=true;
    }
    const slot=batch.plan[batch.cursor];
    if(remaining[slot]<1||reserved[slot]<1) throw Error('Reserved prize unavailable');
    remaining[slot]--; reserved[slot]--;
    const cursor=batch.cursor+1;
    const complete=cursor===100;
    const record={claimId,campaignId:CAMPAIGN_ID,customerId:uid,wheel,entryType:'FREE_ENTRY',
      productId:prizeIds[slot],premium:slot===0,status:'ALLOCATED',batchId:batch.id,
      position:cursor,termsVersion:config.termsVersion,createdAt:now};
    const reward={claimId,campaignId:CAMPAIGN_ID,customerId:uid,wheel,productId:record.productId,
      premium:record.premium,status:'AWAITING_FULFILMENT',createdAt:now};
    const batchUpdate={cursor,complete,updatedAt:now};
    return {writes:[
      patch(db,'spinInventory',inventoryId,{remaining,reserved,nextBatchNumber,activeBatchId:complete?'':batch.id,updatedAt:now}),
      fresh?create(db,'spinBatches',batch.id,{...batch,...batchUpdate}):patch(db,'spinBatches',batch.id,batchUpdate),
      create(db,'spinClaims',claimId,record),
      create(db,'customerRewards',claimId,reward)
    ],result:publicResult(record,false)};
  });
}
