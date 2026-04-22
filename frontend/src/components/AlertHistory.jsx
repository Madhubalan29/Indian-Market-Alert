import React, { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import axios from 'axios';
import { API_BASE, USER_ID } from '../App';

const RULE_LABELS = { PRICE_ABOVE:'Price Above', PRICE_BELOW:'Price Below', PERCENT_CHANGE_UP:'% Up', PERCENT_CHANGE_DOWN:'% Down', CIRCUIT_HIT_UPPER:'Upper Circuit', CIRCUIT_HIT_LOWER:'Lower Circuit', BULK_DEAL:'Bulk Deal', HIGH_52W:'52W High', LOW_52W:'52W Low', EXPIRY_REMINDER:'F&O Expiry', INDEX_MOVE_UP:'Index Up', INDEX_MOVE_DOWN:'Index Down' };
const EMOJIS = { PRICE_ABOVE:'📈', PRICE_BELOW:'📉', PERCENT_CHANGE_UP:'📈', PERCENT_CHANGE_DOWN:'📉', CIRCUIT_HIT_UPPER:'⚡', CIRCUIT_HIT_LOWER:'🔴', BULK_DEAL:'💼', HIGH_52W:'🚀', LOW_52W:'📉', EXPIRY_REMINDER:'📅', INDEX_MOVE_UP:'📊', INDEX_MOVE_DOWN:'📊' };
const card = { background:'#18181b', border:'1px solid #27272a', borderRadius:12 };

export default function AlertHistory() {
  const [search, setSearch] = useState('');
  const [filterType, setFilterType] = useState('ALL');
  const [hours, setHours] = useState(24);

  const { data: history, isLoading } = useQuery({
    queryKey: ['history', USER_ID, hours],
    queryFn: () => axios.get(`${API_BASE}/api/history?userId=${USER_ID}&hours=${hours}`).then(r => r.data),
  });

  const filtered = (history || []).filter(h =>
    (filterType === 'ALL' || h.ruleType === filterType) &&
    (!search || h.symbol.toLowerCase().includes(search.toLowerCase()) || h.message.toLowerCase().includes(search.toLowerCase()))
  );

  const grouped = filtered.reduce((acc, alert) => {
    const day = new Date(alert.triggeredAt).toLocaleDateString('en-IN', { weekday:'long', day:'numeric', month:'long', timeZone:'Asia/Kolkata' });
    if (!acc[day]) acc[day] = [];
    acc[day].push(alert);
    return acc;
  }, {});

  const inp = { background:'#27272a', border:'1px solid #3f3f46', borderRadius:8, padding:'8px 12px', color:'#f4f4f5', outline:'none' };

  return (
    <div style={{display:'flex', flexDirection:'column', gap:16}}>
      <div style={{display:'flex', justifyContent:'space-between', alignItems:'center'}}>
        <h1 style={{fontSize:18, fontWeight:600}}>Alert History</h1>
        <div style={{display:'flex', gap:4}}>
          {[24, 72, 168].map(h => (
            <button key={h} onClick={() => setHours(h)}
              style={{padding:'6px 14px', borderRadius:8, border:'1px solid', fontSize:12, cursor:'pointer',
                background: hours===h ? '#27272a' : 'transparent',
                borderColor: hours===h ? '#3f3f46' : '#27272a',
                color: hours===h ? '#f4f4f5' : '#71717a'}}>
              {h===24?'24h':h===72?'3d':'7d'}
            </button>
          ))}
        </div>
      </div>

      {/* Search + filter */}
      <div style={{display:'flex', gap:8}}>
        <input style={{...inp, flex:1}} type="text" value={search} onChange={e=>setSearch(e.target.value)} placeholder="Search symbol or message…" />
        <select style={{...inp, width:'auto'}} value={filterType} onChange={e=>setFilterType(e.target.value)}>
          <option value="ALL">All types</option>
          {Object.entries(RULE_LABELS).map(([v,l]) => <option key={v} value={v}>{l}</option>)}
        </select>
      </div>

      <p style={{fontSize:12, color:'#52525b'}}>{filtered.length} alert{filtered.length!==1?'s':''} · last {hours===168?'7 days':`${hours}h`}</p>

      {isLoading && <p style={{color:'#71717a', fontSize:13}}>Loading history…</p>}
      {!isLoading && filtered.length===0 && (
        <div style={{textAlign:'center', padding:'60px 20px', color:'#52525b'}}>
          <div style={{fontSize:32, marginBottom:8}}>📋</div>
          <p style={{fontSize:13}}>No alerts in this period</p>
        </div>
      )}

      {Object.entries(grouped).map(([day, alerts]) => (
        <div key={day}>
          <p style={{fontSize:11, color:'#52525b', textTransform:'uppercase', letterSpacing:'0.06em', fontWeight:500, marginBottom:8}}>{day}</p>
          <div style={card}>
            {alerts.map((alert, i) => (
              <div key={alert.id} style={{padding:'12px 20px', borderBottom: i<alerts.length-1 ? '1px solid #1f1f23' : 'none', display:'flex', alignItems:'flex-start', gap:12}}>
                <span style={{fontSize:18, flexShrink:0}}>{EMOJIS[alert.ruleType]||'📊'}</span>
                <div style={{flex:1, minWidth:0}}>
                  <div style={{display:'flex', gap:8, alignItems:'center', marginBottom:3}}>
                    <span style={{fontSize:13, fontWeight:500}}>{alert.symbol}</span>
                    <span style={{fontSize:10, padding:'2px 8px', background:'#27272a', color:'#a1a1aa', borderRadius:20}}>{RULE_LABELS[alert.ruleType]||alert.ruleType}</span>
                  </div>
                  <p style={{fontSize:12, color:'#71717a', overflow:'hidden', textOverflow:'ellipsis', whiteSpace:'nowrap'}}>{alert.message}</p>
                  {alert.triggeredValue && <p style={{fontSize:11, color:'#52525b', marginTop:2}}>Value: {parseFloat(alert.triggeredValue).toFixed(2)}{alert.thresholdValue && ` · Threshold: ${parseFloat(alert.thresholdValue).toFixed(2)}`}</p>}
                </div>
                <span style={{fontSize:11, color:'#52525b', whiteSpace:'nowrap', flexShrink:0}}>
                  {new Date(alert.triggeredAt).toLocaleTimeString('en-IN', {hour:'2-digit', minute:'2-digit', timeZone:'Asia/Kolkata'})}
                </span>
              </div>
            ))}
          </div>
        </div>
      ))}
    </div>
  );
}