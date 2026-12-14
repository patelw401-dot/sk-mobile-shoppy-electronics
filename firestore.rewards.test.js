const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {initializeTestEnvironment,assertFails,assertSucceeds}=require('@firebase/rules-unit-testing');
const firebase=require('firebase/compat/app');
require('firebase/compat/firestore');
for(const [name,rules] of [['prod','firestore.rules'],['staging','firestore.staging.rules']]){
 test(name+' reward rules: inactive draft revision and private read-only history',async t=>{
  const [host,port]=(process.env.FIRESTORE_EMULATOR_HOST||'127.0.0.1:8085').split(':');
  const env=await initializeTestEnvironment({projectId:'demo-reward-'+name,firestore:{host,port:Number(port),rules:fs.readFileSync(rules,'utf8')}});
  t.after(()=>env.cleanup());await env.clearFirestore();
  const owner=env.authenticatedContext('owner',{email:'skmobileshoppyandelectronics@gmail.com',email_verified:true}).firestore();
  const alice=env.authenticatedContext('alice',{email_verified:true}).firestore();
  const bob=env.authenticatedContext('bob',{email_verified:true}).firestore();
  const guest=env.unauthenticatedContext().firestore();
  const draft=db=>db.doc('rewardDrafts/sk-new-year-2027');
  const data=(revision=1)=>({payload:'{}',revision,active:false,updatedBy:'owner',updatedAt:firebase.firestore.FieldValue.serverTimestamp()});
  await assertFails(draft(alice).set(data()));
  await assertFails(draft(owner).set({...data(),active:true}));
  await assertFails(draft(owner).set(data(2)));
  await assertSucceeds(draft(owner).set(data()));
  await assertSucceeds(draft(owner).get());
  await assertFails(draft(alice).get());await assertFails(draft(guest).get());
  await assertFails(draft(owner).set(data()));
  await assertSucceeds(draft(owner).set(data(2)));
  await assertFails(draft(owner).delete());
  await env.withSecurityRulesDisabled(async ctx=>{
   await ctx.firestore().doc('customerRewards/a').set({customerId:'alice',campaignId:'sk-new-year-2027',productId:'p'});
   await ctx.firestore().doc('customerRewards/b').set({customerId:'bob',campaignId:'sk-new-year-2027',productId:'p'});
   await ctx.firestore().doc('spinBatches/private').set({plan:[0,1]});
  });
  await assertSucceeds(alice.doc('customerRewards/a').get());
  await assertFails(bob.doc('customerRewards/a').get());
  await assertFails(guest.doc('customerRewards/a').get());
  assert.equal((await assertSucceeds(alice.collection('customerRewards').where('customerId','==','alice').limit(50).get())).size,1);
  await assertFails(alice.collection('customerRewards').where('customerId','==','bob').limit(50).get());
  await assertFails(alice.collection('customerRewards').get());
  await assertFails(owner.collection('customerRewards').limit(51).get());
  assert.equal((await assertSucceeds(owner.collection('customerRewards').limit(50).get())).size,2);
  for(const db of [owner,alice,bob,guest]){
   await assertFails(db.doc('spinBatches/private').get());
   await assertFails(db.doc('customerRewards/a').update({productId:'premium'}));
   await assertFails(db.doc('customerRewards/fake').set({customerId:'alice'}));
   await assertFails(db.doc('customerRewards/a').delete());
  }
 });
}
