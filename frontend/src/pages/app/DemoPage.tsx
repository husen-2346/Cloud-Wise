import { useState, useEffect, useCallback, useMemo, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  FlaskConical,
  ArrowLeft,
  Sparkles,
  TrendingUp,
  AlertTriangle,
  Server,
  HardDrive,
  CheckCircle2,
  DollarSign,
} from 'lucide-react';
import {
  ResponsiveContainer,
  ComposedChart,
  Line,
  Area,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  Legend,
} from 'recharts';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/ui/Card';
import { StatCard } from '../../components/ui/StatCard';
import { Badge } from '../../components/ui/Badge';
import { Alert } from '../../components/ui/Alert';
import { Button } from '../../components/ui/Button';
import { Select } from '../../components/ui/Select';
import { Skeleton } from '../../components/ui/Skeleton';
import { Table, type TableColumn } from '../../components/ui/Table';
import { MarkdownContent } from '../../components/common/MarkdownContent';
import { useAuth } from '../../context/AuthContext';
import { useConnections } from '../../context/ConnectionsContext';
import {
  fetchDemoAnalyticsOverview,
  type DemoAnalyticsResponse,
  type DemoResourceSummary,
  type ForecastMethod,
} from '../../services/analyticsApi';
import { explainAnalysis } from '../../services/aiApi';

type DemoResourceRow = DemoResourceSummary & Record<string, unknown>;

export default function DemoPage() {
  const navigate = useNavigate();
  const { token } = useAuth();
  const { connections, setActive } = useConnections();

  const connectedAccounts = useMemo(
    () => connections.filter((c) => c.status === 'CONNECTED'),
    [connections],
  );

  const [forecastMethod, setForecastMethod] = useState<ForecastMethod>('SEASONAL_NAIVE');
  const [horizonDays, setHorizonDays] = useState<number>(7);
  const [selectedService, setSelectedService] = useState<string>('AmazonEC2');

  const [demoData, setDemoData] = useState<DemoAnalyticsResponse | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [aiLoading, setAiLoading] = useState(false);
  const [aiExplanation, setAiExplanation] = useState<string | null>(null);
  const [aiError, setAiError] = useState<string | null>(null);
  const requestSeqRef = useRef(0);

  const loadDemo = useCallback(async () => {
    if (!token) return;
    const reqId = ++requestSeqRef.current;
    setIsLoading(true);
    setError(null);
    try {
      const response = await fetchDemoAnalyticsOverview(token, forecastMethod, horizonDays);
      if (reqId === requestSeqRef.current) {
        setDemoData(response);
      }
    } catch (err) {
      if (reqId === requestSeqRef.current) {
        setError(err instanceof Error ? err.message : 'Failed to load demo analytics.');
        setDemoData(null);
      }
    } finally {
      if (reqId === requestSeqRef.current) {
        setIsLoading(false);
      }
    }
  }, [token, forecastMethod, horizonDays]);

  useEffect(() => {
    let cancelled = false;
    queueMicrotask(() => {
      if (!cancelled) {
        void loadDemo();
      }
    });
    return () => {
      cancelled = true;
    };
  }, [loadDemo]);

  const serviceNames = useMemo(
    () => demoData?.historicalSeries.map((s) => s.service) ?? [],
    [demoData],
  );

  const activeService = useMemo(() => {
    if (serviceNames.length === 0) return '';
    return serviceNames.includes(selectedService) ? selectedService : serviceNames[0];
  }, [serviceNames, selectedService]);

  const activeForecastGroup = useMemo(() => {
    if (!demoData || !activeService) return null;
    return demoData.overview.forecast.serviceGroups.find((g) => g.service === activeService) ?? null;
  }, [demoData, activeService]);

  const serviceBreakdownRows = useMemo(() => {
    if (!demoData || demoData.historicalSeries.length === 0) return [];
    const total = demoData.totalHistoricalCost || 0;
    return demoData.historicalSeries
      .map((series) => {
        const svcTotal = series.observations.reduce((sum, obs) => sum + Number(obs.amount), 0);
        return {
          service: series.service,
          currency: series.currency,
          days: series.observations.length,
          totalCost: svcTotal,
          sharePercent: total > 0 ? (svcTotal / total) * 100 : 0,
        };
      })
      .sort((a, b) => b.totalCost - a.totalCost);
  }, [demoData]);

  const combinedChartData = useMemo(() => {
    if (!demoData || !activeService) return [];

    const historyGroup = demoData.historicalSeries.find((s) => s.service === activeService);
    const forecastGroup = demoData.overview.forecast.serviceGroups.find(
      (g) => g.service === activeService,
    );

    const rows: Array<{
      date: string;
      displayDate: string;
      historicalCost: number | null;
      predictedCost: number | null;
      currency: string;
    }> = [];

    const currency = historyGroup?.currency || demoData.currency;

    historyGroup?.observations.forEach((obs) => {
      rows.push({
        date: obs.date,
        displayDate: new Date(obs.date + 'T00:00:00').toLocaleDateString([], {
          month: 'short',
          day: 'numeric',
        }),
        historicalCost: Number(obs.amount),
        predictedCost: null,
        currency,
      });
    });

    if (forecastGroup && forecastGroup.forecast.status === 'FORECASTED') {
      forecastGroup.forecast.points.forEach((pt) => {
        rows.push({
          date: pt.date,
          displayDate: new Date(pt.date + 'T00:00:00').toLocaleDateString([], {
            month: 'short',
            day: 'numeric',
          }),
          historicalCost: null,
          predictedCost: Number(pt.predictedCost),
          currency: pt.currency,
        });
      });
    }

    return rows;
  }, [demoData, activeService]);

  const detectedAnomalies = useMemo(() => {
    if (!demoData) return [];
    const items: Array<{
      key: string;
      service: string;
      date: string;
      actualCost: number;
      historicalMedian: number;
      mad: number;
      modifiedZScore: number | null;
      severity: string;
      status: string;
      currency: string;
      message: string;
    }> = [];
    demoData.overview.anomalies.serviceGroups.forEach((g) => {
      g.evaluations.forEach((ev) => {
        if (ev.status === 'EVALUATED' && ev.result?.anomaly) {
          items.push({
            key: `${g.service}-${ev.date}`,
            service: g.service,
            date: ev.date,
            actualCost: ev.result.actualCost,
            historicalMedian: ev.result.historicalMedian,
            mad: ev.result.mad,
            modifiedZScore: ev.result.modifiedZScore,
            severity: ev.result.severity,
            status: ev.status,
            currency: ev.result.currency,
            message: ev.result.message,
          });
        }
      });
    });
    return items;
  }, [demoData]);

  const handleExplainDemo = async () => {
    if (!token || !demoData || aiLoading) return;
    setAiLoading(true);
    setAiError(null);
    try {
      const aiContext = JSON.stringify({
        demoMode: true,
        dataSourceLabel: demoData.dataSourceLabel,
        disclaimer: demoData.disclaimer,
        totalHistoricalCost: demoData.totalHistoricalCost,
        currency: demoData.currency,
        dataAvailability: demoData.overview.dataAvailability,
        anomalies: detectedAnomalies,
        forecast: {
          method: demoData.overview.forecast.method,
          horizonDays: demoData.overview.forecast.horizonDays,
          overallStatus: demoData.overview.forecast.overallStatus,
          message: demoData.overview.forecast.message,
        },
        recommendations: demoData.overview.recommendations.recommendations.map((r) => ({
          category: r.category,
          service: r.service,
          resourceId: r.resourceId,
          title: r.title,
          priority: r.priority,
          confidence: r.confidence,
          reason: r.reason,
          evidence: r.evidence,
          suggestedAction: r.suggestedAction,
          estimatedSavings:
            r.estimatedSavings !== null && r.currency
              ? `${r.estimatedSavings.toFixed(2)} ${r.currency}`
              : 'Savings not estimated',
        })),
        constraints: [
          'Explicitly state at the top that these findings are from SIMULATED DEMO DATA, not live AWS billing.',
          'Use only the supplied computed demo results as the source of truth.',
          'Do not invent savings, prices, or resource properties.',
        ],
      });

      const res = await explainAnalysis(token, aiContext);
      setAiExplanation(res.explanation?.trim() || '');
    } catch (err) {
      setAiError(err instanceof Error ? err.message : 'AI explanation is temporarily unavailable.');
    } finally {
      setAiLoading(false);
    }
  };

  const resourceColumns: TableColumn<DemoResourceRow>[] = [
    {
      key: 'resourceId',
      header: 'Resource ID',
      render: (r) => <span className="font-mono text-xs text-ink font-semibold">{r.resourceId}</span>,
    },
    {
      key: 'resourceType',
      header: 'Type',
      render: (r) => <Badge variant="in-use">{r.resourceType}</Badge>,
    },
    {
      key: 'resourceName',
      header: 'Name',
      render: (r) => <span className="text-xs text-body">{r.resourceName || '—'}</span>,
    },
    {
      key: 'state',
      header: 'State',
      render: (r) => (
        <Badge
          variant={
            r.state === 'running' || r.state === 'in-use'
              ? 'connected'
              : r.state === 'available'
                ? 'unattached'
                : 'stopped'
          }
        >
          {r.state}
        </Badge>
      ),
    },
    {
      key: 'availabilityZone',
      header: 'AZ',
      render: (r) => <span className="font-mono text-xs text-muted">{r.availabilityZone}</span>,
    },
  ];

  const recommendations = demoData?.overview.recommendations.recommendations ?? [];
  const resources: DemoResourceRow[] = (demoData?.resources ?? []).map((r) => ({ ...r }));

  return (
    <div className="max-w-7xl mx-auto space-y-6">
      <PageHeader
        title="Demo Analytics Sandbox"
        subtitle="Isolated end-to-end demonstration executing real CloudWise engines on synthetic telemetry."
        actions={
          <div className="flex flex-wrap items-center gap-3">
            <div className="w-64">
              <Select
                id="demoWorkspaceSwitcher"
                aria-label="Switch Workspace"
                value="DEMO"
                onChange={(e) => {
                  if (e.target.value !== 'DEMO') {
                    // Clear demo and AI state before switching to a real AWS connection
                    setDemoData(null);
                    setAiExplanation(null);
                    setAiError(null);
                    setActive(Number(e.target.value));
                    navigate('/app/overview');
                  }
                }}
              >
                <option value="DEMO">Demo Account (Synthetic Data)</option>
                {connectedAccounts.map((acc) => (
                  <option key={acc.connectionId} value={acc.connectionId}>
                    {acc.label || acc.accountId} ({acc.accountId})
                  </option>
                ))}
              </Select>
            </div>
            <Button
              variant="secondary"
              size="md"
              onClick={() => {
                setDemoData(null);
                setAiExplanation(null);
                setAiError(null);
                navigate('/app/overview');
              }}
              leftIcon={<ArrowLeft size={15} />}
            >
              Back to Live Overview
            </Button>
          </div>
        }
      />

      {/* Persistent Synthetic Data Banner */}
      <Alert variant="warning" title="DEMO MODE — SYNTHETIC DATA">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span>
            These results use simulated AWS telemetry for demonstration and do not represent an
            actual AWS account.
          </span>
          <div className="flex items-center gap-2">
            {demoData?.referenceDate && (
              <span className="font-mono text-xs text-muted">
                Ref: {demoData.referenceDate}
              </span>
            )}
            <Badge variant="pending">
              {demoData?.readOnly ? 'Read-Only Demo' : 'Synthetic Dataset'}
            </Badge>
          </div>
        </div>
      </Alert>

      {error && (
        <Alert variant="error" title="Demo analytics error">
          <div className="flex items-center justify-between gap-3">
            <span>{error}</span>
            <Button variant="secondary" size="md" onClick={loadDemo}>
              Retry
            </Button>
          </div>
        </Alert>
      )}

      {/* Summary KPIs */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard
          label="Total Historical Cost"
          value={
            isLoading || !demoData
              ? null
              : `$${demoData.totalHistoricalCost.toFixed(2)} ${demoData.currency}`
          }
          isLoading={isLoading}
          subtitle="21-day synthetic window (incl. credit)"
          icon={<DollarSign size={18} className="text-brand-500" />}
        />
        <StatCard
          label="Detected Anomalies"
          value={isLoading || !demoData ? null : demoData.overview.anomalies.totalAnomalies}
          isLoading={isLoading}
          subtitle="Rolling Median + MAD"
          icon={<AlertTriangle size={18} className="text-brand-500" />}
        />
        <StatCard
          label="Recommendations"
          value={isLoading || !demoData ? null : recommendations.length}
          isLoading={isLoading}
          subtitle={`Status: ${demoData?.overview.recommendations.evaluationStatus ?? '—'}`}
          icon={<CheckCircle2 size={18} className="text-brand-500" />}
        />
        <StatCard
          label="Data Availability"
          value={
            isLoading || !demoData
              ? null
              : `${demoData.overview.dataAvailability.costRecordCount} records`
          }
          isLoading={isLoading}
          subtitle={`${demoData?.overview.dataAvailability.distinctServiceGroups ?? 0} services · ${
            demoData?.overview.dataAvailability.metricRecordCount ?? 0
          } CPU pts`}
          icon={<FlaskConical size={18} className="text-brand-500" />}
        />
      </div>

      {/* Historical vs Forecast Chart */}
      <Card>
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4 mb-4 pb-3 border-b border-line">
          <div>
            <div className="flex items-center gap-2">
              <TrendingUp size={18} className="text-brand-500" />
              <h2 className="text-base font-semibold text-ink">
                Historical Cost vs. Forecast (Synthetic)
              </h2>
            </div>
            <p className="text-xs text-muted mt-0.5">
              21-day synthetic history paired with live {forecastMethod} predictions.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="w-40">
              <Select
                id="demoServiceSelect"
                aria-label="Demo Service"
                value={activeService}
                onChange={(e) => setSelectedService(e.target.value)}
              >
                {serviceNames.map((s) => (
                  <option key={s} value={s}>
                    {s}
                  </option>
                ))}
              </Select>
            </div>
            <div className="w-48">
              <Select
                id="demoForecastMethod"
                aria-label="Demo Forecast Method"
                value={forecastMethod}
                onChange={(e) => setForecastMethod(e.target.value as ForecastMethod)}
              >
                <option value="SEASONAL_NAIVE">Seasonal Naive (7-day)</option>
                <option value="HOLT_WINTERS_ADDITIVE">Holt-Winters Additive (7-day)</option>
              </Select>
            </div>
            <div className="w-32">
              <Select
                id="demoHorizonSelect"
                aria-label="Demo Forecast Horizon"
                value={horizonDays}
                onChange={(e) => setHorizonDays(Number(e.target.value))}
              >
                <option value={7}>7 days</option>
                <option value={14}>14 days</option>
                <option value={30}>30 days</option>
              </Select>
            </div>
          </div>
        </div>

        {isLoading ? (
          <Skeleton height="280px" width="100%" />
        ) : activeForecastGroup && activeForecastGroup.forecast.status === 'INSUFFICIENT_DATA' ? (
          <Alert variant="warning" title={`Insufficient Data for ${activeService} Forecast`}>
            {activeForecastGroup.forecast.message}
          </Alert>
        ) : (
          <div className="h-80 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <ComposedChart
                data={combinedChartData}
                margin={{ top: 10, right: 16, left: 10, bottom: 10 }}
              >
                <CartesianGrid strokeDasharray="3 3" vertical={false} stroke="#E2E8F0" />
                <XAxis
                  dataKey="displayDate"
                  tick={{ fill: '#64748B', fontSize: 11 }}
                  axisLine={{ stroke: '#CBD5E1' }}
                />
                <YAxis
                  tick={{ fill: '#64748B', fontSize: 11 }}
                  axisLine={{ stroke: '#CBD5E1' }}
                  tickFormatter={(v) => `$${v}`}
                />
                <Tooltip
                  content={({ active, payload }) => {
                    if (active && payload && payload.length) {
                      const row = payload[0].payload;
                      return (
                        <div className="bg-surface/95 backdrop-blur-md px-3 py-2 rounded-xl border border-line shadow-card text-xs">
                          <p className="text-muted">{row.date} (Demo)</p>
                          {row.historicalCost !== null && (
                            <p className="font-semibold text-ink font-mono mt-0.5">
                              Historical: ${Number(row.historicalCost).toFixed(2)} {row.currency}
                            </p>
                          )}
                          {row.predictedCost !== null && (
                            <p className="font-semibold text-brand-600 font-mono mt-0.5">
                              Forecast: ${Number(row.predictedCost).toFixed(2)} {row.currency}
                            </p>
                          )}
                        </div>
                      );
                    }
                    return null;
                  }}
                />
                <Legend wrapperStyle={{ fontSize: 12 }} />
                <Line
                  type="monotone"
                  dataKey="historicalCost"
                  name="Historical Cost (Synthetic)"
                  stroke="#0F172A"
                  strokeWidth={2}
                  dot={{ r: 2.5 }}
                  connectNulls={false}
                />
                <Area
                  type="monotone"
                  dataKey="predictedCost"
                  name="Forecasted Cost (Synthetic)"
                  stroke="#0A8BFF"
                  strokeWidth={2}
                  strokeDasharray="5 5"
                  fill="#0A8BFF"
                  fillOpacity={0.14}
                  connectNulls={false}
                />
              </ComposedChart>
            </ResponsiveContainer>
          </div>
        )}
      </Card>

      {/* Service-Wise Cost Breakdown (Synthetic) */}
      {serviceBreakdownRows.length > 0 && (
        <Card>
          <div className="flex items-center justify-between mb-4 pb-3 border-b border-line">
            <div>
              <h2 className="text-base font-semibold text-ink">
                Service-Wise Cost Breakdown (Synthetic)
              </h2>
              <p className="text-xs text-muted mt-0.5">
                21-day synthetic spend per service including billing credit adjustments.
              </p>
            </div>
            <Badge variant="in-use">{serviceBreakdownRows.length} Services</Badge>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
            {serviceBreakdownRows.map((row) => (
              <div
                key={row.service}
                className="rounded-xl border border-line bg-app p-3.5 text-xs space-y-1"
              >
                <div className="flex items-center justify-between">
                  <span className="font-semibold text-ink">{row.service}</span>
                  <span className="font-mono text-muted">{row.sharePercent.toFixed(1)}%</span>
                </div>
                <p className="text-lg font-semibold text-ink font-mono">
                  ${row.totalCost.toFixed(2)} {row.currency}
                </p>
                <p className="text-[11px] text-muted">{row.days} daily observations</p>
              </div>
            ))}
          </div>
        </Card>
      )}

      {/* Detected Anomalies */}
      <Card>
        <div className="flex items-center justify-between mb-4 pb-3 border-b border-line">
          <div>
            <h2 className="text-base font-semibold text-ink">Detected Anomalies (Synthetic)</h2>
            <p className="text-xs text-muted mt-0.5">
              Computed by AnomalyDetectionService on the 21-day synthetic series.
            </p>
          </div>
          <Badge variant="failed">{detectedAnomalies.length} Detected</Badge>
        </div>

        <div className="space-y-3">
          {detectedAnomalies.map((item) => (
            <div
              key={item.key}
              className="rounded-xl border border-line bg-app p-3.5 text-xs space-y-1"
            >
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-semibold text-ink text-sm">{item.service}</span>
                <Badge variant={item.severity === 'HIGH' ? 'failed' : 'pending'}>
                  {item.severity}
                </Badge>
                <Badge variant="connected">{item.status}</Badge>
                <span className="font-mono text-muted">{item.date}</span>
              </div>
              <p className="text-body">{item.message}</p>
              <p className="text-muted font-mono">
                Observed: {item.actualCost} {item.currency} · Median: {item.historicalMedian}{' '}
                {item.currency} · MAD: {item.mad} · Z-Score:{' '}
                {item.modifiedZScore !== null ? item.modifiedZScore.toFixed(2) : 'N/A'}
              </p>
            </div>
          ))}
        </div>
      </Card>

      {/* Optimization Recommendations & Synthetic Inventory */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        <Card className="lg:col-span-7">
          <div className="flex items-center justify-between mb-4 pb-3 border-b border-line">
            <h2 className="text-base font-semibold text-ink">
              Optimization Recommendations ({recommendations.length})
            </h2>
            <Badge variant="in-use">OptimizationService</Badge>
          </div>
          <div className="space-y-3">
            {recommendations.map((rec, idx) => (
              <div
                key={`${rec.category}-${rec.resourceId || rec.service}-${idx}`}
                className="rounded-xl border border-line bg-app p-3.5 text-xs space-y-1.5"
              >
                <div className="flex flex-wrap items-center gap-2">
                  {rec.category === 'UNATTACHED_STORAGE' ? (
                    <HardDrive size={14} className="text-brand-500" />
                  ) : (
                    <Server size={14} className="text-brand-500" />
                  )}
                  <span className="font-semibold text-ink">{rec.title}</span>
                  <Badge variant={rec.priority === 'HIGH' ? 'failed' : rec.priority === 'MEDIUM' ? 'pending' : 'stopped'}>
                    {rec.priority}
                  </Badge>
                  <Badge variant={rec.confidence === 'VERIFIED' ? 'connected' : 'in-use'}>
                    {rec.confidence}
                  </Badge>
                </div>
                <p className="text-muted font-mono">
                  Resource: {rec.resourceId || 'Service-level'} · Category: {rec.category} ·{' '}
                  {rec.estimatedSavings !== null && rec.currency
                    ? `${rec.estimatedSavings.toFixed(2)} ${rec.currency}`
                    : 'Savings not estimated'}
                </p>
                <p className="text-body">{rec.evidence}</p>
                <p className="text-ink">
                  <strong>Action:</strong> {rec.suggestedAction}
                </p>
              </div>
            ))}
          </div>
        </Card>

        <Card className="lg:col-span-5">
          <div className="flex items-center justify-between mb-4 pb-3 border-b border-line">
            <h2 className="text-base font-semibold text-ink">Synthetic Inventory</h2>
            <Badge variant="pending">4 Demo Resources</Badge>
          </div>
          <Table
            columns={resourceColumns}
            data={resources}
            keyExtractor={(r) => r.resourceId}
            isLoading={isLoading}
            emptyTitle="No demo resources"
            emptyDescription="Demo fixtures unavailable."
          />
        </Card>
      </div>

      {/* User-Triggered AI Explanation */}
      <Card className="border-brand-300/70">
        <div className="flex flex-wrap items-center justify-between gap-3 pb-3 border-b border-line">
          <div className="flex items-center gap-2">
            <Sparkles size={18} className="text-brand-500" />
            <div>
              <h2 className="text-base font-semibold text-ink">
                AI Explanation of Demo Findings
              </h2>
              <p className="text-xs text-muted">
                User-triggered OpenRouter explanation explicitly labelled as simulated demo data.
              </p>
            </div>
          </div>
          <Button
            variant="primary"
            size="md"
            onClick={handleExplainDemo}
            disabled={!demoData || aiLoading}
            leftIcon={<Sparkles size={14} />}
          >
            {aiLoading ? 'Generating...' : 'Explain Demo Analytics'}
          </Button>
        </div>

        <div className="pt-4">
          {aiError && (
            <Alert variant="warning" title="AI explanation unavailable">
              {aiError}
            </Alert>
          )}
          {aiExplanation ? (
            <MarkdownContent content={aiExplanation} />
          ) : !aiError ? (
            <p className="text-xs text-muted">
              Click <strong>Explain Demo Analytics</strong> to generate an AI summary grounded in
              these synthetic findings.
            </p>
          ) : null}
        </div>
      </Card>
    </div>
  );
}
