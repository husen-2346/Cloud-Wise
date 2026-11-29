/* eslint-disable react-refresh/only-export-components */
import {
  createContext,
  useContext,
  useEffect,
  useState,
  useCallback,
  type ReactNode,
} from 'react';
import {
  ApiError,
  AUTH_EXPIRED_EVENT,
  TOKEN_STORAGE_KEY,
  USER_EMAIL_STORAGE_KEY,
  USER_NAME_STORAGE_KEY,
  clearStoredSession,
  getCurrentUser,
  loginUser,
  registerUser,
} from '../services/authApi';

export interface AuthUser {
  email: string;
  name?: string;
}

export interface AuthContextType {
  user: AuthUser | null;
  token: string | null;
  isAuthenticated: boolean;
  isLoading: boolean;
  handleLogin: (email: string, password: string) => Promise<string | null>;
  handleRegisterSuccess: (account: {
    name: string;
    email: string;
    password: string;
  }) => Promise<string | null>;
  handleLogout: () => void;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

function parseJwtPayload(token: string): { sub?: string; exp?: number } | null {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) return null;
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
    return JSON.parse(atob(padded)) as { sub?: string; exp?: number };
  } catch {
    return null;
  }
}

function isTokenExpiredLocally(token: string): boolean {
  const payload = parseJwtPayload(token);
  if (!payload || typeof payload.exp !== 'number') {
    return false;
  }
  return payload.exp * 1000 <= Date.now();
}

function getInitialValidToken(): string | null {
  const savedToken = sessionStorage.getItem(TOKEN_STORAGE_KEY);
  if (!savedToken) {
    return null;
  }
  if (isTokenExpiredLocally(savedToken)) {
    clearStoredSession();
    return null;
  }
  return savedToken;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [token, setToken] = useState<string | null>(getInitialValidToken);
  // Initialize loading based on whether a non-expired token is present in storage
  const [isLoading, setIsLoading] = useState<boolean>(() =>
    Boolean(getInitialValidToken()),
  );

  // Listen for genuine 401 session expiration events from authenticatedFetch
  useEffect(() => {
    const onAuthExpired = () => {
      clearStoredSession();
      setToken(null);
      setUser(null);
      setIsLoading(false);
    };

    window.addEventListener(AUTH_EXPIRED_EVENT, onAuthExpired);
    return () => {
      window.removeEventListener(AUTH_EXPIRED_EVENT, onAuthExpired);
    };
  }, []);

  // Check session on mount
  useEffect(() => {
    const savedToken = sessionStorage.getItem(TOKEN_STORAGE_KEY);

    if (!savedToken || isTokenExpiredLocally(savedToken)) {
      return;
    }

    let cancelled = false;
    const controller = new AbortController();

    getCurrentUser(savedToken, controller.signal)
      .then((currentUser) => {
        if (cancelled) return;
        const savedName =
          sessionStorage.getItem(USER_NAME_STORAGE_KEY) ||
          currentUser.email.split('@')[0];
        sessionStorage.setItem(USER_EMAIL_STORAGE_KEY, currentUser.email);
        setToken(savedToken);
        setUser({
          email: currentUser.email,
          name: savedName,
        });
      })
      .catch((error: unknown) => {
        if (cancelled || (error instanceof DOMException && error.name === 'AbortError')) {
          return;
        }

        // Only clear stored session on genuine 401 (expired/invalid token)
        if (error instanceof ApiError && error.status === 401) {
          clearStoredSession();
          setToken(null);
          setUser(null);
          return;
        }

        // Temporary network error or 5xx: preserve token and fallback user identity
        const payload = parseJwtPayload(savedToken);
        const fallbackEmail =
          sessionStorage.getItem(USER_EMAIL_STORAGE_KEY) || payload?.sub || '';
        if (fallbackEmail) {
          const fallbackName =
            sessionStorage.getItem(USER_NAME_STORAGE_KEY) ||
            fallbackEmail.split('@')[0];
          setToken(savedToken);
          setUser({
            email: fallbackEmail,
            name: fallbackName,
          });
        }
      })
      .finally(() => {
        if (!cancelled) {
          setIsLoading(false);
        }
      });

    return () => {
      cancelled = true;
      controller.abort();
    };
  }, []);

  const handleLogin = useCallback(
    async (email: string, password: string): Promise<string | null> => {
      try {
        const response = await loginUser(email.trim().toLowerCase(), password);

        // Verify current user with new token
        const currentUser = await getCurrentUser(response.token);
        const displayName =
          response.name?.trim() || currentUser.email.split('@')[0];

        sessionStorage.setItem(TOKEN_STORAGE_KEY, response.token);
        sessionStorage.setItem(USER_NAME_STORAGE_KEY, displayName);
        sessionStorage.setItem(USER_EMAIL_STORAGE_KEY, currentUser.email);

        setToken(response.token);
        setUser({
          email: currentUser.email,
          name: displayName,
        });

        return null;
      } catch (error) {
        return error instanceof Error
          ? error.message
          : 'Login failed. Please try again.';
      }
    },
    [],
  );

  const handleRegisterSuccess = useCallback(
    async (account: {
      name: string;
      email: string;
      password: string;
    }): Promise<string | null> => {
      try {
        await registerUser({
          name: account.name.trim(),
          email: account.email.trim().toLowerCase(),
          password: account.password,
        });

        return null;
      } catch (error) {
        return error instanceof Error
          ? error.message
          : 'Registration failed. Please try again.';
      }
    },
    [],
  );

  const handleLogout = useCallback(() => {
    clearStoredSession();
    setToken(null);
    setUser(null);
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        token,
        isAuthenticated: Boolean(token && user),
        isLoading,
        handleLogin,
        handleRegisterSuccess,
        handleLogout,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextType {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
}
