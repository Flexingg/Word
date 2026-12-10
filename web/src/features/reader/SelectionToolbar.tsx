import { useState } from 'react';
import { HIGHLIGHT_COLORS, type HighlightColorId } from '../../data';
import { formatSelection } from '../../lib/bible';
import { Icon, type IconName } from '../../ui';
import s from './toolbar.module.css';

interface Props {
  selected: readonly number[];
  bookmarked: boolean;
  /** Colour shared by every selected verse, when there is one. */
  color?: HighlightColorId;
  onHighlight: (color: HighlightColorId | null) => void;
  onBookmark: () => void;
  onNote: () => void;
  onCopy: () => void;
  onShare: () => void;
  onListen: () => void;
  onXrefs: () => void;
  onMemorize?: () => void;
  /** "Share to circle…" (optional: hidden when absent). */
  onCircle?: () => void;
  /** "Share as image": renders the verse card and shares / downloads the PNG. */
  onImage?: () => void;
  onClear: () => void;
}

/** Floating toolbar above the nav island while verses are selected. */
export function SelectionToolbar(p: Props) {
  const [palette, setPalette] = useState(false);
  const [more, setMore] = useState(false);
  const row = (icon: IconName, label: string, onClick: () => void) => (
    <button type="button" className={s.moreRow} onClick={() => { setMore(false); onClick(); }}>
      <Icon name={icon} size={20} />
      <span>{label}</span>
    </button>
  );
  const btn = (icon: IconName, label: string, onClick: () => void, extra?: { active?: boolean; pressed?: boolean }) => (
    <button type="button" className={`${s.btn} ${extra?.active ? s.active : ''}`} aria-label={label} title={label} aria-pressed={extra?.pressed} onClick={onClick}>
      <Icon name={icon} size={22} />
    </button>
  );
  return (
    <div className={s.dock} role="toolbar" aria-label="Verse actions">
      {palette && (
        <div className={`${s.palette} glass`} role="group" aria-label="Highlight colour">
          {HIGHLIGHT_COLORS.map((c) => (
            <button
              key={c}
              type="button"
              className={`${s.swatch} ${p.color === c ? s.swatchOn : ''}`}
              style={{ background: `var(--hl-${c})` }}
              aria-label={`Highlight ${c}`}
              aria-pressed={p.color === c}
              onClick={() => {
                p.onHighlight(c);
                setPalette(false);
              }}
            />
          ))}
          <button
            type="button"
            className={s.swatch}
            aria-label="Remove highlight"
            onClick={() => {
              p.onHighlight(null);
              setPalette(false);
            }}
          >
            <Icon name="close" size={18} />
          </button>
        </div>
      )}
      {more && (
        <div className={`${s.more} glass`} role="group" aria-label="More verse actions">
          {row('listen', 'Listen from here', p.onListen)}
          {row('link', 'Cross references', p.onXrefs)}
          {p.onImage && row('share', 'Share as image', p.onImage)}
          {p.onMemorize && row('sparkle', 'Memorize', p.onMemorize)}
          {p.onCircle && row('user', 'Share to circle', p.onCircle)}
        </div>
      )}
      <div className={`${s.bar} glass`}>
        <span className={s.label} aria-live="polite">
          {formatSelection(p.selected)}
        </span>
        <div className={s.buttons}>
          {btn('highlight', 'Highlight', () => { setMore(false); setPalette((v) => !v); }, { active: palette || !!p.color, pressed: palette })}
          {btn('bookmark', p.bookmarked ? 'Remove bookmark' : 'Bookmark', p.onBookmark, { active: p.bookmarked })}
          {btn('notes', 'Add note', p.onNote)}
          {btn('copy', 'Copy', p.onCopy)}
          {btn('share', 'Share', p.onShare)}
          {btn('more', 'More actions', () => { setPalette(false); setMore((v) => !v); }, { active: more, pressed: more })}
          {btn('close', 'Clear selection', p.onClear)}
        </div>
      </div>
    </div>
  );
}
