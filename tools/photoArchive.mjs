// Local JSON only. Never connects to Firebase or follows a remote URL.
import {mkdirSync,readFileSync,writeFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {join} from 'node:path';
import {pathToFileURL} from 'node:url';
const sha = data => createHash('sha256').update(data).digest('hex');
export function archive(products, directory) {
  if (!Array.isArray(products) || !products.length) throw Error('Expected a non-empty product array');
  mkdirSync(directory,{mode:0o700});
  const manifest = [];
  for (const p of products) {
    if (typeof p.id !== 'string' || !p.id) throw Error('Missing product ID');
    const fields = {};
    for (const name of ['imageUrl','images','primaryImage','image','spinImages']) {
      if (!Object.hasOwn(p,name)) continue;
      const raw = JSON.stringify(p[name]);
      const key = sha(raw);
      const path = join(directory,key+'.json');
      try { writeFileSync(path,raw,{mode:0o600,flag:'wx'}); }
      catch (error) { if (error.code !== 'EEXIST') throw error; }
      if (sha(readFileSync(path)) !== key) throw Error('Backup verification failed');
      fields[name] = key;
    }
    manifest.push({id:p.id,fields});
  }
  const data = JSON.stringify(manifest);
  writeFileSync(join(directory,'manifest.json'),data,{mode:0o600,flag:'wx'});
  return sha(data);
}
export function restore(directory,checksum) {
  const data = readFileSync(join(directory,'manifest.json'));
  if (sha(data) !== checksum) throw Error('Manifest mismatch');
  return JSON.parse(data).map(({id,fields}) => ({id,...Object.fromEntries(Object.entries(fields).map(([name,key])=>{
    if (!/^[a-f0-9]{64}$/.test(key)) throw Error('Invalid archive key');
    const bytes = readFileSync(join(directory,key+'.json'));
    if (sha(bytes) !== key) throw Error('Photo backup mismatch');
    return [name, JSON.parse(bytes)];
  }))}));
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [mode,input,output,checksum] = process.argv.slice(2);
  if (mode === 'save') console.log(archive(JSON.parse(readFileSync(input)), output));
  else if (mode === 'restore') writeFileSync(output, JSON.stringify(restore(input,checksum)), {flag:'wx',mode:0o600});
  else throw Error('Use save or restore');
}
