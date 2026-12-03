import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router';
import { useCollection } from '../../data';
import { books, readPath } from '../../lib/bible';
import { closeSheet } from '../../lib/stores';
import { Icon, Tabs } from '../../ui';
import s from './picker.module.css';

export const PICKER_SHEET_ID = 'book-picker';

/** Book list (OT/NT tabs) -> chapter grid, with chapters you have read tinted. */
export function BookPicker({ book, chapter }: { book: number; chapter: number }) {
  const navigate = useNavigate();
  const cur = books.get(book);
  const [tab, setTab] = useState<'OT' | 'NT'>(cur?.testament ?? 'OT');
  const [picked, setPicked] = useState<number | null>(null);
  const { docs } = useCollection('chapterProgress');
  const readSet = useMemo(() => {
    const set = new Set<number>();
    for (const d of docs) if ((d.readCount ?? 0) > 0 || d.readAt) set.add(Number(d.id));
    return set;
  }, [docs]);

  const go = (b: number, c: number) => {
    closeSheet(PICKER_SHEET_ID);
    navigate(readPath({ book: b, chapter: c }));
  };

  const readIn = (b: number, n: number) => {
    let r = 0;
    for (let c = 1; c <= n; c++) if (readSet.has(b * 1000 + c)) r++;
    return r;
  };

  if (picked !== null) {
    const b = books.must(picked);
    return (
      <div className={s.wrap}>
        <button type="button" className={s.back} onClick={() => setPicked(null)}>
          <Icon name="chevron-left" size={18} />
          {b.name}
        </button>
        <div className={s.chapters} role="group" aria-label={`${b.name} chapters`}>
          {Array.from({ length: b.chapters }, (_, i) => i + 1).map((c) => (
            <button
              key={c}
              type="button"
              className={[s.chapter, readSet.has(b.id * 1000 + c) ? s.read : '', b.id === book && c === chapter ? s.current : ''].filter(Boolean).join(' ')}
              aria-label={`${b.name} ${c}${readSet.has(b.id * 1000 + c) ? ', read' : ''}`}
              aria-current={b.id === book && c === chapter ? 'true' : undefined}
              onClick={() => go(b.id, c)}
            >
              {c}
            </button>
          ))}
        </div>
      </div>
    );
  }

  const list = books.books.filter((b) => b.testament === tab);
  return (
    <div className={s.wrap}>
      <Tabs
        label="Testament"
        value={tab}
        onChange={setTab}
        tabs={[
          { value: 'OT', label: 'Old Testament' },
          { value: 'NT', label: 'New Testament' },
        ]}
      />
      <div className={s.books} role="tabpanel" aria-label={tab === 'OT' ? 'Old Testament books' : 'New Testament books'}>
        {list.map((b) => {
          const r = readIn(b.id, b.chapters);
          return (
            <button key={b.id} type="button" className={`${s.book} ${b.id === book ? s.current : ''}`} onClick={() => (b.chapters === 1 ? go(b.id, 1) : setPicked(b.id))}>
              <span className={s.bookName}>{b.name}</span>
              <span className={s.bookMeta}>
                {r > 0 ? `${r}/${b.chapters} read` : `${b.chapters} ${b.chapters === 1 ? 'chapter' : 'chapters'}`}
              </span>
              <span className={s.bar} aria-hidden="true">
                <span style={{ width: `${(r / b.chapters) * 100}%` }} />
              </span>
            </button>
          );
        })}
      </div>
    </div>
  );
}
