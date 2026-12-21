const COMMIT = /^[0-9a-f]{7,40}$/;

/**
 * Reads the commit of the running backend from GET {baseUrl}/version
 * (docs/contract/get-version.md). Sent without the session token: the endpoint is public, and a
 * stale token would make the backend answer 401. Any failure gives null.
 */
export async function fetchCommit(
  baseUrl: string,
  fetchImpl: typeof fetch = (input, init) => globalThis.fetch(input, init),
): Promise<string | null> {
  try {
    const response = await fetchImpl(`${baseUrl}/version`, {
      headers: { Accept: 'application/json' },
    });
    if (!response.ok) return null;
    const body = (await response.json()) as { commit?: unknown } | null;
    return typeof body?.commit === 'string' && COMMIT.test(body.commit) ? body.commit : null;
  } catch {
    return null;
  }
}

/** The commit of the deployed API (same origin, under VITE_API_BASE_URL). */
export function loadDeployedCommit(): Promise<string | null> {
  return fetchCommit(import.meta.env.VITE_API_BASE_URL ?? '');
}
