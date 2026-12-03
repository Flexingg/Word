import type { CSSProperties } from 'react';
import { DEFAULT_SETTINGS, useSettings } from '../../data';
import { FONT_SIZE, LEADING, formatLeading, scriptureFont, scriptureVars } from '../../lib/settings/model';
import { Button, Card, Segmented } from '../../ui';
import { Field, RangeField, Toggle } from './Controls';
import s from './settings.module.css';

const FAMILIES = [
  { value: 'serif', label: 'Serif' },
  { value: 'sans', label: 'Sans' },
] as const;

/** Verses 16 and 17 of John 3 (BSB, public domain), laid out the way the reader will. */
function Preview() {
  const { settings } = useSettings();
  const r = settings.reader;
  const style = { ...scriptureVars(r), fontFamily: scriptureFont(r.fontFamily) } as CSSProperties;
  const verses: [number, string][] = [
    [16, 'For God so loved the world that He gave His one and only Son, that everyone who believes in Him shall not perish but have eternal life.'],
    [17, 'For God did not send His Son into the world to condemn the world, but to save the world through Him.'],
  ];
  return (
    <div className={`scripture ${s.preview}`} style={style} data-testid="reader-preview" role="img" aria-label="Preview of John 3:16-17 with your reader settings">
      {r.showHeadings && <p className={s.previewHeading}>God’s Love for the World</p>}
      {r.paragraphs ? (
        <p className={s.previewP}>
          {verses.map(([n, t]) => (
            <span key={n}>
              {r.showVerseNumbers && <sup className={s.vnum}>{n}</sup>}
              {t}{' '}
            </span>
          ))}
        </p>
      ) : (
        verses.map(([n, t]) => (
          <p key={n} className={s.previewP}>
            {r.showVerseNumbers && <sup className={s.vnum}>{n}</sup>}
            {t}
          </p>
        ))
      )}
    </div>
  );
}

export function ReaderSection() {
  const { settings, update } = useSettings();
  const r = settings.reader;
  const set = (patch: Partial<typeof r>) => void update({ reader: patch });
  return (
    <Card variant="surface" className={s.group} as="section" aria-labelledby="h-reader">
      <h2 className={s.h} id="h-reader">
        Reader
      </h2>
      <Preview />
      <Field label="Font">
        <Segmented label="Font" options={FAMILIES} value={r.fontFamily} onChange={(fontFamily) => set({ fontFamily })} fullWidth />
      </Field>
      <RangeField label="Text size" value={r.fontSize} {...FONT_SIZE} format={(v) => `${v} px`} onCommit={(fontSize) => set({ fontSize })} />
      <RangeField label="Line spacing" value={r.lineHeight} {...LEADING} format={formatLeading} onCommit={(lineHeight) => set({ lineHeight })} />
      <Toggle label="Verse numbers" checked={r.showVerseNumbers} onChange={(showVerseNumbers) => set({ showVerseNumbers })} />
      <Toggle label="Paragraph mode" hint="Off shows one verse per line" checked={r.paragraphs} onChange={(paragraphs) => set({ paragraphs })} />
      <Toggle label="Section headings" hint="Titles such as “God’s Love for the World”" checked={r.showHeadings} onChange={(showHeadings) => set({ showHeadings })} />
      <Toggle label="Tap a word for Strong’s" hint="Opens the Greek or Hebrew entry" checked={r.strongsTap} onChange={(strongsTap) => set({ strongsTap })} />
      <Toggle label="Follow along while listening" hint="Highlights and scrolls to the verse being read" checked={r.followAlong} onChange={(followAlong) => set({ followAlong })} />
      <div>
        <Button
          variant="tonal"
          onClick={() => set({ ...DEFAULT_SETTINGS.reader })}
        >
          Reset reader settings
        </Button>
      </div>
    </Card>
  );
}
