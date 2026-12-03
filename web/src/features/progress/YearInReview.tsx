import { useMemo, useState } from 'react';
import { Button, Card, EmptyState, Icon, PageHeader, Spinner } from '../../ui';
import { books } from '../../lib/bible';
import { yearOf } from '../../lib/habit/dates';
import { useHabit } from '../../lib/habit/hooks';
import { summarizeYear, yearIsEmpty, yearsWithActivity, yearTotalMinutes } from '../../lib/habit/yearInReview';
import { usePlans } from '../../lib/plans/hooks';
import { toast } from '../../lib/stores';
import { formatDuration } from '../../lib/progress/heatmap';
import { yearShareText } from '../../lib/progress/share';
import s from './progress.module.css';

const VERSE_COUNTS: ReadonlyMap<number, number> = new Map(
  books.books.flatMap((b) => Array.from({ length: b.chapters }, (_, i) => [b.id * 1000 + i + 1, books.verseCount(b.id, i + 1)] as [number, number])),
);

const monthName = (m: number): string => new Intl.DateTimeFormat(undefined, { month: 'long', timeZone: 'UTC' }).format(new Date(Date.UTC(2000, m - 1, 1)));
const n = (v: number): string => v.toLocaleString('en-US');

function Stat({ id, label, value, detail }: { id: string; label: string; value: string; detail?: string }) {
  return (
    <Card variant="surface" className={s.tile} data-testid={`year-${id}`}>
      <span className={s.tileLabel}>{label}</span>
      <span className={s.tileValue} data-testid={`year-${id}-value`}>{value}</span>
      {detail && <span className={s.tileDetail}>{detail}</span>}
    </Card>
  );
}

export function YearInReview() {
  const plans = usePlans();
  const model = useHabit(plans, { heatmapWeeks: 1 });
  const { stats } = model;
  const years = useMemo(() => yearsWithActivity(stats.daily, stats.chapterEvents, plans.zone), [stats.daily, stats.chapterEvents, plans.zone]);
  const currentYear = yearOf(stats.today);
  const [picked, setPicked] = useState<number | null>(null);
  const options = years.length ? years : [currentYear];
  const year = picked !== null && options.includes(picked) ? picked : (options[0] ?? currentYear);

  const summary = useMemo(
    () => summarizeYear(year, stats.daily, stats.chapterEvents, stats.streak.runs, VERSE_COUNTS, plans.zone),
    [year, stats.daily, stats.chapterEvents, stats.streak.runs, plans.zone],
  );

  const names = {
    topBook: summary.topBook !== null ? books.name(summary.topBook) : undefined,
    busiestMonth: summary.busiestMonth !== null ? monthName(summary.busiestMonth) : undefined,
  };

  async function share() {
    const text = yearShareText(summary, names);
    try {
      if (typeof navigator.share === 'function') {
        await navigator.share({ title: `My ${year} in the Word`, text });
        return;
      }
      await navigator.clipboard.writeText(text);
      toast('Summary copied to the clipboard', { kind: 'success' });
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') return;
      toast('Could not share just now', { kind: 'error' });
    }
  }

  return (
    <div className={s.page}>
      <PageHeader
        title="Year in Review"
        subtitle="A look back at your time in the Word."
        actions={<Button to="/progress" variant="ghost" size="sm" icon="arrow-left">Progress</Button>}
      />
      {model.loading ? (
        <div className={s.loading}>
          <Spinner />
        </div>
      ) : (
        <>
          <div className={s.yearBar}>
            <label className={s.yearLabel}>
              <span>Year</span>
              <select className={s.select} value={year} onChange={(e) => setPicked(Number(e.target.value))} data-testid="year-select">
                {options.map((y) => (
                  <option key={y} value={y}>
                    {y}
                  </option>
                ))}
              </select>
            </label>
            {!yearIsEmpty(summary) && (
              <Button variant="tonal" icon="share" onClick={() => void share()}>
                Share
              </Button>
            )}
          </div>
          {yearIsEmpty(summary) ? (
            <EmptyState icon="sparkle" title={`${year} is a fresh page`} description="Read or listen to a chapter and your year will start to take shape here." action={<Button to="/read">Open the Bible</Button>} />
          ) : (
            <section className={s.yearGrid} aria-label={`${year} summary`}>
              <Card variant="tonal" className={s.yearHero} data-testid="year-hero">
                <Icon name="sparkle" size={22} />
                <span className={s.tileLabel}>Time in the Word</span>
                <span className={s.heroValue} data-testid="year-minutes-value">{formatDuration(yearTotalMinutes(summary))}</span>
                <span className={s.tileDetail}>
                  {formatDuration(summary.readMinutes)} reading, {formatDuration(summary.listenMinutes)} listening
                </span>
              </Card>
              <Stat id="days" label="Days in the Word" value={n(summary.activeDays)} />
              <Stat id="chapters" label="Chapters" value={n(summary.chaptersRead + summary.chaptersListened)} detail={`${n(summary.chaptersRead)} read, ${n(summary.chaptersListened)} listened`} />
              <Stat id="verses" label="Verses" value={n(summary.versesRead + summary.versesListened)} detail={`${n(summary.versesRead)} read, ${n(summary.versesListened)} listened`} />
              <Stat id="streak" label="Longest streak" value={summary.longestStreak === 1 ? '1 day' : `${summary.longestStreak} days`} />
              {names.topBook && <Stat id="book" label="Most-visited book" value={names.topBook} detail={`${summary.topBookChapters} ${summary.topBookChapters === 1 ? 'chapter' : 'chapters'}`} />}
              {names.busiestMonth && <Stat id="month" label="Busiest month" value={names.busiestMonth} detail={formatDuration(summary.busiestMonthMinutes)} />}
            </section>
          )}
        </>
      )}
    </div>
  );
}
