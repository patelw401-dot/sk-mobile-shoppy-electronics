const { createHash } = require('node:crypto');

// One immutable notification per event. Retries must not reset read state.
async function notifyStatusChange(db, event, type) {
  const before = event.data?.before?.data();
  const after = event.data?.after?.data();
  if (!after) return;
  const statusOf = data => type === 'ORDER'
    ? (data?.orderStatus || data?.status) : data?.repairStatus;
  const status = statusOf(after);
  if (typeof status !== 'string' || !status.trim() || statusOf(before) === status) return;
  const uid = after.customerId;
  if (typeof uid !== 'string' || !uid || uid.includes('/')) return;
  const refId = event.params.id;
  const id = createHash('sha256').update(`${type}:${event.id}`).digest('hex');
  const label = type === 'ORDER' ? 'Order' : 'Repair';
  const notification = {
    id, customerId: uid, type, referenceId: refId, status,
    title: `${label} Update: ${status}`,
    message: `${label} (${refId}) status updated to ${status}.`,
    timestamp: Date.parse(event.time) || Date.now(), isRead: false
  };
  try {
    await db.collection('customers').doc(uid).collection('notifications').doc(id).create(notification);
  } catch (error) {
    if (error.code !== 6 && error.code !== 'already-exists') throw error;
  }
}

module.exports = { notifyStatusChange };
