import { GetAndroidApp } from '../ui/GetAndroidApp';
import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigationType } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { usePlayer } from '../lib/stores/player';
import { Icon, IconButton, ToastHost, type IconName } from '../ui';
import { FeatureBoundary } from './FeatureBoundary';
import { MiniPlayerSlot, SheetHost } from './slots';
import s from './shell.module.css';

export interface NavTab {
  to: string;
  label: string;
  icon: IconName;
  /** Match only the exact path (the Today tab at "/"). */
  end?: boolean;
}

export interface MenuItem {
  to: string;
  label: string;
  icon: IconName;
}

/** The floating glass nav island (bottom on phones, a side rail on wide screens). */
function NavIsland({ tabs }: { tabs: readonly NavTab[] }) {
  return (
    <nav className={`${s.nav} glass`} aria-label="Main">
      {tabs.map((t) => (
        <NavLink key={t.to} to={t.to} end={t.end} className={s.tab}>
          <span className={s.tabIcon}>
            <Icon name={t.icon} size={24} />
          </span>
          <span className={s.tabLabel}>{t.label}</span>
        </NavLink>
      ))}
    </nav>
  );
}

function AccountMenu({ items }: { items: readonly MenuItem[] }) {
  const { user, signOut } = useAuth();
  const [open, setOpen] = useState(false);
  const wrap = useRef<HTMLDivElement>(null);
  const location = useLocation();
  const name = user?.displayName || user?.email || 'Signed in';
  const initial = name.trim().charAt(0).toUpperCase();

  useEffect(() => setOpen(false), [location.pathname]);
  useEffect(() => {
    if (!open) return;
    const onDown = (e: PointerEvent) => {
      if (wrap.current && !wrap.current.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false);
    document.addEventListener('pointerdown', onDown);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('pointerdown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  return (
    <div className={s.menuWrap} ref={wrap}>
      <button type="button" className={s.avatarBtn} aria-label="Account menu" aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
        {user?.photoURL ? <img src={user.photoURL} alt="" referrerPolicy="no-referrer" /> : <span aria-hidden="true">{initial}</span>}
      </button>
      {open && (
        <div className={`${s.menu} glass`} role="menu" aria-label="Account">
          <div className={s.menuWho}>
            <span className={s.menuName} data-testid="user-name">
              {name}
            </span>
            {user?.email && user.email !== name && <span className={s.menuEmail}>{user.email}</span>}
          </div>
          {items.map((m) => (
            <Link key={m.to} to={m.to} role="menuitem" className={s.menuItem}>
              <Icon name={m.icon} size={20} />
              {m.label}
            </Link>
          ))}
          <button type="button" role="menuitem" className={s.menuItem} onClick={() => void signOut()}>
            <Icon name="sign-out" size={20} />
            Sign out
          </button>
        </div>
      )}
    </div>
  );
}

function Header({ menu }: { menu: readonly MenuItem[] }) {
  return (
    <header className={s.header}>
      <Link to="/" className={s.brand} aria-label="Word, home">
        <img src="/icon-192.png" alt="" width={28} height={28} className={s.brandIcon} />
        <span>Word</span>
      </Link>
      <div className={s.headerActions}>
        <IconButton to="/search" icon="search" label="Search" />
        <AccountMenu items={menu} />
      </div>
    </header>
  );
}

/** Soft pools of the brand colours drifting behind the content; brighter while audio plays (Android LivingGlow). */
function LivingGlow() {
  const playing = usePlayer((p) => p.playing);
  return <div className={playing ? `${s.glow} ${s.glowOn}` : s.glow} aria-hidden="true" />;
}

/** Routes that use the full canvas on large screens (their features lay out grids / two panes). */
const WIDE_PAGES = new Set(['', 'read', 'notes', 'plans', 'prayer', 'progress', 'books']);

export function Shell({ tabs, menu }: { tabs: readonly NavTab[]; menu: readonly MenuItem[] }) {
  const { pathname } = useLocation();
  const navType = useNavigationType();
  const prevPath = useRef<string | null>(null);
  useEffect(() => {
    const prev = prevPath.current;
    prevPath.current = pathname;
    if (prev === null) return;
    // New screens start at the top, but not when a screen only rewrites its own URL (REPLACE, e.g. the reader following
    // the visible chapter while you scroll) or moves within the reader, which positions itself.
    if (navType === 'REPLACE') return;
    if (prev.startsWith('/read') && pathname.startsWith('/read')) return;
    window.scrollTo(0, 0);
  }, [pathname, navType]);

  return (
    <div className={s.shell}>
      <a className={`sr-only ${s.skip}`} href="#main">
        Skip to content
      </a>
      <LivingGlow />
      <Header menu={menu} />
      <GetAndroidApp variant="banner" />
      <main id="main" className={`${s.main} ${WIDE_PAGES.has(pathname.split('/')[1] ?? '') ? s.mainWide : ''}`}>
        <FeatureBoundary name={pathname.split('/')[1] || 'today'}>
          <Outlet />
        </FeatureBoundary>
      </main>
      <MiniPlayerSlot />
      <NavIsland tabs={tabs} />
      <SheetHost />
      <ToastHost />
    </div>
  );
}
