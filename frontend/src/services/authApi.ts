
const API_BASE_URL = '/api/auth';

export const TOKEN_STORAGE_KEY = 'cloudwise_token';
export const USER_NAME_STORAGE_KEY = 'cloudwise_user_name';
export const USER_EMAIL_STORAGE_KEY = 'cloudwise_user_email';
export const AUTH_EXPIRED_EVENT = 'cloudwise:auth-expired';

export class ApiError extends Error {
  readonly status: number;

  constructor(message: string, status: number) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

export function clearStoredSession(): void {
  sessionStorage.removeItem(TOKEN_STORAGE_KEY);
  sessionStorage.removeItem(USER_NAME_STORAGE_KEY);
  sessionStorage.removeItem(USER_EMAIL_STORAGE_KEY);
}

export function notifyAuthExpired(): void {
  clearStoredSession();
  window.dispatchEvent(new Event(AUTH_EXPIRED_EVENT));
}

export interface RegisterRequest {
  name: string;
  email: string;
  password: string;
}

export interface AuthResponse {
  id: number;
  name: string;
  email: string;
  message: string;
}

export interface LoginResponse {
  id: number;
  name: string;
  email: string;
  token: string;
  tokenType: string;
}

async function readResponse<T>(response: Response): Promise<T> {
  const data = await response.json().catch(() => null);

  if (!response.ok) {
    const message =
      data?.message ||
      data?.error ||
      (response.status === 401
        ? 'Invalid email or password.'
        : response.status === 400
          ? 'Please check the information you entered.'
          : response.status >= 500
            ? 'Server error. Please try again later.'
            : `Request failed with status ${response.status}`);

    throw new ApiError(message, response.status);
  }

  return data as T;
}

export async function registerUser(
  request: RegisterRequest,
): Promise<AuthResponse> {
  const response = await fetch(`${API_BASE_URL}/register`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(request),
  });

  return readResponse<AuthResponse>(response);
}

export async function loginUser(
  email: string,
  password: string,
): Promise<LoginResponse> {
  const response = await fetch(`${API_BASE_URL}/login`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ email, password }),
  });

  return readResponse<LoginResponse>(response);
}

export async function getCurrentUser(
  token: string,
  signal?: AbortSignal,
): Promise<{ email: string }> {
  const response = await fetch(`${API_BASE_URL}/me`, {
    headers: {
      Authorization: `Bearer ${token}`,
    },
    signal,
  });

  return readResponse<{ email: string }>(response);
}

export async function authenticatedFetch(
  path: string,
  token: string,
  init: RequestInit = {},
): Promise<Response> {
  const headers = new Headers(init.headers);
  headers.set('Authorization', `Bearer ${token}`);

  const response = await fetch(path, {
    ...init,
    headers,
  });

  if (response.status === 401) {
    notifyAuthExpired();
    throw new ApiError('Your session has expired. Please log in again.', 401);
  }

  return response;
}
