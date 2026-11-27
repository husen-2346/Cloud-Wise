import { authenticatedFetch } from './authApi';

export type DetectionStatus = 'EVALUATED' | 'INSUFFICIENT_DATA';
export type ForecastMethod = 'SEASONAL_NAIVE' | 'HOLT_WINTERS_ADDITIVE';
export type ForecastStatus = 'FORECASTED' | 'INSUFFICIENT_DATA';
export type RecommendationCategory =
  | 'UNDERUTILIZED_COMPUTE'
  | 'STOPPED_INSTANCE_STORAGE'
  | 'UNATTACHED_STORAGE'
  | 'COST_ANOMALY_INVESTIGATION';
export type RecommendationConfidence = 'VERIFIED' | 'INVESTIGATION_REQUIRED';
export type RecommendationPriority = 'HIGH' | 'MEDIUM' | 'LOW';

export interface DataAvailabilitySummary {
  hasCostData: boolean;
  costRecordCount: number;
  distinctServiceGroups: number;
  hasResourceInventory: boolean;
  resourceCount: number;
  hasMetricTelemetry: boolean;
  metricRecordCount: number;
  summaryMessage: string;
}

export interface AnomalyDetectionResult {
  date: string;
  actualCost: number;
  historicalMedian: number;
  mad: number;
  modifiedZScore: number | null;
  anomaly: boolean;
  severity: string;
  currency: string;
  message: string;
}

export interface AnomalyEvaluation {
  date: string;
  status: DetectionStatus;
  result: AnomalyDetectionResult | null;
  message: string;
}

export interface ServiceAnomalyGroupResponse {
  service: string;
  currency: string;
  observationCount: number;
  status: DetectionStatus;
  anomalyCount: number;
  evaluations: AnomalyEvaluation[];
  message: string;
}

export interface AnomalyOverviewResponse {
  connectionId: number;
  accountId: string | null;
  analyzedAt: string;
  overallStatus: DetectionStatus;
  totalAnomalies: number;
  dataAvailability: DataAvailabilitySummary;
  serviceGroups: ServiceAnomalyGroupResponse[];
  message: string;
}

export interface ForecastPoint {
  date: string;
  predictedCost: number;
  currency: string;
}

export interface ForecastResult {
  status: ForecastStatus;
  method: ForecastMethod;
  currency: string | null;
  points: ForecastPoint[];
  message: string;
}

export interface ServiceForecastGroupResponse {
  service: string;
  currency: string;
  observationCount: number;
  forecast: ForecastResult;
}

export interface ForecastOverviewResponse {
  connectionId: number;
  accountId: string | null;
  analyzedAt: string;
  overallStatus: ForecastStatus;
  method: ForecastMethod;
  horizonDays: number;
  dataAvailability: DataAvailabilitySummary;
  serviceGroups: ServiceForecastGroupResponse[];
  message: string;
}

export interface OptimizationRecommendation {
  resourceId: string | null;
  service: string;
  category: RecommendationCategory;
  title: string;
  description: string;
  reason: string;
  evidence: string;
  confidence: RecommendationConfidence;
  priority: RecommendationPriority;
  estimatedSavings: number | null;
  currency: string | null;
  suggestedAction: string;
}

export interface RecommendationsOverviewResponse {
  connectionId: number;
  accountId: string | null;
  analyzedAt: string;
  evaluationStatus: 'EVALUATED' | 'INSUFFICIENT_DATA';
  dataAvailability: DataAvailabilitySummary;
  recommendations: OptimizationRecommendation[];
  message: string;
}

export interface AnalyticsOverviewResponse {
  connectionId: number;
  accountId: string | null;
  analyzedAt: string;
  dataAvailability: DataAvailabilitySummary;
  anomalies: AnomalyOverviewResponse;
  forecast: ForecastOverviewResponse;
  recommendations: RecommendationsOverviewResponse;
}

export interface DailyCostObservation {
  date: string;
  amount: number;
  currency: string;
}

export interface DemoServiceCostHistory {
  service: string;
  currency: string;
  observations: DailyCostObservation[];
}

export interface DemoResourceSummary {
  resourceId: string;
  resourceType: string;
  resourceName: string | null;
  state: string;
  region: string;
  availabilityZone: string;
}

export interface DemoAnalyticsResponse {
  demoMode: boolean;
  dataSource: string;
  synthetic: boolean;
  readOnly: boolean;
  referenceDate: string;
  dataSourceLabel: string;
  disclaimer: string;
  totalHistoricalCost: number;
  currency: string;
  historicalSeries: DemoServiceCostHistory[];
  resources: DemoResourceSummary[];
  overview: AnalyticsOverviewResponse;
}

async function handleAnalyticsResponse<T>(response: Response): Promise<T> {
  const contentType = response.headers.get('content-type') || '';
  const isJson = contentType.includes('application/json');

  if (!response.ok) {
    let detail = '';
    try {
      if (isJson) {
        const json = await response.json();
        detail = json.message || json.error || '';
      } else {
        detail = await response.text();
      }
    } catch {
      // Ignore parse errors
    }

    if (response.status === 403) {
      throw new Error(detail || 'You do not have permission to access analytics for this connection.');
    }
    if (response.status === 404) {
      throw new Error(detail || 'Connected AWS account not found.');
    }
    if (response.status === 400) {
      throw new Error(detail || 'Invalid analytics request or account is not in CONNECTED state.');
    }
    if (response.status >= 500) {
      throw new Error(detail || 'Analytics engine is temporarily unavailable. Please try again.');
    }
    throw new Error(detail || `Analytics request failed with status ${response.status}.`);
  }

  return (await response.json()) as T;
}

export async function fetchAnalyticsOverview(
  token: string,
  connectionId: number,
  forecastMethod: ForecastMethod = 'SEASONAL_NAIVE',
  horizonDays: number = 7,
): Promise<AnalyticsOverviewResponse> {
  const params = new URLSearchParams({
    forecastMethod,
    horizonDays: String(horizonDays),
  });
  const response = await authenticatedFetch(
    `/api/analytics/connections/${connectionId}/overview?${params.toString()}`,
    token,
  );
  return handleAnalyticsResponse<AnalyticsOverviewResponse>(response);
}

export async function fetchAnomalies(
  token: string,
  connectionId: number,
): Promise<AnomalyOverviewResponse> {
  const response = await authenticatedFetch(
    `/api/analytics/connections/${connectionId}/anomalies`,
    token,
  );
  return handleAnalyticsResponse<AnomalyOverviewResponse>(response);
}

export async function fetchForecast(
  token: string,
  connectionId: number,
  method: ForecastMethod = 'SEASONAL_NAIVE',
  horizonDays: number = 7,
): Promise<ForecastOverviewResponse> {
  const params = new URLSearchParams({
    method,
    horizonDays: String(horizonDays),
  });
  const response = await authenticatedFetch(
    `/api/analytics/connections/${connectionId}/forecast?${params.toString()}`,
    token,
  );
  return handleAnalyticsResponse<ForecastOverviewResponse>(response);
}

export async function fetchRecommendations(
  token: string,
  connectionId: number,
): Promise<RecommendationsOverviewResponse> {
  const response = await authenticatedFetch(
    `/api/analytics/connections/${connectionId}/recommendations`,
    token,
  );
  return handleAnalyticsResponse<RecommendationsOverviewResponse>(response);
}

export async function fetchDemoAnalyticsOverview(
  token: string,
  forecastMethod: ForecastMethod = 'SEASONAL_NAIVE',
  horizonDays: number = 7,
): Promise<DemoAnalyticsResponse> {
  const params = new URLSearchParams({
    forecastMethod,
    horizonDays: String(horizonDays),
  });
  const response = await authenticatedFetch(
    `/api/analytics/demo/overview?${params.toString()}`,
    token,
  );
  return handleAnalyticsResponse<DemoAnalyticsResponse>(response);
}
