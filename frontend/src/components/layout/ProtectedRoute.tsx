import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { Logo } from '../brand/Logo';
import { Spinner } from '../ui/Spinner';

interface ProtectedRouteProps {
  redirectIfAuthenticated?: boolean;
}

function getSafeRedirect(state: unknown): string {
  const candidate = (state as { redirectTo?: unknown } | null)?.redirectTo;
  if (typeof candidate === 'string' && candidate.startsWith('/app/')) {
    return candidate;
  }
  return '/app/overview';
}

export function ProtectedRoute({
  redirectIfAuthenticated = false,
}: ProtectedRouteProps) {
  const { isAuthenticated, isLoading } = useAuth();
  const location = useLocation();

  // Show branded loading screen while verifying session
  if (isLoading) {
    return (
      <div className="min-h-screen bg-app flex flex-col items-center justify-center p-6">
        <Logo size="lg" className="mb-6 animate-pulse" />
        <div className="flex items-center gap-3 text-muted text-sm font-medium">
          <Spinner size="sm" />
          <span>Validating session...</span>
        </div>
      </div>
    );
  }

  // If page is for unauthenticated only (e.g. /login, /register)
  if (redirectIfAuthenticated) {
    if (isAuthenticated) {
      return <Navigate to={getSafeRedirect(location.state)} replace />;
    }
    return <Outlet />;
  }

  // If page is protected and user is not authenticated
  if (!isAuthenticated) {
    return (
      <Navigate
        to="/login"
        replace
        state={{ redirectTo: `${location.pathname}${location.search}` }}
      />
    );
  }

  return <Outlet />;
}
