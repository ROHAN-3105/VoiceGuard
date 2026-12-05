import { Clock3, Gauge, Layers3 } from 'lucide-react'
import { api } from '../api/client'
import { Card, CardHeading, Heading, Loading } from '../components/ui'
import { useResource } from '../hooks/useResource'
import type { AccuracyReport, BenchmarkReport, HybridReport, Score } from '../types/reports'
import { date, milliseconds, number, percent } from '../utils/format'
import standardSnapshot from '../../../benchmarks/performance-20261205T162815617467500Z-b13f206e.json'
import accuracySnapshot from '../../../benchmarks/accuracy-20261205T162815617467500Z-b13f206e.json'
import hybridSnapshot from '../../../benchmarks/hybrid-20261205T163543.205621700Z-4ae4bad2.json'

const fallbackBenchmark: BenchmarkReport = standardSnapshot
const fallbackEvaluation: AccuracyReport = accuracySnapshot
const hybrid: HybridReport = hybridSnapshot

function ScoreColumns({ score }: { score: Score }) {
  return <><td>{percent(score.precision)}</td><td>{percent(score.recall)}</td><td>{percent(score.f1)}</td>
    <td>{number(score.fp)}</td><td>{number(score.fn)}</td></>
}

const splitNames: Record<string, string> = {
  sample: 'Sample', development: 'Development', evaluation: 'Held-out evaluation', adversarial: 'Adversarial',
}

export default function Performance() {
  const benchmarks = useResource(api.benchmarks)
  const evaluation = useResource(api.evaluation)
  const recorded = benchmarks.data?.find(item => item.report.benchmark.results.some(row => row.calls === 100_000))
  const engine = (recorded?.report ?? fallbackBenchmark).benchmark
  const trial = engine.results.find(row => row.calls === 100_000)!
  const accuracy = evaluation.data ?? fallbackEvaluation
  const comparison = hybrid.comparison
  const metrics = [
    { title: 'Calls processed', value: number(trial.parallel.completed), label: 'Parallel Java trial', icon: Layers3 },
    { title: 'Throughput', value: number(trial.parallel.callsPerSecond), label: 'Calls per second', icon: Gauge },
    { title: 'Execution time', value: number(trial.parallel.durationMillis / 1000) + ' s', label: engine.workers + ' Java workers', icon: Clock3 },
  ]

  return <>
    <Heading title="Performance" description="Historical evaluation and benchmark reports from recorded runs." />
    <Card>
      <CardHeading title="In-process Java engine benchmark" description="STANDARD engine throughput on a generated workload" />
      {benchmarks.loading ? <Loading label="Checking stored benchmark reports…" /> : <>
        <p className="record-source">{date(engine.timestamp)} · {recorded ? 'Backend benchmark archive' : 'Bundled repository report'}</p>
        <div className="performance-metrics">
          {metrics.map(({ title, value, label, icon: Icon }) => <div key={title}>
            <span className="metric-icon tone-blue"><Icon size={17} /></span><p>{title}</p><strong>{value}</strong><small>{label}</small>
          </div>)}
        </div>
        <div className="table-scroll"><table>
          <thead><tr><th>Run</th><th>Calls</th><th>Calls/sec</th><th>Execution time</th><th>P50</th><th>P95</th><th>P99</th><th>Failed / rejected</th></tr></thead>
          <tbody>{(['sequential', 'parallel'] as const).map(type => {
            const row = trial[type]
            return <tr key={type}><th scope="row">{type === 'parallel' ? 'Parallel' : 'Sequential'}</th>
              <td>{number(row.completed)}</td><td>{number(row.callsPerSecond)}</td><td>{number(row.durationMillis / 1000)} s</td>
              <td>{milliseconds(row.endToEndLatency.p50Millis)}</td><td>{milliseconds(row.endToEndLatency.p95Millis)}</td>
              <td>{milliseconds(row.endToEndLatency.p99Millis)}</td><td>{row.failed} / {row.rejected}</td>
            </tr>
          })}</tbody>
        </table></div>
        <p className="chart-footnote">Latency includes the benchmark queue. This engine run excludes database, HTTP, and production workload costs.</p>
      </>}
    </Card>
    <Card className="table-card">
      <CardHeading title="STANDARD accuracy" description="Confirmed violation metrics on labeled datasets" />
      {evaluation.loading ? <Loading label="Checking stored evaluation results…" /> : <>
        <p className="record-source">{date(accuracy.timestamp)} · {evaluation.data ? 'Backend evaluation archive' : 'Bundled repository report'}</p>
        <div className="table-scroll"><table>
          <thead><tr><th>Dataset</th><th>Calls</th><th>Precision</th><th>Recall</th><th>F1</th><th>False positives</th><th>False negatives</th></tr></thead>
          <tbody>{Object.entries(accuracy.datasets).map(([name, value]) => <tr key={name}>
            <th scope="row">{splitNames[name] ?? name}</th><td>{number(value.total)}</td><ScoreColumns score={value.confirmation} />
          </tr>)}</tbody>
        </table></div>
      </>}
    </Card>
    <Card className="table-card">
      <CardHeading title="STANDARD vs. HYBRID" description="Paired held-out run · 100 calls · ALL_CALLS routing" />
      <p className="record-source">{date(hybrid.timestamp)} · {hybrid.model} · Bundled repository report</p>
      <div className="table-scroll"><table>
        <thead><tr><th>Mode</th><th>Confirmed precision</th><th>Confirmed recall</th><th>Confirmed F1</th>
          <th>Escalation recall</th><th>Escalation false positives</th><th>Calls/sec</th></tr></thead>
        <tbody>{(['standard', 'hybrid'] as const).map(mode => {
          const data = comparison[mode]
          return <tr key={mode}><th scope="row">{mode.toUpperCase()}</th><td>{percent(data.confirmation.precision)}</td>
            <td>{percent(data.confirmation.recall)}</td><td>{percent(data.confirmation.f1)}</td>
            <td>{percent(data.escalation.recall)}</td><td>{number(data.escalation.fp)}</td>
            <td>{number(mode === 'standard' ? comparison.standardCallsPerSecond : comparison.hybridCallsPerSecond)}</td></tr>
        })}</tbody>
      </table></div>
      <div className="report-notes">
        <p><strong>Semantic coverage</strong> {comparison.completed} of {comparison.selected} selected analyses completed. The reported escalation recall includes reviews from incomplete inference. Evidence-backed recall was {percent(comparison.evidenceBacked.escalation.recall)}.</p>
        <p><strong>Warm inference</strong> P50 {milliseconds(comparison.warmInference.p50Ms)} · P95 {milliseconds(comparison.warmInference.p95Ms)}
          {' · P99 '}{milliseconds(comparison.warmInference.p99Ms)} · {comparison.warmInference.count} measured completed calls.</p>
        <p><strong>Known limitation</strong> In the live test, HYBRID quoted an indirect threat accurately and assigned POL-003 instead of POL-001. Every safe call in this paired run was escalated. Review remains a separate outcome from confirmation.</p>
      </div>
    </Card>
  </>
}
