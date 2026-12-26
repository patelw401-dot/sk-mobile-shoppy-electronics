export function indianPhone(input) {
  const clean = input.trim().replace(/[ ()-]/g, '');
  const match = /^(?:[+]?91|0)?([6-9][0-9]{9})$/.exec(clean);
  return match ? '+91' + match[1] : null;
}

export function phoneError(code) {
  switch (code) {
    case 'auth/invalid-phone-number': return 'Enter a valid 10-digit Indian mobile number.';
    case 'auth/invalid-verification-code': return 'Incorrect OTP. Please try again.';
    case 'auth/code-expired':
    case 'auth/session-expired': return 'OTP expired. Request another code.';
    case 'auth/too-many-requests': return 'Too many attempts. Please wait before trying again.';
    case 'auth/network-request-failed': return 'Check your connection and try again.';
    case 'auth/captcha-check-failed': return 'Please complete the reCAPTCHA check again.';
    default: return 'SMS login is unavailable. Please use Google or email.';
  }
}
