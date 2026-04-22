import React from 'react';
import { useQuery } from '@tanstack/react-query';
import axios from 'axios';
import { API_BASE } from '../App';

export default function MarketStatusBanner() {
  const { data } = useQuery({
    queryKey: ['market-status'],
    queryFn: () => axios.get(`${API_BASE}/api/market/status`).then(r => r.data),
    refetchInterval: 30_000,
  });

  const now = new Date().toLocaleTimeString('en-IN', {
    timeZone: 'Asia/Kolkata', hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false,
  });

  const isOpen = data?.isOpen;
  const isPreOpen = data?.isPreOpen;
  const session = data?.session || 'CLOSED';

  const color = isOpen ? '#10b981' : isPreOpen ? '#f59e0b' : '#71717a';
  const label = isOpen ? 'Market Open' : isPreOpen ? 'Pre-Open Session' : 'Market Closed';
  const bgColor = isOpen ? 'rgba(16,185,129,0.08)' : isPreOpen ? 'rgba(245,158,11,0.08)' : 'rgba(113,113,122,0.08)';

  return (
    <div style={{borderBottom:'1px solid #27272a', background:bgColor, padding:'4px 20px'}}>
      <div style={{maxWidth:1100, margin:'0 auto', display:'flex', alignItems:'center', justifyContent:'space-between'}}>
        <div style={{display:'flex', alignItems:'center', gap:8}}>
          <span style={{
            width:7, height:7, borderRadius:'50%', background:color, display:'inline-block',
            boxShadow: isOpen ? `0 0 0 2px ${color}33` : 'none',
          }} />
          <span style={{fontSize:12, fontWeight:500, color}}>{label}</span>
          {isOpen && <span style={{fontSize:12, color:'#71717a'}}>— polling every 60s</span>}
        </div>
        <span style={{fontSize:11, color:'#52525b'}}>{now} IST</span>
      </div>
    </div>
  );
}