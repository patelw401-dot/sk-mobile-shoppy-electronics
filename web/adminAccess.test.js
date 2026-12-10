import test from 'node:test';
import assert from 'node:assert/strict';
import { canOpenAdmin, STORE_OWNER_EMAIL } from './src/adminAccess.js';

test('only verified store owner can open admin navigation', () => {
  assert.equal(canOpenAdmin(null), false);
  assert.equal(canOpenAdmin({email:'customer@example.com',emailVerified:true}), false);
  assert.equal(canOpenAdmin({email:STORE_OWNER_EMAIL,emailVerified:false}), false);
  assert.equal(canOpenAdmin({email:STORE_OWNER_EMAIL,displayName:'Owner'}), false);
  assert.equal(canOpenAdmin({email:'customer@example.com',emailVerified:true,admin:true}), false);
  assert.equal(canOpenAdmin({email:'patelw401@gmail.com',emailVerified:true}), false);
  assert.equal(canOpenAdmin({email:STORE_OWNER_EMAIL,emailVerified:true}), true);
});
