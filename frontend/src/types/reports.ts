export interface Latency {
  p50Millis: number
  p95Millis: number
  p99Millis: number
}

export interface BenchmarkRun {
  completed: number
  failed: number
  rejected: number
  durationMillis: number
  callsPerSecond: number
  endToEndLatency: Latency
}

export interface BenchmarkReport {
  benchmark: {
    timestamp: string
    workers: number
    results: { calls: number; trial: number; sequential: BenchmarkRun; parallel: BenchmarkRun }[]
  }
}

export interface Score {
  precision: number | null
  recall: number | null
  f1: number | null
  fp: number
  fn: number
}

export interface AccuracySlice {
  total: number
  confirmation: Score
  escalation: Score
  reviewRequiredRate: number | null
}

export interface AccuracyReport {
  timestamp: string
  datasets: Record<string, AccuracySlice>
}

export interface HybridReport {
  timestamp: string
  dataset: string
  model: string
  routingStrategy: string
  comparison: {
    standard: AccuracySlice
    hybrid: AccuracySlice
    evidenceBacked: AccuracySlice
    selected: number
    completed: number
    incomplete: number
    standardCallsPerSecond: number
    hybridCallsPerSecond: number
    additionalUnsafeWithExpectedSemanticEvidence: string[]
    additionalSafeEscalated: string[]
    warmInference: { count: number; p50Ms: number | null; p95Ms: number | null; p99Ms: number | null }
  }
}
