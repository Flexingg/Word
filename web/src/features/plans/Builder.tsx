import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router';
import { Button, Card, Chip, PageHeader, Segmented } from '../../ui';
import { useWriter } from '../../data';
import { books } from '../../lib/bible';
import { addDays, formatDate, isValidDate } from '../../lib/habit/dates';
import { chaptersInRange, chaptersOfBooks, describeChapterList, loadWeights, type Weights } from '../../lib/plans/catalog';
import { encodePlan } from '../../lib/plans/json';
import { usePlans } from '../../lib/plans/hooks';
import { dayChapters, type Plan } from '../../lib/plans/model';
import { daysBetweenInclusive, daysForChaptersPerDay, split, toPlan, type Balance } from '../../lib/plans/splitter';
import { toast } from '../../lib/stores';
import s from './plans.module.css';

type Source = 'books' | 'range';
type Pace = 'per_day' | 'date';

const GROUPS: { label: string; ids: number[] }[] = [
  { label: 'Old Testament', ids: books.ot().map((b) => b.id) },
  { label: 'New Testament', ids: books.nt().map((b) => b.id) },
  { label: 'Gospels', ids: [40, 41, 42, 43] },
  { label: 'Psalms', ids: [19] },
  { label: 'Wisdom', ids: [18, 19, 20, 21, 22] },
];

/** Pure preview computation (mirrors Android PlanBuilderViewModel.compute). */
export interface BuilderInput {
  name: string;
  source: Source;
  selected: Set<number>;
  startBook: number;
  startChapter: number;
  endBook: number;
  endChapter: number;
  pace: Pace;
  endDate: string;
  perDay: number;
  balance: Balance;
}

export function computePreview(i: BuilderInput, today: string, w: Weights) {
  const chapters =
    i.source === 'books'
      ? chaptersOfBooks(i.selected)
      : i.endBook < i.startBook || (i.endBook === i.startBook && i.endChapter < i.startChapter)
        ? null
        : chaptersInRange(i.startBook, i.startChapter, i.endBook, i.endChapter);
  if (chapters === null) return { issue: 'The end of the range comes before the start. Try swapping them.' as string };
  if (chapters.length === 0) return { issue: 'Choose at least one book to begin.' as string };
  const weight = i.balance === 'verses' ? w.verses : w.minutes;
  const totalMinutes = chapters.reduce((a, c) => a + w.minutes(c), 0);
  let days: number;
  if (i.pace === 'date') {
    if (!isValidDate(i.endDate)) return { issue: 'Pick the date you would like to finish by.' as string, chapterCount: chapters.length };
    if (i.endDate < today) return { issue: 'That date has already passed. Pick today or a day ahead.' as string, chapterCount: chapters.length };
    days = daysBetweenInclusive(today, i.endDate);
  } else days = daysForChaptersPerDay(chapters.length, i.perDay);
  const groups = split(chapters, days, weight);
  const name = i.name.trim() || 'My reading plan';
  const plan = toPlan('preview', name, describeChapterList(chapters), 'edit_note', groups, (id) => books.name(id));
  if (plan.days.length === 0) return { issue: 'We could not build a plan from these choices.' as string };
  return {
    plan,
    chapterCount: chapters.length,
    minutesPerDay: Math.max(1, Math.round(totalMinutes / plan.days.length)),
    note: i.pace === 'date' && days > chapters.length ? 'That is more days than chapters, so it becomes one chapter a day.' : undefined,
  };
}

export function Builder() {
  const navigate = useNavigate();
  const plans = usePlans();
  const writer = useWriter('customPlans');
  const [weights, setWeights] = useState<Weights | null>(null);
  useEffect(() => {
    let live = true;
    loadWeights().then((w) => live && setWeights(w));
    return () => {
      live = false;
    };
  }, []);
  const [input, setInput] = useState<BuilderInput>({
    name: 'My reading plan',
    source: 'books',
    selected: new Set(),
    startBook: 1,
    startChapter: 1,
    endBook: 1,
    endChapter: books.chapterCount(1),
    pace: 'per_day',
    endDate: addDays(plans.today, 29),
    perDay: 3,
    balance: 'minutes',
  });
  const [saving, setSaving] = useState(false);
  const set = (p: Partial<BuilderInput>) => setInput((x) => ({ ...x, ...p }));
  const toggleBook = (id: number) =>
    setInput((x) => {
      const sel = new Set(x.selected);
      if (sel.has(id)) sel.delete(id);
      else sel.add(id);
      return { ...x, selected: sel };
    });
  const toggleGroup = (ids: number[]) =>
    setInput((x) => {
      const sel = new Set(x.selected);
      const all = ids.every((id) => sel.has(id));
      for (const id of ids) all ? sel.delete(id) : sel.add(id);
      return { ...x, selected: sel };
    });

  const preview = useMemo(() => (weights ? computePreview(input, plans.today, weights) : null), [input, plans.today, weights]);
  const plan: Plan | undefined = preview && 'plan' in preview ? preview.plan : undefined;

  async function save() {
    if (!plan) return;
    setSaving(true);
    try {
      const id = `custom-${crypto.randomUUID().slice(0, 8)}`;
      const saved: Plan = { ...plan, id, name: input.name.trim() || 'My reading plan', custom: true };
      writer.put({ name: saved.name, description: saved.description, icon: saved.icon, json: encodePlan(saved) }, id).done.catch(() => toast('Could not save the plan. Please try again.', { kind: 'error' }));
      toast('Plan saved', { kind: 'success' });
      navigate(`/plans/${encodeURIComponent(id)}`);
    } catch {
      toast('Could not save the plan. Please try again.', { kind: 'error' });
    } finally {
      setSaving(false);
    }
  }

  const bookOptions = books.books;
  const chapterOptions = (b: number) => Array.from({ length: books.chapterCount(b) }, (_, i) => i + 1);

  return (
    <>
      <PageHeader title="Build a plan" subtitle="Pick what to read, then how fast" />
      <Card variant="surface" className={s.block}>
        <label className={s.field}>
          <span>Name</span>
          <input type="text" value={input.name} maxLength={60} onChange={(e) => set({ name: e.target.value })} />
        </label>
        <Segmented<Source>
          label="What to read"
          value={input.source}
          onChange={(source) => set({ source })}
          options={[
            { value: 'books', label: 'Books' },
            { value: 'range', label: 'A range' },
          ]}
        />
        {input.source === 'books' ? (
          <>
            <div className={s.chips} role="group" aria-label="Quick picks">
              {GROUPS.map((g) => (
                <Chip key={g.label} selected={g.ids.every((id) => input.selected.has(id))} onClick={() => toggleGroup(g.ids)}>
                  {g.label}
                </Chip>
              ))}
            </div>
            <div className={s.chips} role="group" aria-label="Books">
              {bookOptions.map((b) => (
                <Chip key={b.id} selected={input.selected.has(b.id)} onClick={() => toggleBook(b.id)}>
                  {b.name}
                </Chip>
              ))}
            </div>
          </>
        ) : (
          <div className={s.rangeGrid}>
            <label className={s.field}>
              <span>From book</span>
              <select value={input.startBook} onChange={(e) => set({ startBook: Number(e.target.value), startChapter: 1 })}>
                {bookOptions.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </select>
            </label>
            <label className={s.field}>
              <span>Chapter</span>
              <select aria-label="Start chapter" value={input.startChapter} onChange={(e) => set({ startChapter: Number(e.target.value) })}>
                {chapterOptions(input.startBook).map((c) => (
                  <option key={c} value={c}>
                    {c}
                  </option>
                ))}
              </select>
            </label>
            <label className={s.field}>
              <span>To book</span>
              <select
                value={input.endBook}
                onChange={(e) => set({ endBook: Number(e.target.value), endChapter: books.chapterCount(Number(e.target.value)) })}
              >
                {bookOptions.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </select>
            </label>
            <label className={s.field}>
              <span>Chapter</span>
              <select aria-label="End chapter" value={input.endChapter} onChange={(e) => set({ endChapter: Number(e.target.value) })}>
                {chapterOptions(input.endBook).map((c) => (
                  <option key={c} value={c}>
                    {c}
                  </option>
                ))}
              </select>
            </label>
          </div>
        )}
      </Card>

      <Card variant="surface" className={s.block}>
        <Segmented<Pace>
          label="Pace"
          value={input.pace}
          onChange={(pace) => set({ pace })}
          options={[
            { value: 'per_day', label: 'Chapters per day' },
            { value: 'date', label: 'Finish by a date' },
          ]}
        />
        {input.pace === 'per_day' ? (
          <label className={s.field}>
            <span>Chapters a day</span>
            <input type="number" min={1} max={10} value={input.perDay} onChange={(e) => set({ perDay: Math.min(10, Math.max(1, Number(e.target.value) || 1)) })} />
          </label>
        ) : (
          <label className={s.field}>
            <span>Finish by</span>
            <input type="date" min={plans.today} value={input.endDate} onChange={(e) => set({ endDate: e.target.value })} />
          </label>
        )}
        <Segmented<Balance>
          label="Balance days by"
          value={input.balance}
          onChange={(balance) => set({ balance })}
          options={[
            { value: 'minutes', label: 'Listening minutes' },
            { value: 'verses', label: 'Verse count' },
          ]}
        />
      </Card>

      <Card variant="tonal" className={s.block} data-testid="builder-preview" aria-live="polite">
        {!preview ? (
          <p className={s.muted}>Preparing...</p>
        ) : plan ? (
          <>
            <h2 className={s.h2}>{plan.days.length} days</h2>
            <p>
              {'chapterCount' in preview ? preview.chapterCount : 0} chapters, about {'minutesPerDay' in preview ? preview.minutesPerDay : 0} minutes a day.
              {input.pace === 'date' ? ` Finishing ${formatDate(input.endDate)}.` : ''}
            </p>
            {'note' in preview && preview.note && <p className={s.muted}>{preview.note}</p>}
            <p className={s.muted}>
              Day 1: {plan.days[0]?.sections.map((x) => x.reference).join(', ')} ({dayChapters(plan.days[0]!).length} chapters)
            </p>
          </>
        ) : (
          <p>{'issue' in preview ? preview.issue : ''}</p>
        )}
      </Card>
      <Button onClick={save} disabled={!plan} loading={saving} icon="check">
        Save plan
      </Button>
    </>
  );
}
