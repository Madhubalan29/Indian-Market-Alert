import React, { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import axios from 'axios';
import { API_BASE, USER_ID } from '../App';

const RULE_TYPES = [
  { value:'PRICE_ABOVE',         label:'Price above ₹',         hasThreshold:true,  unit:'₹', desc:'Alert when price crosses above your target' },
  { value:'PRICE_BELOW',         label:'Price below ₹',         hasThreshold:true,  unit:'₹', desc:'Alert when price drops below your level' },
  { value:'PERCENT_CHANGE_UP',   label:'% change up (today)',   hasThreshold:true,  unit:'%', desc:'Alert when stock is up X% from prev close' },
  { value:'PERCENT_CHANGE_DOWN', label:'% change down (today)', hasThreshold:true,  unit:'%', desc:'Alert when stock is down X% from prev close' },
  { value:'CIRCUIT_HIT_UPPER',   label:'Upper circuit hit',     hasThreshold:false, unit:null, desc:'Alert when stock hits upper circuit breaker' },
  { value:'CIRCUIT_HIT_LOWER',   label:'Lower circuit hit',     hasThreshold:false, unit:null, desc:'Alert when stock hits lower circuit breaker' },
  { value:'BULK_DEAL',           label:'Bulk / block deal',     hasThreshold:false, unit:null, desc:'Alert on any bulk or block deal' },
  { value:'HIGH_52W',            label:'52-week high breach',   hasThreshold:false, unit:null, desc:'Alert when stock makes a new 52-week high' },
  { value:'LOW_52W',             label:'52-week low breach',    hasThreshold:false, unit:null, desc:'Alert when stock makes a new 52-week low' },
  { value:'EXPIRY_REMINDER',     label:'F&O expiry reminder',   hasThreshold:false, unit:null, desc:'Alert 24h, 2h, 30min before F&O expiry' },
  { value:'INDEX_MOVE_UP',       label:'Index up by %',         hasThreshold:true,  unit:'%', desc:'Alert when Nifty/BankNifty moves up by X%' },
  { value:'INDEX_MOVE_DOWN',     label:'Index down by %',       hasThreshold:true,  unit:'%', desc:'Alert when Nifty/BankNifty moves down by X%' },
];
const SYMBOLS = ['RELIANCE.NS','TCS.NS','INFY.NS','HDFCBANK.NS','ICICIBANK.NS','SBIN.NS','BHARTIARTL.NS','BAJFINANCE.NS','WIPRO.NS','ZOMATO.NS','NIFTY50','BANKNIFTY'];
const TYPE_COLORS = { PRICE_ABOVE:'#10b981', PRICE_BELOW:'#ef4444', PERCENT_CHANGE_UP:'#10b981', PERCENT_CHANGE_DOWN:'#ef4444', CIRCUIT_HIT_UPPER:'#f59e0b', CIRCUIT_HIT_LOWER:'#ef4444', BULK_DEAL:'#3b82f6', HIGH_52W:'#10b981', LOW_52W:'#ef4444', EXPIRY_REMINDER:'#8b5cf6', INDEX_MOVE_UP:'#10b981', INDEX_MOVE_DOWN:'#ef4444' };

const inp = { background:'#27272a', border:'1px solid #3f3f46', borderRadius:8, padding:'8px 12px', color:'#f4f4f5', width:'100%', outline:'none' };
const card = { background:'#18181b', border:'1px solid #27272a', borderRadius:12, padding:'20px' };

export default function AlertRuleBuilder() {
  const qc = useQueryClient();
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({ symbol:'', ruleType:'PRICE_ABOVE', thresholdValue:'', isRecurring:true, dedupWindowMinutes:60 });

  const { data: rules, isLoading } = useQuery({
    queryKey: ['rules', USER_ID],
    queryFn: () => axios.get(`${API_BASE}/api/rules?userId=${USER_ID}`).then(r => r.data),
  });
  const createMutation = useMutation({
    mutationFn: d => axios.post(`${API_BASE}/api/rules`, d),
    onSuccess: () => { qc.invalidateQueries(['rules']); setShowForm(false); setForm({ symbol:'', ruleType:'PRICE_ABOVE', thresholdValue:'', isRecurring:true, dedupWindowMinutes:60 }); },
  });
  const toggleMutation = useMutation({
    mutationFn: ({id, isActive}) => axios.put(`${API_BASE}/api/rules/${id}`, { isActive }),
    onSuccess: () => qc.invalidateQueries(['rules']),
  });
  const deleteMutation = useMutation({
    mutationFn: id => axios.delete(`${API_BASE}/api/rules/${id}`),
    onSuccess: () => qc.invalidateQueries(['rules']),
  });

  const rt = RULE_TYPES.find(r => r.value === form.ruleType);

  const handleSubmit = (e) => {
    e.preventDefault();
    createMutation.mutate({ userId:USER_ID, symbol:form.symbol.toUpperCase(), ruleType:form.ruleType, thresholdValue: rt?.hasThreshold ? parseFloat(form.thresholdValue) : null, isRecurring:form.isRecurring, dedupWindowMinutes:parseInt(form.dedupWindowMinutes) });
  };

  return (
    <div style={{display:'flex', flexDirection:'column', gap:16}}>
      {/* Header */}
      <div style={{display:'flex', justifyContent:'space-between', alignItems:'center'}}>
        <div>
          <h1 style={{fontSize:18, fontWeight:600, marginBottom:4}}>Alert Rules</h1>
          <p style={{fontSize:12, color:'#71717a'}}>{(rules||[]).filter(r=>r.isActive).length} active · {(rules||[]).filter(r=>!r.isActive).length} paused</p>
        </div>
        <button onClick={() => setShowForm(!showForm)}
          style={{display:'flex', alignItems:'center', gap:6, padding:'8px 16px', background:'#10b981', color:'#09090b', border:'none', borderRadius:8, fontWeight:600, fontSize:13}}>
          + New Rule
        </button>
      </div>

      {/* Create form */}
      {showForm && (
        <div style={{...card, border:'1px solid #3f3f46'}}>
          <h2 style={{fontSize:14, fontWeight:500, marginBottom:16, color:'#d4d4d8'}}>Create alert rule</h2>
          <form onSubmit={handleSubmit}>
            <div style={{marginBottom:14}}>
              <label style={{fontSize:12, color:'#a1a1aa', display:'block', marginBottom:6}}>Stock symbol</label>
              <input style={inp} type="text" value={form.symbol} onChange={e => setForm(f=>({...f, symbol:e.target.value}))} placeholder="e.g. RELIANCE.NS" required />
              <div style={{display:'flex', flexWrap:'wrap', gap:6, marginTop:8}}>
                {SYMBOLS.map(sym => (
                  <button key={sym} type="button" onClick={() => setForm(f=>({...f, symbol:sym}))}
                    style={{fontSize:11, padding:'3px 10px', borderRadius:20, border:'1px solid', cursor:'pointer',
                      background: form.symbol===sym ? '#10b98122' : '#27272a',
                      borderColor: form.symbol===sym ? '#10b981' : '#3f3f46',
                      color: form.symbol===sym ? '#10b981' : '#a1a1aa'}}>
                    {sym}
                  </button>
                ))}
              </div>
            </div>
            <div style={{marginBottom:14}}>
              <label style={{fontSize:12, color:'#a1a1aa', display:'block', marginBottom:6}}>Rule type</label>
              <select style={inp} value={form.ruleType} onChange={e => setForm(f=>({...f, ruleType:e.target.value, thresholdValue:''}))}>
                {RULE_TYPES.map(r => <option key={r.value} value={r.value}>{r.label}</option>)}
              </select>
              {rt && <p style={{fontSize:11, color:'#52525b', marginTop:4}}>{rt.desc}</p>}
            </div>
            {rt?.hasThreshold && (
              <div style={{marginBottom:14}}>
                <label style={{fontSize:12, color:'#a1a1aa', display:'block', marginBottom:6}}>Threshold ({rt.unit})</label>
                <input style={inp} type="number" value={form.thresholdValue} onChange={e => setForm(f=>({...f, thresholdValue:e.target.value}))} step={rt.unit==='%'?'0.1':'0.01'} min="0" required placeholder={rt.unit==='%'?'e.g. 2.5':'e.g. 2800'} />
              </div>
            )}
            <div style={{display:'flex', gap:16, alignItems:'center', marginBottom:16}}>
              <div>
                <label style={{fontSize:12, color:'#a1a1aa', display:'block', marginBottom:6}}>Dedup window</label>
                <select style={{...inp, width:'auto'}} value={form.dedupWindowMinutes} onChange={e => setForm(f=>({...f, dedupWindowMinutes:e.target.value}))}>
                  <option value="15">15 min</option><option value="30">30 min</option>
                  <option value="60">1 hour</option><option value="240">4 hours</option><option value="1440">1 day</option>
                </select>
              </div>
              <label style={{display:'flex', alignItems:'center', gap:8, cursor:'pointer', fontSize:13, color:'#a1a1aa', marginTop:18}}>
                <input type="checkbox" checked={form.isRecurring} onChange={e => setForm(f=>({...f, isRecurring:e.target.checked}))} style={{accentColor:'#10b981', width:15, height:15}} />
                Recurring
              </label>
            </div>
            <div style={{display:'flex', gap:8}}>
              <button type="submit" disabled={createMutation.isPending}
                style={{padding:'8px 20px', background:'#10b981', color:'#09090b', border:'none', borderRadius:8, fontWeight:600, fontSize:13, opacity:createMutation.isPending?0.6:1}}>
                {createMutation.isPending ? 'Creating…' : 'Create Rule'}
              </button>
              <button type="button" onClick={() => setShowForm(false)}
                style={{padding:'8px 16px', background:'#27272a', color:'#a1a1aa', border:'1px solid #3f3f46', borderRadius:8, fontSize:13}}>
                Cancel
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Rules list */}
      {isLoading && <p style={{color:'#71717a', fontSize:13}}>Loading rules…</p>}
      {!isLoading && (!rules || rules.length === 0) && (
        <div style={{textAlign:'center', padding:'60px 20px', color:'#52525b'}}>
          <div style={{fontSize:40, marginBottom:12}}>🔔</div>
          <p style={{fontSize:14}}>No alert rules yet</p>
          <p style={{fontSize:12, marginTop:4}}>Create your first rule to start monitoring</p>
        </div>
      )}
      <div style={{display:'flex', flexDirection:'column', gap:8}}>
        {(rules||[]).map(rule => {
          const ruleType = RULE_TYPES.find(r => r.value === rule.ruleType);
          const color = TYPE_COLORS[rule.ruleType] || '#71717a';
          return (
            <div key={rule.id} style={{...card, display:'flex', alignItems:'center', gap:16, opacity: rule.isActive ? 1 : 0.5}}>
              <div style={{flex:1, minWidth:0}}>
                <div style={{display:'flex', alignItems:'center', gap:8, marginBottom:4}}>
                  <span style={{fontSize:14, fontWeight:500}}>{rule.symbol}</span>
                  <span style={{fontSize:10, padding:'2px 10px', borderRadius:20, border:'1px solid', background:color+'1a', borderColor:color+'44', color}}>
                    {ruleType?.label || rule.ruleType}
                  </span>
                  {!rule.isRecurring && <span style={{fontSize:10, padding:'2px 8px', borderRadius:20, background:'#27272a', color:'#71717a', border:'1px solid #3f3f46'}}>One-shot</span>}
                </div>
                <div style={{display:'flex', gap:16, fontSize:11, color:'#52525b'}}>
                  {rule.thresholdValue && <span>Threshold: {ruleType?.unit==='%' ? `${rule.thresholdValue}%` : `₹${rule.thresholdValue}`}</span>}
                  <span>Dedup: {rule.dedupWindowMinutes}min</span>
                  {rule.lastTriggeredAt && <span>Last fired: {new Date(rule.lastTriggeredAt).toLocaleDateString('en-IN')}</span>}
                </div>
              </div>
              <div style={{display:'flex', gap:8, flexShrink:0}}>
                <button onClick={() => toggleMutation.mutate({id:rule.id, isActive:!rule.isActive})}
                  style={{padding:'6px 12px', borderRadius:8, border:'1px solid #3f3f46', background:'#27272a', color: rule.isActive ? '#10b981' : '#71717a', fontSize:12}}>
                  {rule.isActive ? 'Pause' : 'Resume'}
                </button>
                <button onClick={() => { if(window.confirm(`Delete rule for ${rule.symbol}?`)) deleteMutation.mutate(rule.id); }}
                  style={{padding:'6px 12px', borderRadius:8, border:'1px solid #3f3f46', background:'#27272a', color:'#71717a', fontSize:12}}>
                  Delete
                </button>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}