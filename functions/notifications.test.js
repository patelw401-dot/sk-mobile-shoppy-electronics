const { test } = require('node:test');
const assert = require('node:assert/strict');
const { notifyStatusChange } = require('./notifications');

test('status transitions create one trusted notification; retries preserve read state', async () => {
  const saved = new Map();
  const db = { collection: () => ({ doc: uid => ({ collection: () => ({ doc: id => ({
    create: async value => { const key = `${uid}/${id}`; if (saved.has(key)) throw Object.assign(new Error(), {code: 6}); saved.set(key, value); }
  }) }) }) }) };
  const event = { id: 'event-1', time: '2026-01-01T00:00:00Z', params: {id: 'order-1'},
    data: { before: {data: () => ({orderStatus:'Pending'})}, after: {data: () => ({customerId:'customer', orderStatus:'Delivered'})} } };
  await notifyStatusChange(db, event, 'ORDER');
  assert.equal(saved.size, 1);
  const notification = [...saved.values()][0];
  assert.equal(notification.customerId, 'customer');
  assert.equal(notification.status, 'Delivered');
  notification.isRead = true;
  await notifyStatusChange(db, event, 'ORDER');
  assert.equal(saved.size, 1);
  assert.equal(notification.isRead, true);
  await notifyStatusChange(db, {...event, id:'event-2', data:{before:event.data.after, after:event.data.after}}, 'ORDER');
  assert.equal(saved.size, 1);
  await notifyStatusChange(db, {...event, id:'event-3', data:{before:{data:()=>undefined}, after:{data:()=>({customerId:'customer',repairStatus:'Requested'})}}}, 'REPAIR');
  assert.equal(saved.size, 2);
});
