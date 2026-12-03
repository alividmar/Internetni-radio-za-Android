import { Capacitor, registerPlugin } from '@capacitor/core';
import type { PluginListenerHandle } from '@capacitor/core';

interface RadioNativePlugin {
  getIcy(options: { url: string }): Promise<{ title: string }>;
  getSystemVolume(): Promise<{ level: number }>;
  setSystemVolume(options: { level: number }): Promise<void>;
  startService(options: { station: string; title?: string; playing?: boolean }): Promise<void>;
  stopService(): Promise<void>;
  addListener(
    eventName: 'volumeChanged',
    cb: (data: { level: number }) => void
  ): Promise<PluginListenerHandle>;
  addListener(
    eventName: 'mediaAction',
    cb: (data: { action: string }) => void
  ): Promise<PluginListenerHandle>;
}

/** true samo v Android aplikaciji (APK), ne v brskalniku */
export const isNative = Capacitor.isNativePlatform();

const RadioNative = registerPlugin<RadioNativePlugin>('RadioNative');

export async function nativeGetIcyTitle(url: string): Promise<string> {
  if (!isNative) return '';
  try {
    const res = await RadioNative.getIcy({ url });
    return (res.title || '').trim();
  } catch {
    return '';
  }
}

export async function nativeSetSystemVolume(level: number): Promise<void> {
  if (!isNative) return;
  try {
    await RadioNative.setSystemVolume({ level });
  } catch (e) {
    console.warn('setSystemVolume failed:', e);
  }
}

export async function nativeGetSystemVolume(): Promise<number | null> {
  if (!isNative) return null;
  try {
    return (await RadioNative.getSystemVolume()).level;
  } catch {
    return null;
  }
}

/** Sproži se, ko uporabnik spremeni glasnost s tipkami na telefonu */
export function onSystemVolumeChange(cb: (level: number) => void): () => void {
  if (!isNative) return () => {};
  let handle: PluginListenerHandle | null = null;
  let cancelled = false;
  RadioNative.addListener('volumeChanged', (d) => cb(d.level))
    .then((h) => {
      if (cancelled) h.remove();
      else handle = h;
    })
    .catch(() => {});
  return () => {
    cancelled = true;
    handle?.remove();
  };
}

/** Zažene/posodobi storitev in obvestilo z gumbi (playing=false: ustavljeno, gumb Predvajaj) */
export async function nativeStartService(station: string, title = '', playing = true): Promise<void> {
  if (!isNative) return;
  try {
    await RadioNative.startService({ station, title, playing });
  } catch (e) {
    console.warn('startService failed:', e);
  }
}

export async function nativeStopService(): Promise<void> {
  if (!isNative) return;
  try {
    await RadioNative.stopService();
  } catch {
    /* ignore */
  }
}

export type MediaAction = 'play' | 'stop' | 'next' | 'prev';

/** Gumbi iz obvestila / zaklenjenega zaslona / slušalk */
export function onMediaAction(cb: (action: MediaAction) => void): () => void {
  if (!isNative) return () => {};
  let handle: PluginListenerHandle | null = null;
  let cancelled = false;
  RadioNative.addListener('mediaAction', (d) => cb(d.action as MediaAction))
    .then((h) => {
      if (cancelled) h.remove();
      else handle = h;
    })
    .catch(() => {});
  return () => {
    cancelled = true;
    handle?.remove();
  };
}
