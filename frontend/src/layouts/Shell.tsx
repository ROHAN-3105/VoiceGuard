import { Suspense, useEffect, useState } from 'react'
import {
  AudioLines, BarChart3, ChevronRight, ClipboardList, FileUp, Gavel, History, LayoutDashboard,
  Menu, Plus, ShieldAlert, ShieldCheck, X,
} from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom'
import { api } from '../api/client'
import { Loading } from '../components/ui'

const navigation = [
  { title: 'Dashboard', path: '/', icon: LayoutDashboard },
  { title: 'Audit Call', path: '/audit', icon: AudioLines },
  { title: 'Batch Upload', path: '/batch', icon: FileUp },
  { title: 'Audit History', path: '/history', icon: History },
  { title: 'Violations', path: '/violations', icon: ShieldAlert },
  { title: 'Review Queue', path: '/reviews', icon: Gavel },
  { title: 'Safety Policies', path: '/policies', icon: ClipboardList },
  { title: 'Performance', path: '/performance', icon: BarChart3 },
]

function ConnectionStatus() {
  const [connection, setConnection] = useState<'checking' | 'online' | 'offline'>('checking')
  useEffect(() => {
    const controller = new AbortController()
    async function check() {
      try {
        const health = await api.health(AbortSignal.any([controller.signal, AbortSignal.timeout(5000)]))
        if (!controller.signal.aborted) setConnection(health.status === 'UP' ? 'online' : 'offline')
      } catch {
        if (!controller.signal.aborted) setConnection('offline')
      }
    }
    void check()
    const timer = window.setInterval(check, 30_000)
    return () => { window.clearInterval(timer); controller.abort() }
  }, [])
  const label = { checking: 'Checking backend', online: 'Backend connected', offline: 'Backend unreachable' }
  return <div className="connection"><span className={'connection-dot ' + connection} />{label[connection]}</div>
}

export default function Shell() {
  const { pathname } = useLocation()
  const [menuOpen, setMenuOpen] = useState(false)
  const active = navigation.find(item => item.path === '/' ? pathname === '/' : pathname.startsWith(item.path))
  return <div className="app-shell">
    <a className="skip-link" href="#main-content">Skip to content</a>
    <aside className={'sidebar ' + (menuOpen ? 'sidebar-open' : '')} id="app-sidebar">
      <Link to="/" className="brand" onClick={() => setMenuOpen(false)}>
        <span className="brand-icon"><ShieldCheck size={23} strokeWidth={2} /></span>
        <span><strong>VoiceGuard</strong><small>Safety &amp; Compliance</small></span>
      </Link>
      <nav className="main-nav" aria-label="Main navigation">
        {navigation.map(({ title, path, icon: Icon }) => <NavLink key={path} to={path}
          end={path === '/'} onClick={() => setMenuOpen(false)}>
          <Icon size={18} strokeWidth={1.8} aria-hidden="true" /><span>{title}</span>
        </NavLink>)}
      </nav>
      <div className="sidebar-footer"><ConnectionStatus /></div>
    </aside>
    {menuOpen && <button type="button" aria-label="Close navigation" className="sidebar-overlay" onClick={() => setMenuOpen(false)} />}
    <div className="workspace">
      <header className="topbar">
        <div className="breadcrumb">
          <button className="button button-icon mobile-menu" type="button" aria-controls="app-sidebar"
            aria-expanded={menuOpen} aria-label={menuOpen ? 'Close navigation menu' : 'Open navigation menu'}
            onClick={() => setMenuOpen(open => !open)}>
            {menuOpen ? <X size={21} /> : <Menu size={21} />}
          </button>
          <Link to="/">Workspace</Link><ChevronRight size={14} aria-hidden="true" /><strong>{active?.title ?? 'Page'}</strong>
        </div>
        {pathname !== '/audit' && <Link className="button button-primary topbar-audit" to="/audit"><Plus size={17} /> New audit</Link>}
      </header>
      <main id="main-content" className="main-content" tabIndex={-1}>
        <Suspense fallback={<Loading label="Loading page…" />}><Outlet /></Suspense>
      </main>
    </div>
  </div>
}
