import React,{useEffect,useState} from 'react';
import {downloadDays} from '../downloads';

export default function AdminDownloads({user}) {
  const [rows,setRows] = useState(null);
  const [refresh,setRefresh] = useState(0);
  const [failed,setFailed] = useState(false);
  useEffect(()=>{
    const controller = new AbortController();
    setFailed(false);
    setRows(null);
    downloadDays(user,controller.signal)
      .then(days=>{if (!controller.signal.aborted) setRows(days);})
      .catch(()=>{if (!controller.signal.aborted) setFailed(true);});
    return ()=>controller.abort();
  },[user,refresh]);
  const peak = Math.max(1,...(rows || []).map(r=>r.count || 0));
  return <section className="my-6 max-w-3xl space-y-5 rounded-2xl border border-neutral-800 bg-neutral-950 p-5 text-white">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h2 className="text-xl font-bold">Website APK downloads</h2>
      <button type="button" className="outline-gold-btn" disabled={!rows&&!failed} onClick={()=>setRefresh(n=>n+1)}>Refresh</button>
    </div>
    <p className="text-sm text-neutral-300">One download start per browser each day (IST). Direct links and app updates are excluded. This does not measure installs.</p>
    {failed ? <p role="alert">Report unavailable. Please retry.</p> : !rows ? <p role="status">Loading report…</p> : <>
      <div className="grid grid-cols-2 gap-3">
        {['Today','Yesterday'].map((label,i)=><div key={label} className="rounded-xl bg-neutral-900 p-4">
          <p className="text-sm text-neutral-300">{label}</p>
          <p className="text-3xl font-bold text-[#D4AF37]">{rows[i].count ?? '—'}</p>
        </div>)}
      </div>
      <table className="w-full text-sm tabular-nums">
        <thead><tr className="text-left text-neutral-400"><th colSpan={2}>Last 7 days</th><th className="text-right">Browsers</th></tr></thead>
        <tbody>{rows.map(({date,count})=><tr key={date} className="border-b border-neutral-800">
          <th className="py-3 text-left font-normal">{date}</th>
          <td className="w-1/2 px-2"><div className="h-2 rounded bg-neutral-800"><div className="h-full rounded bg-[#D4AF37]" style={{width:100*(count||0)/peak+'%'}}/></div></td>
          <td className="text-right font-semibold">{count ?? '—'}</td>
        </tr>)}</tbody>
      </table>
      <p className="text-xs text-neutral-400">— No data before tracking began. A different browser or cleared site data may count again.</p>
    </>}
  </section>;
}
