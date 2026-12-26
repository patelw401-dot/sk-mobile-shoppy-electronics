import test from 'node:test';
import assert from 'node:assert/strict';
import {indianPhone,phoneError} from './src/phoneLogin.js';
test('Indian phone login accepts ten digits or explicit +91 without duplicating the prefix',()=>{
  for(const n of ['9876543210','+91 98765 43210','09876543210'])assert.equal(indianPhone(n),'+919876543210');
  for(const n of ['','0000000000','1234567890','919876543','xx9876543210','+449876543210'])assert.equal(indianPhone(n),null);
});
test('OTP errors guide customers without leaking codes or provider details',()=>{
  assert.match(phoneError('auth/invalid-verification-code'),/Incorrect/);
  assert.match(phoneError('auth/code-expired'),/expired/);
  assert.match(phoneError('auth/billing-not-enabled'),/Google or email/);
});
