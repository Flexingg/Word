import { useEffect, useState } from 'react';
import { FALLBACK, isAndroid, resolveApk, type ApkLink } from '../lib/androidApk';
import s from './GetAndroidApp.module.css';

const DISMISS_KEY = 'word.androidBannerDismissed';

function useApkLink(enabled: boolean): ApkLink {
  const [link, setLink] = useState<ApkLink>(FALLBACK);
  useEffect(() => {
    if (!enabled) return;
    let live = true;
    void resolveApk().then((l) => live && setLink(l));
    return () => {
      live = false;
    };
  }, [enabled]);
  return link;
}

function detail(link: ApkLink) {
  if (!link.version) return 'Latest build on GitHub';
  return `Build ${link.version.replace(/^.*nightly\./, '')}${link.sizeMb ? ` · ${link.sizeMb} MB` : ''}`;
}

/**
 * "Get the Android app": only rendered on Android browsers. `banner` is a dismissible strip for the app shell (the
 * dismissal is remembered per browser); `inline` is a pill button for the sign-in screen.
 */
export function GetAndroidApp({ variant }: { variant: 'banner' | 'inline' }) {
  const android = isAndroid();
  const [dismissed, setDismissed] = useState(() => {
    try {
      return localStorage.getItem(DISMISS_KEY) === '1';
    } catch {
      return false;
    }
  });
  const show = android && !(variant === 'banner' && dismissed);
  const link = useApkLink(show);
  if (!show) return null;

  if (variant === 'inline') {
    return (
      <a className={s.inline} href={link.url} rel="noopener">
        Get the Android app
      </a>
    );
  }
  const dismiss = () => {
    setDismissed(true);
    try {
      localStorage.setItem(DISMISS_KEY, '1');
    } catch {
      /* not remembered; it hides for this visit */
    }
  };
  return (
    <aside className={s.banner} aria-label="Android app">
      <span className={s.text}>
        Word works better as the Android app
        <small>{detail(link)}</small>
      </span>
      <a className={s.get} href={link.url} rel="noopener">
        Download
      </a>
      <button type="button" className={s.close} aria-label="Dismiss" onClick={dismiss}>
        ×
      </button>
    </aside>
  );
}
