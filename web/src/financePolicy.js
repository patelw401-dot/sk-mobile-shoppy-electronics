const MAX=214748364700;
export function financeEntryValid(e) {
 return ['EXPENSE','REPAIR','SETTLEMENT'].includes(e.kind) && /^[A-Za-z0-9_-]{1,100}$/.test(e.reference) &&
 typeof e.description==='string' && e.description.trim().length>0 && e.description.length<=200 &&
 [e.amountPaise,e.costPaise].every(n=>Number.isSafeInteger(n)&&n>=0&&n<=MAX) &&
 (e.kind!=='EXPENSE'||(e.amountPaise>0&&e.costPaise===0)) && (e.kind!=='SETTLEMENT'||e.amountPaise>0);
}
export function financeTotals(entries) {
 const seen=new Set(), t={expenses:0,repairReceipts:0,repairCosts:0,bankDeposits:0,gatewayFees:0};
 for(const e of entries){
  const id=e.kind+'-'+e.reference;
  if(!financeEntryValid(e)||seen.has(id)||(e.id!==undefined&&e.id!==id))throw Error('Invalid journal entry');
  seen.add(id);
  if(e.kind==='EXPENSE')t.expenses+=e.amountPaise;
  if(e.kind==='REPAIR'){t.repairReceipts+=e.amountPaise;t.repairCosts+=e.costPaise;}
  if(e.kind==='SETTLEMENT'){t.bankDeposits+=e.amountPaise;t.gatewayFees+=e.costPaise;}
 }
 if(!Object.values(t).every(Number.isSafeInteger))throw Error('Journal total exceeds safe range');
 return t;
}
export function recordedMargin(t,gross){return gross+t.repairReceipts-t.repairCosts-t.expenses-t.gatewayFees;}
export function parsePaise(raw){
 if(!/^\d+(\.\d{1,2})?$/.test(raw.trim()))return -1;
 const [w,f='']=raw.trim().split('.'),n=Number(w)*100+Number(f.padEnd(2,'0'));
 return Number.isSafeInteger(n)&&n>=0&&n<=MAX?n:-1;
}
