const crypto = require('node:crypto');
const fs = require('node:fs');
const key = crypto.randomBytes(32);
const iv = crypto.randomBytes(12);
const cipher = crypto.createCipheriv('aes-256-gcm', key, iv);
const encrypted = Buffer.concat([cipher.update(fs.readFileSync(process.argv[2])), cipher.final()]);
const wrapped = crypto.publicEncrypt({
  key: fs.readFileSync('.github/play-candidate/public.pem'),
  oaepHash: 'sha256',
}, key);
if (wrapped.length !== 384) throw new Error('Unexpected public key length');
fs.writeFileSync(process.argv[3], Buffer.concat([wrapped, iv, cipher.getAuthTag(), encrypted]));
