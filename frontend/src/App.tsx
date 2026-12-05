import { lazy, useEffect } from 'react'
import { Link, Route, Routes, useLocation } from 'react-router-dom'
import { Card, EmptyState } from './components/ui'
import Shell from './layouts/Shell'

const Dashboard = lazy(() => import('./pages/Dashboard'))
const AuditCall = lazy(() => import('./pages/AuditCall'))
const BatchUpload = lazy(() => import('./pages/BatchUpload'))
const AuditHistory = lazy(() => import('./pages/AuditHistory'))
const AuditDetail = lazy(() => import('./pages/AuditDetail'))
const Violations = lazy(() => import('./pages/Violations'))
const ReviewQueue = lazy(() => import('./pages/ReviewQueue'))
const ReviewDetail = lazy(() => import('./pages/ReviewDetail'))
const Policies = lazy(() => import('./pages/Policies'))
const Performance = lazy(() => import('./pages/Performance'))

export default function App() {
  const { pathname } = useLocation()
  useEffect(() => { window.scrollTo(0, 0) }, [pathname])
  return <Routes>
      <Route element={<Shell />}>
        <Route index element={<Dashboard />} />
        <Route path="audit" element={<AuditCall />} />
        <Route path="batch" element={<BatchUpload />} />
        <Route path="history" element={<AuditHistory />} />
        <Route path="history/:auditId" element={<AuditDetail />} />
        <Route path="violations" element={<Violations />} />
        <Route path="reviews" element={<ReviewQueue />} />
        <Route path="reviews/:reviewId" element={<ReviewDetail />} />
        <Route path="policies" element={<Policies />} />
        <Route path="performance" element={<Performance />} />
        <Route path="*" element={<Card><EmptyState title="Page unavailable"
          action={<Link className="button button-primary" to="/">Return to dashboard</Link>} /></Card>} />
      </Route>
  </Routes>
}
