import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { BarChart, Bar, XAxis, YAxis, Tooltip, ResponsiveContainer, Cell } from 'recharts';
import axios from 'axios';
import { API_BASE, USER_ID } from '../App';

const card = {
  background:'#18181b', border:'1px solid #27272a', borderRadius:12, padding:'16px 20px',
};

const RULE_LABELS = {
  PRICE_ABOVE:'Price Above', PRICE_BELOW:'Price Below',
  PERCENT_CHANGE_UP:'% Up', PERCENT_CHANGE_DOWN:'% Down',
  CIRCUIT_HIT_UPPER:'Upper Circuit', CIRCUIT_HIT_LOWER:'Lower Circuit',
  BULK_DEAL:'Bulk Deal', HIGH_52W:'52W High', LOW_52W:'52W Low',
  EXPIRY_REMINDER:'F&O Expiry', INDEX_MOVE_UP:'Index Up', INDEX_MOVE_DOWN:'Index Down',
};
const EMOJIS = {
  PRICE_ABOVE:'📈', PRICE_BELOW:'📉', PERCENT_CHANGE_UP:'📈', PERCENT_CHANGE_DOWN:'📉',
  CIRCUIT_HIT_UPPER:'⚡', CIRCUIT_HIT_LOWER:'🔴', BULK_DEAL:'💼',
  HIGH_52W:'🚀', LOW_52W:'📉', EXPIRY_REMINDER:'📅', INDEX_MOVE_UP:'📊', INDEX_MOVE_DOWN:'📊',
};

function StatCard({ label, value, sub, emoji, accent }) {
  return (
    <div style={{...card}}>
      <div style={{display:'flex', justifyContent:'space-between', alignItems:'flex-start', marginBottom:10}}>
        <span style={{fontSize:11, color:'#71717a', textTransform:'uppercase', letterSpacing:'0.06em', fontWeight:500}}>{label}</span>
        <span style={{fontSize:18, padding:'4px 8px', background:accent+'1a', borderRadius:6}}>{emoji}</span>
      </div>
      <div style={{fontSize:28, fontWeight:600, color:'#f4f4f5', letterSpacing:'-0.02em'}}>{value ?? '—'}</div>
      {sub && <div style={{fontSize:12, color:'#71717a', marginTop:4}}>{sub}</div>}
    </div>
  );
}

export default function Dashboard() {
  const { data: stats } = useQuery({
    queryKey: ['stats', USER_ID],
    queryFn: () => axios.get(`${API_BASE}/api/stats?userId=${USER_ID}`).then(r => r.data),
  });
  const { data: history } = useQuery({
    queryKey: ['history', USER_ID, 168],
    queryFn: () => axios.get(`${API_BASE}/api/history?userId=${USER_ID}&hours=168`).then(r => r.data),
  });
  const { data: rules } = useQuery({
    queryKey: ['rules', USER_ID],
    queryFn: () => axios.get(`${API_BASE}/api/rules?userId=${USER_ID}`).then(r => r.data),
  });

  const chartData = React.useMemo(() => {
    const days = {};
    for (let i = 6; i >= 0; i--) {
      const d = new Date(); d.setDate(d.getDate() - i);
      days[d.toLocaleDateString('en-IN', { day:'2-digit', month:'short' })] = 0;
    }
    (history || []).forEach(h => {
      const key = new Date(h.triggeredAt).toLocaleDateString('en-IN', { day:'2-digit', month:'short' });
      if (key in days) days[key]++;
    });
    return Object.entries(days).map(([date, count]) => ({ date, count }));
  }, [history]);

  const ruleBreakdown = React.useMemo(() => {
    const counts = {};
    (rules || []).filter(r => r.isActive).forEach(r => {
      const label = RULE_LABELS[r.ruleType] || r.ruleType;
      counts[label] = (counts[label] || 0) + 1;
    });
    return Object.entries(counts).sort((a,b) => b[1]-a[1]);
  }, [rules]);

  return (
    <div style={{display:'flex', flexDirection:'column', gap:20}}>
      {/* Stats */}
      <div style={{display:'grid', gridTemplateColumns:'repeat(auto-fit, minmax(200px, 1fr))', gap:12}}>
        <StatCard label="Active Rules"   value={stats?.activeRules}     sub="monitoring right now"  emoji="🔔" accent="#10b981" />
        <StatCard label="Alerts Today"   value={stats?.alertsLast24h}   sub="last 24 hours"         emoji="⚡" accent="#f59e0b" />
        <StatCard label="This Week"      value={stats?.alertsLast7d}    sub="last 7 days"           emoji="📈" accent="#3b82f6" />
        <StatCard label="This Hour"      value={stats?.currentHourCount} sub="of 10 max per hour"   emoji="⏱" accent="#ef4444" />
      </div>

      {/* Charts */}
      <div style={{display:'grid', gridTemplateColumns:'2fr 1fr', gap:12}}>
        <div style={card}>
          <div style={{fontSize:13, fontWeight:500, color:'#d4d4d8', marginBottom:16}}>Alerts — last 7 days</div>
          <ResponsiveContainer width="100%" height={180}>
            <BarChart data={chartData} barSize={28}>
              <XAxis dataKey="date" tick={{fill:'#71717a', fontSize:11}} axisLine={false} tickLine={false} />
              <YAxis tick={{fill:'#71717a', fontSize:11}} axisLine={false} tickLine={false} allowDecimals={false} width={24} />
              <Tooltip contentStyle={{background:'#18181b', border:'1px solid #3f3f46', borderRadius:8, fontSize:12, color:'#e4e4e7'}} cursor={{fill:'#27272a'}} />
              <Bar dataKey="count" radius={[4,4,0,0]}>
                {chartData.map((_,i) => <Cell key={i} fill={i===chartData.length-1?'#10b981':'#3f3f46'} />)}
              </Bar>
            </BarChart>
          </ResponsiveContainer>
        </div>
        <div style={card}>
          <div style={{fontSize:13, fontWeight:500, color:'#d4d4d8', marginBottom:16}}>Active rule types</div>
          {ruleBreakdown.length === 0
            ? <p style={{fontSize:12, color:'#52525b'}}>No active rules yet</p>
            : ruleBreakdown.map(([name, count], i) => (
              <div key={name} style={{display:'flex', alignItems:'center', gap:10, marginBottom:8}}>
                <div style={{width:8, height:8, borderRadius:'50%', background:['#10b981','#3b82f6','#f59e0b','#ef4444','#8b5cf6'][i%5], flexShrink:0}} />
                <span style={{flex:1, fontSize:12, color:'#a1a1aa', overflow:'hidden', textOverflow:'ellipsis', whiteSpace:'nowrap'}}>{name}</span>
                <span style={{fontSize:12, color:'#71717a'}}>{count}</span>
              </div>
            ))
          }
        </div>
      </div>

      {/* Recent alerts */}
      <div style={{...card, padding:0, overflow:'hidden'}}>
        <div style={{padding:'14px 20px', borderBottom:'1px solid #27272a'}}>
          <span style={{fontSize:13, fontWeight:500, color:'#d4d4d8'}}>Recent alerts</span>
        </div>
        {(!history || history.length === 0)
          ? <div style={{padding:'40px 20px', textAlign:'center', color:'#52525b', fontSize:13}}>No alerts yet — create rules to get started</div>
          : history.slice(0,10).map((alert, i) => (
            <div key={alert.id} style={{padding:'12px 20px', borderBottom: i < Math.min(history.length,10)-1 ? '1px solid #1f1f23' : 'none', display:'flex', alignItems:'flex-start', gap:12}}>
              <span style={{fontSize:18, flexShrink:0, marginTop:1}}>{EMOJIS[alert.ruleType] || '📊'}</span>
              <div style={{flex:1, minWidth:0}}>
                <div style={{display:'flex', alignItems:'center', gap:8, marginBottom:3}}>
                  <span style={{fontSize:13, fontWeight:500}}>{alert.symbol}</span>
                  <span style={{fontSize:10, padding:'2px 8px', background:'#27272a', color:'#a1a1aa', borderRadius:20}}>
                    {RULE_LABELS[alert.ruleType] || alert.ruleType}
                  </span>
                </div>
                <p style={{fontSize:12, color:'#71717a', overflow:'hidden', textOverflow:'ellipsis', whiteSpace:'nowrap'}}>{alert.message}</p>
              </div>
              <span style={{fontSize:11, color:'#52525b', whiteSpace:'nowrap', flexShrink:0}}>
                {new Date(alert.triggeredAt).toLocaleTimeString('en-IN', {hour:'2-digit', minute:'2-digit', timeZone:'Asia/Kolkata'})}
              </span>
            </div>
          ))
        }
      </div>
    </div>
  );
}