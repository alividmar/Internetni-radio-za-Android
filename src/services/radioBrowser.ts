import { isNative } from './native';

// V APK ni lastnega strežnika, zato iščemo neposredno pri Radio Browser zrcalih
// (API dovoljuje CORS). V brskalniku s strežnikom se najprej poskusi /api proxy.
const MIRRORS = [
  'https://de1.api.radio-browser.info',
  'https://de2.api.radio-browser.info',
  'https://nl1.api.radio-browser.info',
  'https://at1.api.radio-browser.info',
  'https://fi1.api.radio-browser.info',
];

async function getJson(url: string, timeoutMs = 8000): Promise<unknown> {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch(url, { signal: ctrl.signal });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    if (!Array.isArray(data)) throw new Error('Neveljaven odgovor');
    return data;
  } finally {
    clearTimeout(timer);
  }
}

export async function searchRadioBrowser(params: URLSearchParams): Promise<unknown[]> {
  if (!isNative) {
    try {
      return (await getJson(`/api/radio-browser/search?${params.toString()}`)) as unknown[];
    } catch {
      /* ni strežnika - poskusi neposredno */
    }
  }
  const direct = new URLSearchParams(params);
  direct.set('reverse', 'true');
  direct.set('hidebroken', 'true');
  let lastErr: unknown = null;
  for (const mirror of MIRRORS) {
    try {
      return (await getJson(`${mirror}/json/stations/search?${direct.toString()}`)) as unknown[];
    } catch (e) {
      lastErr = e;
    }
  }
  throw lastErr ?? new Error('Radio Browser ni dosegljiv');
}
