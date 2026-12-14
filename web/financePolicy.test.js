import test from 'node:test';
import assert from 'node:assert/strict';
import {verifiedCapture,receivedOrder,cashReceipt,gatewayTotals} from './src/accountingPolicy.js';
import {financeEntryValid,financeTotals,recordedMargin,parsePaise} from './src/financePolicy.js';
test('verified gateway receipt is not cash or confirmed bank settlement',()=>{
 const o={id:'RZP-order',orderStatus:'Delivered',paymentStatus:'Paid',paymentMethod:'Razorpay Online',paymentGatewayRef:'pay_Abc123',paymentCollectedBy:'Razorpay',paymentCollectedAt:100,total:100,paidAmountPaise:10000};
 assert.equal(verifiedCapture(o),true);assert.equal(receivedOrder(o),true);assert.equal(cashReceipt(o),false);
 assert.equal(verifiedCapture({...o,testMode:true}),false);assert.equal(receivedOrder({...o,paidAmountPaise:1}),false);
 const r={...o,orderStatus:'Cancelled',paymentStatus:'Refunded',refundState:'processed',refundAmountPaise:10000};
 assert.equal(receivedOrder(r),false);
 assert.deepEqual(gatewayTotals([r,r],0,200),{capturedPaise:10000,refundedPaise:10000,unresolvedPaise:0});
 assert.equal(gatewayTotals([{...o,orderStatus:'Cancelled',paymentStatus:'Refund Required'}],0,200).unresolvedPaise,10000);
});
test('journal validates exact amounts and keeps bank deposits out of margin',()=>{
 const expense={kind:'EXPENSE',reference:'bill1',description:'Rent',amountPaise:20000,costPaise:0};
 const repair={kind:'REPAIR',reference:'booking1',description:'Repair',amountPaise:100000,costPaise:30000};
 const settlement={kind:'SETTLEMENT',reference:'sett1',description:'Bank credit',amountPaise:95000,costPaise:5000};
 assert.equal(parsePaise('12.34'),1234);assert.equal(parsePaise('-12'),-1);assert.equal(parsePaise('0.001'),-1);
 assert.equal(financeEntryValid({...expense,costPaise:1}),false);
 assert.equal(financeEntryValid({...repair,reference:'../bad'}),false);
 const t=financeTotals([expense,repair,settlement]);
 assert.deepEqual(t,{expenses:20000,repairReceipts:100000,repairCosts:30000,bankDeposits:95000,gatewayFees:5000});
 assert.equal(recordedMargin(t,100000),145000);
 assert.throws(()=>financeTotals([expense,expense]));
});
