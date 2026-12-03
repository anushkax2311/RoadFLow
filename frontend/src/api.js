const KEY = 'roadflow.session';

export function loadSession() {
  try {
    return JSON.parse(sessionStorage.getItem(KEY));
  } catch {
    return null;
  }
}

export function saveSession(session) {
  try {
    if (session) sessionStorage.setItem(KEY, JSON.stringify(session));
    else sessionStorage.removeItem(KEY);
  } catch {
    // Storage can be unavailable. The user then logs in again after a reload.
  }
}

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

/** Calls the backend and throws an ApiError carrying the server's reason. */
export function createApi(token, onExpired) {
  // With file set, a successful reply is returned as a file instead of JSON.
  return async function api(path, { method = 'GET', body, file = false } = {}) {
    let res;
    try {
      res = await fetch(path, {
        method,
        headers: {
          ...(body && { 'Content-Type': 'application/json' }),
          ...(token && { Authorization: `Bearer ${token}` }),
        },
        body: body && JSON.stringify(body),
      });
    } catch {
      throw new ApiError(0, 'Cannot reach the server');
    }
    if (res.ok && file) return res.blob();
    const data = await res.json().catch(() => null);
    if (!res.ok) {
      if (res.status === 401 && token) onExpired?.();
      throw new ApiError(res.status, data?.message ?? `Request failed (${res.status})`);
    }
    return data;
  };
}
