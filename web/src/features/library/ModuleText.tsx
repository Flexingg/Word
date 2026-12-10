import { useMemo } from 'react';
import { parseBlocks, type BookBlock, type Style } from '../../lib/books/markup';
import s from './library.module.css';

const CLASS: Record<Style, string> = { bold: s.bold!, italic: s.italic!, smallCaps: s.smallCaps!, super: s.sup! };

interface Run {
  text: string;
  styles: Style[];
}

/** Cuts a block's text at every span boundary so each run carries the set of styles that cover it. */
function runsOf(block: BookBlock): Run[] {
  const cuts = new Set<number>([0, block.text.length]);
  for (const sp of block.spans) {
    cuts.add(sp.start);
    cuts.add(sp.end);
  }
  const points = [...cuts].filter((c) => c >= 0 && c <= block.text.length).sort((a, b) => a - b);
  const runs: Run[] = [];
  for (let i = 0; i + 1 < points.length; i++) {
    const from = points[i]!;
    const to = points[i + 1]!;
    runs.push({ text: block.text.slice(from, to), styles: block.spans.filter((sp) => sp.start <= from && sp.end >= to).map((sp) => sp.style) });
  }
  return runs;
}

/** A module entry's marked-up text (Mk) as paragraphs, headings and styled runs. */
export function ModuleText({ raw, scripture }: { raw: string; scripture?: boolean }) {
  const blocks = useMemo(() => parseBlocks(raw), [raw]);
  return (
    <div className={`${s.mtext} ${scripture ? 'scripture' : ''}`}>
      {blocks.map((b, i) => {
        const inner = runsOf(b).map((r, k) =>
          r.styles.length === 0 ? (
            r.text
          ) : (
            <span key={k} className={r.styles.map((x) => CLASS[x]).join(' ')}>
              {r.text}
            </span>
          ),
        );
        if (b.kind === 'heading') return <h4 key={i} className={s.mHeading}>{inner}</h4>;
        if (b.kind === 'subheading') return <h5 key={i} className={s.mSubheading}>{inner}</h5>;
        return (
          <p key={i} className={b.kind === 'poetry' ? s.mPoetry : s.mPara}>
            {inner}
          </p>
        );
      })}
    </div>
  );
}
