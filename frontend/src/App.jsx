import React from 'react';
import { BrowserRouter, Routes, Route, NavLink } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import AlertRuleBuilder from './components/AlertRuleBuilder';
import AlertHistory from './components/AlertHistory';
import Dashboard from './components/Dashboard';
import MarketStatusBanner from './components/MarketStatusBanner';

const queryClient = new QueryClient({
  defaultOptions: { queries: { staleTime: 30_000, refetchInterval: 60_000 } },
});

export const USER_ID = '00000000-0000-0000-0000-000000000001';
export const API_BASE = import.meta.env.VITE_API_URL || 'http://localhost:8080';

function NavItem({ to, label, icon }) {
  return (
    <NavLink to={to} end={to === '/'}
      style={({ isActive }) => ({
        display: 'flex', alignItems: 'center', gap: 6,
        padding: '7px 12px', borderRadius: 8, fontSize: 13,
        color: isActive ? '#f4f4f5' : '#a1a1aa',
        background: isActive ? '#27272a' : 'transparent',
        textDecoration: 'none',
      })}
    >
      <span style={{fontSize:15}}>{icon}</span>{label}
    </NavLink>
  );
}

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <div style={{minHeight:'100vh', background:'#09090b', color:'#f4f4f5'}}>
          <MarketStatusBanner />
          <header style={{borderBottom:'1px solid #27272a', background:'#18181b'}}>
            <div style={{maxWidth:1100, margin:'0 auto', padding:'12px 20px', display:'flex', alignItems:'center', justifyContent:'space-between'}}>
              <div style={{display:'flex', alignItems:'center', gap:10}}>
                <div style={{width:32, height:32, background:'#10b981', borderRadius:8, display:'flex', alignItems:'center', justifyContent:'center', fontSize:17}}>📈</div>
                <div>
                  <div style={{fontSize:15, fontWeight:600}}>Stock Alert Engine</div>
                  <div style={{fontSize:11, color:'#71717a'}}>NSE / BSE India</div>
                </div>
              </div>
              <nav style={{display:'flex', gap:4}}>
                <NavItem to="/"        label="Dashboard"   icon="📊" />
                <NavItem to="/rules"   label="Alert Rules" icon="🔔" />
                <NavItem to="/history" label="History"     icon="📋" />
              </nav>
            </div>
          </header>
          <main style={{maxWidth:1100, margin:'0 auto', padding:'24px 20px'}}>
            <Routes>
              <Route path="/"        element={<Dashboard />} />
              <Route path="/rules"   element={<AlertRuleBuilder />} />
              <Route path="/history" element={<AlertHistory />} />
            </Routes>
          </main>
        </div>
      </BrowserRouter>
    </QueryClientProvider>
  );
}