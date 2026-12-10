import { useSettings } from '../../data';
import { showHiddenMargin, useHiddenMargin } from '../../lib/reader/marginHidden';
import { setPrefs, usePrefs, type Margins } from '../../lib/reader/prefs';
import { Button, Segmented } from '../../ui';
import s from './display.module.css';

export const DISPLAY_SHEET_ID = 'reader-display';

function Switch({ label, checked, onChange }: { label: string; checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className={s.row}>
      <span>{label}</span>
      <input type="checkbox" role="switch" className={s.switch} checked={checked} onChange={(e) => onChange(e.target.checked)} />
    </label>
  );
}

/** Typography and reading options. Synced settings where the schema has them, per-device prefs for the rest. */
export function DisplaySheet() {
  const { settings, update } = useSettings();
  const r = settings.reader;
  const prefs = usePrefs();
  const hidden = useHiddenMargin();
  return (
    <div className={s.wrap}>
      <div className={s.preview} aria-hidden="true">
        <span className={`scripture ${s.sample}`} style={{ ['--scripture-size' as string]: `${r.fontSize}px`, ['--scripture-leading' as string]: r.lineHeight, fontFamily: r.fontFamily === 'sans' ? 'var(--font-ui)' : undefined }}>
          For God so loved the world…
        </span>
      </div>
      <label className={s.slider}>
        <span>Text size</span>
        <input type="range" min={14} max={34} step={1} value={r.fontSize} aria-label="Text size" onChange={(e) => void update({ reader: { fontSize: Number(e.target.value) } })} />
        <output>{r.fontSize}</output>
      </label>
      <label className={s.slider}>
        <span>Line spacing</span>
        <input type="range" min={1.2} max={2.2} step={0.05} value={r.lineHeight} aria-label="Line spacing" onChange={(e) => void update({ reader: { lineHeight: Number(e.target.value) } })} />
        <output>{r.lineHeight.toFixed(2)}</output>
      </label>
      <div className={s.row}>
        <span>Typeface</span>
        <Segmented size="sm" label="Typeface" value={r.fontFamily} onChange={(v) => void update({ reader: { fontFamily: v } })} options={[{ value: 'serif', label: 'Serif' }, { value: 'sans', label: 'Sans' }]} />
      </div>
      <div className={s.row}>
        <span>Margins</span>
        <Segmented
          size="sm"
          label="Margins"
          value={prefs.margins}
          onChange={(v: Margins) => setPrefs({ margins: v })}
          options={[{ value: 'narrow', label: 'Narrow' }, { value: 'normal', label: 'Normal' }, { value: 'wide', label: 'Wide' }]}
        />
      </div>
      <div className={s.row}>
        <span>Reading mode</span>
        <Segmented size="sm" label="Reading mode" value={prefs.paged ? 'paged' : 'scroll'} onChange={(v) => setPrefs({ paged: v === 'paged' })} options={[{ value: 'scroll', label: 'Scroll' }, { value: 'paged', label: 'Paged' }]} />
      </div>
      <Switch label="Paragraphs (off: one verse per line)" checked={r.paragraphs} onChange={(v) => void update({ reader: { paragraphs: v } })} />
      <Switch label="Verse numbers" checked={r.showVerseNumbers} onChange={(v) => void update({ reader: { showVerseNumbers: v } })} />
      <Switch label="Section headings" checked={r.showHeadings} onChange={(v) => void update({ reader: { showHeadings: v } })} />
      <Switch label="Tap a word for its Strong's entry" checked={r.strongsTap} onChange={(v) => void update({ reader: { strongsTap: v } })} />
      <Switch label="Follow along while listening" checked={r.followAlong} onChange={(v) => void update({ reader: { followAlong: v } })} />
      <Switch label="Margin notes (beside the text on tablets, under it on phones)" checked={prefs.marginNotes} onChange={(v) => setPrefs({ marginNotes: v })} />
      {prefs.marginNotes && hidden.size > 0 && (
        <Button variant="tonal" size="sm" onClick={showHiddenMargin}>
          Show hidden margin notes ({hidden.size})
        </Button>
      )}
      <Switch label="Keep screen awake" checked={prefs.keepAwake} onChange={(v) => setPrefs({ keepAwake: v })} />
    </div>
  );
}
