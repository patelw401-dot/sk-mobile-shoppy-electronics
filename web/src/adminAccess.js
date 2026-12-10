// Mirror the existing verified owner-only Firestore and Worker authorization.
export const STORE_OWNER_EMAIL = 'skmobileshoppyandelectronics@gmail.com';
export function canOpenAdmin(user) {
  return Boolean(user?.emailVerified === true && user.email === STORE_OWNER_EMAIL);
}
