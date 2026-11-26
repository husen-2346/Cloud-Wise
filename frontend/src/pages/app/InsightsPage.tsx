import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Sparkles,
  HardDrive,
  Server,
  Download,
  History,
  ShieldCheck,
  CheckCircle2,
  Cpu,
  TrendingUp,
  RefreshCw,
} from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Badge } from '../../components/ui/Badge';
import { Select } from '../../components/ui/Select';
import { Alert } from '../../components/ui/Alert';
import { EmptyState } from '../../components/ui/EmptyState';
import { CopyField } from '../../components/ui/CopyField';
import { MarkdownContent } from '../../components/common/MarkdownContent';
import { useAuth } from '../../context/AuthContext';
import { useConnections } from '../../context/ConnectionsContext';
import { syncResources, syncCosts } from '../../services/awsApi';
import {
  fetchAnalyticsOverview,
  type AnalyticsOverviewResponse,
  type OptimizationRecommendation,
} from '../../services/analyticsApi';
import { explainAnalysis } from '../../services/aiApi';
import { exportCsv } from '../../utils/exportCsv';
import {
  type Finding,
  type AnalysisRecord,
  type Severity,
  saveAnalysisRecord,
} from '../../types/analysis';

const ANALYSIS_STAGES = [
  'Idle',
  'Fetching backend analytics',
  'Evaluating recommendations',
  'Generating AI explanation',
];

function mapPriorityToSeverity(priority: OptimizationRecommendation['priority']): Severity {
  if (priority === 'HIGH') return 'High';
  if (priority === 'MEDIUM') return 'Medium';
  return 'Low';
}

function formatSavings(rec: OptimizationRecommendation): string {
  if (rec.estimatedSavings !== null && rec.estimatedSavings !== undefined && rec.currency) {
    return `${rec.estimatedSavings.toFixed(2)} ${rec.currency}`;
  }
  return 'Savings not estimated';
}

function formatCategoryLabel(category: OptimizationRecommendation['category']): string {
  return category.replace(/_/g, ' ');
}

interface InsightsSnapshot {
  overview: AnalyticsOverviewResponse;
  aiExplanation?: string;
  aiError?: string;
  displayDate: string;
  id: string;
}

export default function InsightsPage() {
  const navigate = useNavigate();
  const { user, token } = useAuth();
  const { activeConnection, connections, setActive } = useConnections();

  const [isRunning, setIsRunning] = useState(false);
  const [isSyncing, setIsSyncing] = useState(false);
  const [stage, setStage] = useState(0);
  const [progress, setProgress] = useState(0);
  const [errorNotice, setErrorNotice] = useState<string | null>(null);
  const [syncNotice, setSyncNotice] = useState<string | null>(null);
  const [snapshot, setSnapshot] = useState<InsightsSnapshot | null>(null);
  const [filterPriority, setFilterPriority] = useState<'All' | 'HIGH' | 'MEDIUM' | 'LOW'>('All');

  async function handleSyncBeforeAnalysis() {
    if (!token || !activeConnection || isSyncing || isRunning) return;
    setIsSyncing(true);
    setSyncNotice(null);
    setErrorNotice(null);
    try {
      const end = new Date();
      const start = new Date();
      start.setDate(end.getDate() - 30);
      const startStr = start.toISOString().split('T')[0];
      const endStr = end.toISOString().split('T')[0];

      const [resResult, costResult] = await Promise.all([
        syncResources(token, activeConnection.connectionId),
        syncCosts(token, activeConnection.connectionId, startStr, endStr),
      ]);
      setSyncNotice(
        `Synced ${resResult.instancesSaved} EC2, ${resResult.volumesSaved} EBS, and ${costResult.costRecordsProcessed} cost record(s) to PostgreSQL.`,
      );
    } catch (err) {
      setErrorNotice(err instanceof Error ? err.message : 'Failed to synchronize AWS data.');
    } finally {
      setIsSyncing(false);
    }
  }

  async function runAnalysis() {
    if (!token || !activeConnection || isRunning) return;

    setIsRunning(true);
    setErrorNotice(null);
    setProgress(20);
    setStage(1);

    const connectionId = activeConnection.connectionId;
    const accountLabel = activeConnection.accountId || activeConnection.label || `AWS-${connectionId}`;

    try {
      // Stage 1: Fetch deterministic backend analytics overview
      const overview = await fetchAnalyticsOverview(token, connectionId);

      // Stage 2: Review backend recommendations & anomalies
      setStage(2);
      setProgress(60);

      // Stage 3: Request grounded OpenRouter AI explanation
      setStage(3);
      setProgress(85);

      let aiExplanation = '';
      let aiError = '';

      try {
        const aiContext = JSON.stringify({
          account: accountLabel,
          dataAvailability: overview.dataAvailability,
          anomalies: {
            overallStatus: overview.anomalies.overallStatus,
            totalAnomalies: overview.anomalies.totalAnomalies,
            message: overview.anomalies.message,
          },
          forecast: {
            overallStatus: overview.forecast.overallStatus,
            method: overview.forecast.method,
            message: overview.forecast.message,
          },
          recommendations: overview.recommendations.recommendations.map((r) => ({
            category: r.category,
            service: r.service,
            resourceId: r.resourceId,
            title: r.title,
            priority: r.priority,
            confidence: r.confidence,
            reason: r.reason,
            evidence: r.evidence,
            suggestedAction: r.suggestedAction,
            estimatedSavings: formatSavings(r),
          })),
          constraints: [
            'Use only the supplied backend analytical findings and dataAvailability as the source of truth.',
            'Do not invent costs, savings estimates, anomaly scores, or forecast predictions.',
            'Clearly note insufficient data where dataAvailability indicates missing costs, resources, or metrics.',
          ],
        });

        const aiResponse = await explainAnalysis(token, aiContext);
        aiExplanation = aiResponse.explanation?.trim() || '';
      } catch (err) {
        aiError =
          err instanceof Error ? err.message : 'AI explanation is temporarily unavailable.';
      }

      const now = new Date();
      const displayDate = new Intl.DateTimeFormat('en-US', {
        month: 'short',
        day: 'numeric',
        year: 'numeric',
        hour: 'numeric',
        minute: '2-digit',
      }).format(now);
      const id = `analysis-${Date.now()}`;

      setSnapshot({
        overview,
        aiExplanation: aiExplanation || undefined,
        aiError: aiError || undefined,
        displayDate,
        id,
      });

      // Save compatibility record for HistoryPage
      if (user?.email) {
        const findings: Finding[] = overview.recommendations.recommendations.map((r, idx) => ({
          id: `${r.category}-${r.resourceId || r.service}-${idx}`,
          title: r.title,
          resourceId: r.resourceId || r.service,
          resourceType: r.service.toUpperCase().includes('EBS') ? 'EBS' : 'EC2',
          severity: mapPriorityToSeverity(r.priority),
          savings: formatSavings(r),
          description: r.description,
          recommendation: r.suggestedAction,
          evidence: r.evidence,
        }));

        const historyRecord: AnalysisRecord = {
          id,
          timestamp: now.toISOString(),
          displayDate,
          connectionId,
          accountId: activeConnection.accountId,
          roleArn: activeConnection.roleArn,
          resourcesScanned: overview.dataAvailability.resourceCount,
          ec2Count: overview.dataAvailability.resourceCount,
          ebsCount: 0,
          findings,
          aiExplanation: aiExplanation || undefined,
          aiError: aiError || undefined,
          status: aiError ? 'Partial' : 'Completed',
          persistedLocally: true,
        };
        saveAnalysisRecord(user.email, historyRecord);
      }

      setProgress(100);
    } catch (err) {
      setErrorNotice(
        err instanceof Error ? err.message : 'Failed to load backend analytics.',
      );
    } finally {
      setIsRunning(false);
    }
  }

  const recommendations = snapshot?.overview.recommendations.recommendations ?? [];
  const filteredRecommendations = recommendations.filter((r) =>
    filterPriority === 'All' ? true : r.priority === filterPriority,
  );

  const handleExportCsv = () => {
    if (!snapshot || recommendations.length === 0) return;

    exportCsv(
      `cloudwise-recommendations-${snapshot.id}.csv`,
      [
        { header: 'Category', key: 'category' },
        { header: 'Service', key: 'service' },
        { header: 'Resource ID', key: (r) => r.resourceId || 'Service-level' },
        { header: 'Priority', key: 'priority' },
        { header: 'Confidence', key: 'confidence' },
        { header: 'Estimated Savings', key: (r) => formatSavings(r) },
        { header: 'Reason', key: 'reason' },
        { header: 'Evidence', key: 'evidence' },
        { header: 'Suggested Action', key: 'suggestedAction' },
      ],
      recommendations,
    );
  };

  const headerActions = (
    <div className="flex flex-wrap items-center gap-3">
      {connections.length > 1 ? (
        <div className="w-48 sm:w-56">
          <Select
            id="insightsAccountSelect"
            aria-label="Select AWS Account"
            value={activeConnection?.connectionId || ''}
            onChange={(e) => {
              setActive(Number(e.target.value));
              setSnapshot(null);
            }}
            disabled={isRunning}
          >
            {connections.map((c) => (
              <option key={c.connectionId} value={c.connectionId}>
                {c.label || c.accountId || `Account #${c.connectionId}`}
              </option>
            ))}
          </Select>
        </div>
      ) : activeConnection ? (
        <Badge variant="in-use">
          AWS: {activeConnection.accountId || activeConnection.label || `#${activeConnection.connectionId}`}
        </Badge>
      ) : null}

      <Button
        variant="secondary"
        size="md"
        onClick={handleSyncBeforeAnalysis}
        disabled={!activeConnection || isSyncing || isRunning}
        leftIcon={
          <RefreshCw size={14} className={isSyncing ? 'animate-spin text-brand-600' : ''} />
        }
      >
        {isSyncing ? 'Syncing...' : 'Sync AWS Data'}
      </Button>

      <Button
        variant="primary"
        size="md"
        onClick={runAnalysis}
        disabled={!activeConnection || isRunning}
      >
        <Sparkles className="h-4 w-4 mr-2" />
        {isRunning ? 'Analyzing...' : 'Run Analysis'}
      </Button>

      <Button variant="secondary" size="md" onClick={() => navigate('/app/history')}>
        <History className="h-4 w-4 mr-1.5" />
        History
      </Button>
    </div>
  );

  return (
    <div className="space-y-6">
      <PageHeader
        title="Optimization Insights"
        subtitle="Evidence-based recommendations and AI explanations powered by the CloudWise backend analytics engine."
        actions={headerActions}
      />

      {!activeConnection ? (
        <Card>
          <EmptyState
            title="No connected AWS account"
            description="Connect an active AWS account using an IAM role to run backend optimization analysis."
            action={
              <Button variant="primary" size="md" onClick={() => navigate('/app/connect/aws')}>
                Connect AWS Account
              </Button>
            }
          />
        </Card>
      ) : (
        <>
          {syncNotice && (
            <Alert variant="info" onClose={() => setSyncNotice(null)}>
              {syncNotice}
            </Alert>
          )}

          {errorNotice && (
            <Alert variant="error" title="Analysis Notice">
              {errorNotice}
            </Alert>
          )}

          {isRunning && (
            <Card className="border-brand-300 bg-gradient-to-r from-tint/50 to-surface">
              <div className="space-y-3 py-2">
                <div className="flex items-center justify-between text-xs font-medium text-ink">
                  <span className="flex items-center gap-2">
                    <Sparkles className="h-4 w-4 animate-spin text-brand-500" />
                    <span>
                      Stage {stage} of 3: <strong>{ANALYSIS_STAGES[stage]}</strong>
                    </span>
                  </span>
                  <span className="text-muted">{progress}%</span>
                </div>
                <div className="h-2 w-full overflow-hidden rounded-full bg-line/60">
                  <div
                    className="h-full bg-brand-500 transition-all duration-300"
                    style={{ width: `${progress}%` }}
                  />
                </div>
              </div>
            </Card>
          )}

          {snapshot ? (
            <div className="space-y-6">
              {/* Summary KPIs */}
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
                <Card>
                  <p className="text-xs font-medium text-muted">Persisted Resources</p>
                  <p className="mt-1 text-2xl font-bold text-ink">
                    {snapshot.overview.dataAvailability.resourceCount}
                  </p>
                  <p className="mt-1 text-xs text-muted">
                    {snapshot.overview.dataAvailability.metricRecordCount} CPU metric datapoints
                  </p>
                </Card>

                <Card>
                  <p className="text-xs font-medium text-muted">Cost Records</p>
                  <p className="mt-1 text-2xl font-bold text-ink">
                    {snapshot.overview.dataAvailability.costRecordCount}
                  </p>
                  <p className="mt-1 text-xs text-muted">
                    {snapshot.overview.anomalies.totalAnomalies} detected anomaly(s)
                  </p>
                </Card>

                <Card>
                  <p className="text-xs font-medium text-muted">Recommendations</p>
                  <p className="mt-1 text-2xl font-bold text-ink">{recommendations.length}</p>
                  <p className="mt-1 text-xs text-muted">
                    Status: {snapshot.overview.recommendations.evaluationStatus}
                  </p>
                </Card>

                <Card>
                  <p className="text-xs font-medium text-muted">Financial Impact</p>
                  <p className="mt-1 text-base font-semibold text-ink">
                    {(() => {
                      const withSavings = recommendations.filter(
                        (r) => r.estimatedSavings !== null && r.currency,
                      );
                      if (withSavings.length === 0) return 'Savings not estimated';
                      const currencies = new Set(withSavings.map((r) => r.currency));
                      if (currencies.size > 1) return 'Multiple currencies';
                      const total = withSavings.reduce(
                        (sum, r) => sum + (r.estimatedSavings ?? 0),
                        0,
                      );
                      const curr = withSavings[0].currency;
                      return `${total.toFixed(2)} ${curr}`;
                    })()}
                  </p>
                  <p className="mt-1 text-xs text-muted">
                    Backend never fabricates unverified savings
                  </p>
                </Card>
              </div>

              {snapshot.overview.recommendations.evaluationStatus === 'INSUFFICIENT_DATA' && (
                <Alert variant="warning" title="Insufficient persisted data">
                  {snapshot.overview.recommendations.message} Click <strong>Sync AWS Data</strong> above to
                  persist resources and costs into PostgreSQL, then run analysis again.
                </Alert>
              )}

              {/* AI Explanation Section */}
              <Card className="border-brand-300/70 shadow-sm">
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line pb-3">
                  <div className="flex items-center gap-2">
                    <div className="flex h-7 w-7 items-center justify-center rounded-lg bg-tint text-brand-600">
                      <Sparkles className="h-4 w-4" />
                    </div>
                    <div>
                      <h3 className="text-sm font-semibold text-ink">
                        AI Explanation of Backend Findings
                      </h3>
                      <p className="text-xs text-muted">
                        Explains deterministic backend recommendations without inventing calculations
                      </p>
                    </div>
                  </div>
                  <Badge variant={snapshot.aiExplanation ? 'in-use' : 'pending'}>
                    {snapshot.aiExplanation ? 'AI Grounded' : 'AI Notice'}
                  </Badge>
                </div>

                <div className="pt-4">
                  {snapshot.aiExplanation ? (
                    <MarkdownContent content={snapshot.aiExplanation} />
                  ) : snapshot.aiError ? (
                    <Alert variant="warning" title="AI explanation temporarily unavailable">
                      <p className="text-xs">{snapshot.aiError}</p>
                      <p className="mt-1 text-xs text-muted">
                        All backend optimization recommendations below remain fully grounded.
                      </p>
                    </Alert>
                  ) : (
                    <p className="text-xs text-muted">No AI explanation recorded.</p>
                  )}
                </div>
              </Card>

              {/* Backend Recommendations List */}
              <div className="space-y-4">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div className="flex items-center gap-2">
                    <h3 className="text-base font-semibold text-ink">
                      Optimization Recommendations ({recommendations.length})
                    </h3>
                    <span className="rounded-full bg-tint px-2 py-0.5 text-xs font-medium text-brand-600">
                      Backend Engine
                    </span>
                  </div>

                  <div className="flex flex-wrap items-center gap-2">
                    <div className="flex rounded-xl border border-line bg-surface p-0.5 text-xs shadow-xs">
                      {(['All', 'HIGH', 'MEDIUM', 'LOW'] as const).map((prio) => (
                        <button
                          key={prio}
                          type="button"
                          onClick={() => setFilterPriority(prio)}
                          className={`rounded-lg px-2.5 py-1 font-medium transition-colors ${
                            filterPriority === prio
                              ? 'bg-brand-500 text-white'
                              : 'text-muted hover:text-ink'
                          }`}
                        >
                          {prio}
                        </button>
                      ))}
                    </div>

                    {recommendations.length > 0 && (
                      <Button variant="secondary" size="md" onClick={handleExportCsv}>
                        <Download className="h-4 w-4 mr-1.5" />
                        Export CSV
                      </Button>
                    )}
                  </div>
                </div>

                {filteredRecommendations.length > 0 ? (
                  <div className="space-y-3">
                    {filteredRecommendations.map((rec, idx) => (
                      <Card
                        key={`${rec.category}-${rec.resourceId || rec.service}-${idx}`}
                        className="transition-all hover:border-brand-300"
                      >
                        <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                          <div className="flex items-start gap-3">
                            <div className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-tint text-brand-600">
                              {rec.category === 'COST_ANOMALY_INVESTIGATION' ? (
                                <TrendingUp className="h-5 w-5" />
                              ) : rec.category === 'UNATTACHED_STORAGE' ? (
                                <HardDrive className="h-5 w-5" />
                              ) : (
                                <Server className="h-5 w-5" />
                              )}
                            </div>
                            <div className="space-y-1.5">
                              <div className="flex flex-wrap items-center gap-2">
                                <h4 className="text-sm font-semibold text-ink">{rec.title}</h4>
                                <Badge
                                  variant={
                                    rec.priority === 'HIGH'
                                      ? 'failed'
                                      : rec.priority === 'MEDIUM'
                                        ? 'pending'
                                        : 'stopped'
                                  }
                                >
                                  {rec.priority}
                                </Badge>
                                <Badge
                                  variant={
                                    rec.confidence === 'VERIFIED' ? 'connected' : 'in-use'
                                  }
                                >
                                  {rec.confidence}
                                </Badge>
                                <span className="rounded-md bg-app px-2 py-0.5 text-[11px] font-medium text-muted">
                                  {formatCategoryLabel(rec.category)} · {rec.service}
                                </span>
                                <span className="rounded-md bg-app px-2 py-0.5 text-[11px] font-medium text-muted">
                                  {formatSavings(rec)}
                                </span>
                              </div>

                              <p className="text-xs text-body leading-relaxed">{rec.description}</p>
                              <p className="text-xs text-muted">
                                <strong className="text-ink">Reason:</strong> {rec.reason}
                              </p>
                              <p className="text-xs text-muted font-mono">
                                <strong className="font-sans text-ink">Evidence:</strong> {rec.evidence}
                              </p>

                              <div className="mt-2 rounded-xl border border-line/80 bg-app p-2.5 text-xs">
                                <div className="flex items-start gap-1.5">
                                  <CheckCircle2 className="h-4 w-4 shrink-0 text-brand-600 mt-0.5" />
                                  <span className="text-ink">
                                    <strong className="font-semibold">Suggested Action:</strong>{' '}
                                    {rec.suggestedAction}
                                  </span>
                                </div>
                              </div>
                            </div>
                          </div>

                          <div className="shrink-0 self-start sm:self-auto">
                            {rec.resourceId ? (
                              <CopyField value={rec.resourceId} label="Resource ID" />
                            ) : (
                              <span className="rounded-md border border-line bg-app px-2.5 py-1 text-xs text-muted">
                                Service-level
                              </span>
                            )}
                          </div>
                        </div>
                      </Card>
                    ))}
                  </div>
                ) : (
                  <Card>
                    <div className="py-8 text-center">
                      <ShieldCheck className="mx-auto h-8 w-8 text-success" />
                      <p className="mt-2 text-sm font-medium text-ink">
                        {recommendations.length === 0
                          ? 'No optimization issues triggered'
                          : 'No recommendations match this priority filter'}
                      </p>
                      <p className="mt-1 text-xs text-muted">
                        {snapshot.overview.recommendations.message}
                      </p>
                    </div>
                  </Card>
                )}
              </div>
            </div>
          ) : (
            <Card>
              <div className="py-12 text-center max-w-xl mx-auto space-y-4">
                <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-tint text-brand-600 shadow-sm">
                  <Sparkles className="h-7 w-7" />
                </div>
                <div>
                  <h3 className="text-lg font-semibold text-ink">
                    Run Backend Optimization & Anomaly Analysis
                  </h3>
                  <p className="mt-1.5 text-sm text-muted">
                    Click <strong>Run Analysis</strong> above to evaluate persisted EC2/EBS inventory,
                    CloudWatch CPU history, and cost anomalies on the backend.
                  </p>
                </div>

                <div className="grid grid-cols-1 gap-3 text-left pt-2 sm:grid-cols-2">
                  <div className="flex items-start gap-2.5 rounded-xl border border-line bg-app p-3">
                    <HardDrive className="h-5 w-5 shrink-0 text-brand-500 mt-0.5" />
                    <div className="text-xs">
                      <p className="font-semibold text-ink">Storage & Stopped EC2</p>
                      <p className="text-muted">Flags unattached EBS volumes and stopped instances.</p>
                    </div>
                  </div>
                  <div className="flex items-start gap-2.5 rounded-xl border border-line bg-app p-3">
                    <Cpu className="h-5 w-5 shrink-0 text-brand-500 mt-0.5" />
                    <div className="text-xs">
                      <p className="font-semibold text-ink">Utilization & Anomalies</p>
                      <p className="text-muted">Requires sufficient CPU history and cost baselines.</p>
                    </div>
                  </div>
                </div>

                <div className="pt-2">
                  <Button variant="primary" size="md" onClick={runAnalysis} disabled={isRunning}>
                    <Sparkles className="h-4 w-4 mr-2" />
                    Start Analysis Now
                  </Button>
                </div>
              </div>
            </Card>
          )}
        </>
      )}
    </div>
  );
}
