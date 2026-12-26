import test from 'node:test';
import assert from 'node:assert/strict';
import {downloadRoute} from './downloads.js';
import {handlePhoto} from './photos.js';

const origin = 'https://sk-mobile-shoppy-live.vercel.app';
const url = 'https://worker.example/downloads/';
const owner = async()=>({email_verified:true,email:'skmobileshoppyandelectronics@gmail.com'});
const report = new Request(url+'report',{headers:{Origin:origin}});
const before = Date.parse('2026-12-31T18:29:59Z');
function start(id,site=origin) {
  return new Request(url+'start',{method:'POST',headers:{Origin:site,'Content-Length':String(id.length)},body:id});
}
function setup(){
  const keys = new Set(['private-photo']);
  const ARCHIVE = {
    async put(key){keys.add(key);},
    async list({prefix,cursor=0}){
      const objects = [...keys].filter(k=>k.startsWith(prefix)).sort().map(key=>({key}));
      return {objects:objects.slice(cursor,cursor+1),truncated:objects.length>cursor+1,cursor:cursor+1};
    }
  };
  return {ARCHIVE,PHOTOS:{},WEB_ORIGIN:origin,FIREBASE_PROJECT_ID:'gen-lang-client-0232823199'};
}

test('report counts unique browser days across paginated storage and Indian midnight',async()=>{
  const env=setup(),a=crypto.randomUUID(),b=crypto.randomUUID();
  const run=(request,now=before)=>downloadRoute(request,env,owner,now);
  for(const id of [a,a,b]) assert.equal((await run(start(id))).status,204);
  await run(start(a),before+1000);
  const {days}=await (await run(report,before+1000)).json();
  assert.equal(days.length,7);
  assert.deepEqual(days.slice(0,3),[{date:'2027-01-01',count:1},{date:'2026-12-31',count:2},{date:'2026-12-30',count:null}]);
  assert.equal(JSON.stringify(days).includes(a),false);
  assert.equal((await (await run(report,before+86401000)).json()).days[0].count,0);
});

test('empty days after first report stay zero and earlier history stays unknown',async()=>{
  const env=setup();
  await downloadRoute(report,env,owner,before);
  const {days}=await (await downloadRoute(report,env,owner,before+1000)).json();
  assert.deepEqual(days.map(d=>d.count),[0,0,null,null,null,null,null]);
});

test('only the verified owner can read, only the shop website can record',async()=>{
  const env=setup();
  assert.equal((await handlePhoto(report,env,async()=>{throw Error()})).status,401);
  assert.equal((await handlePhoto(report,env,async()=>({...await owner(),email_verified:false}))).status,403);
  assert.equal((await handlePhoto(report,env,async()=>({email_verified:true,email:'customer@example.com'}))).status,403);
  assert.equal((await handlePhoto(start(crypto.randomUUID(),'https://other.example'),env)).status,403);
  assert.equal((await handlePhoto(start('x'.repeat(36)),env)).status,400);
  assert.equal((await handlePhoto(start(crypto.randomUUID()),env)).status,204);
  assert.equal((await handlePhoto(report,env,owner)).status,200);
  env.ARCHIVE.list=async()=>{throw Error()};
  assert.equal((await handlePhoto(report,env,owner)).status,503);
});
