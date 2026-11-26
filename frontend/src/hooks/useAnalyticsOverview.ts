import { useState, useEffect, useCallback, useRef } from 'react';
import { useAuth } from '../context/AuthContext';
import {
  fetchAnalyticsOverview,
  type AnalyticsOverviewResponse,
  type ForecastMethod,
} from '../services/analyticsApi';

export function useAnalyticsOverview(
  connectionId: number | null,
  forecastMethod: ForecastMethod = 'SEASONAL_NAIVE',
  horizonDays: number = 7,
) {
  const { token } = useAuth();
  const [data, setData] = useState<AnalyticsOverviewResponse | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const requestSeqRef = useRef(0);

  const refetch = useCallback(async () => {
    const reqId = ++requestSeqRef.current;

    if (!token || connectionId === null) {
      setData(null);
      setError(null);
      setIsLoading(false);
      return;
    }

    // Clear any stale data from a previously selected connection immediately
    setData((prev) => (prev?.connectionId === connectionId ? prev : null));
    setIsLoading(true);
    setError(null);
    try {
      const response = await fetchAnalyticsOverview(
        token,
        connectionId,
        forecastMethod,
        horizonDays,
      );
      if (reqId === requestSeqRef.current) {
        setData(response);
      }
    } catch (err) {
      if (reqId === requestSeqRef.current) {
        setError(err instanceof Error ? err.message : 'Failed to load analytics overview.');
        setData(null);
      }
    } finally {
      if (reqId === requestSeqRef.current) {
        setIsLoading(false);
      }
    }
  }, [token, connectionId, forecastMethod, horizonDays]);

  useEffect(() => {
    let cancelled = false;
    queueMicrotask(() => {
      if (!cancelled) {
        void refetch();
      }
    });
    return () => {
      cancelled = true;
    };
  }, [refetch]);

  const safeAnalytics =
    data && connectionId !== null && data.connectionId === connectionId ? data : null;

  return {
    analytics: safeAnalytics,
    isLoading,
    error,
    refetch,
  };
}
