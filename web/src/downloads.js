const base = 'https://sk-mobile-photos.patelw401.workers.dev/downloads';

let inMemory;
export function recordDownload(now = Date.now()) {
  try {
    const date = new Date(now + 330 * 60000).toISOString().slice(0,10);
    const key = 'skm-download-day';
    let saved = inMemory;
    try { saved = JSON.parse(localStorage.getItem(key)) || inMemory; } catch {}
    if (saved?.date === date && saved.sent) return;
    const id = saved?.date === date && saved.id || crypto.randomUUID();
    inMemory = {date,id};
    try { localStorage.setItem(key,JSON.stringify(inMemory)); } catch {}
    // Keep the original APK link usable even if storage or analytics fails.
    fetch(base+'/start',{method:'POST',body:id,keepalive:true,credentials:'omit',referrerPolicy:'no-referrer'})
      .then(response=>{
        if (response.ok && inMemory?.id === id) inMemory.sent = true;
        if (response.ok && JSON.parse(localStorage.getItem(key))?.id === id)
          localStorage.setItem(key,JSON.stringify({date,id,sent:true}));
      }).catch(()=>{});
  } catch {}
}

export async function downloadDays(user, signal) {
  const response = await fetch(base+'/report',{
    headers:{Authorization:'Bearer '+await user.getIdToken()},signal,redirect:'error',cache:'no-store'
  });
  if (!response.ok) throw Error('Report unavailable');
  const {days} = await response.json();
  if (!Array.isArray(days) || days.length!==7 ||
      days.some(row=>!/^\d{4}-\d{2}-\d{2}$/.test(row.date) ||
        !(row.count===null || Number.isSafeInteger(row.count) && row.count>=0))) throw Error('Invalid report');
  return days;
}
