/** Plan model: port of Android `PlanModels.kt`. Plans work in whole chapters. */
export interface ChapterRef {
  book: number;
  chapter: number;
}

/** One reading in a plan day, e.g. label "Old Testament", reference "Genesis 1-3". */
export interface PlanSection {
  label: string;
  reference: string;
  chapters: ChapterRef[];
}

export interface PlanDay {
  day: number;
  sections: PlanSection[];
}

export interface Plan {
  id: string;
  name: string;
  description: string;
  icon: string;
  days: PlanDay[];
  startMode: string;
  custom: boolean;
}

/** A day whose readings were moved elsewhere by a catch-up; it is never due. */
export const isEmptyDay = (d: PlanDay): boolean => d.sections.length === 0;
export const dayChapters = (d: PlanDay): ChapterRef[] => d.sections.flatMap((s) => s.chapters);
export const totalDays = (p: Plan): number => p.days.length;
export const planDay = (p: Plan, n: number): PlanDay | undefined => {
  const at = p.days[n - 1];
  return at && at.day === n ? at : p.days.find((d) => d.day === n);
};
export const allChapters = (p: Plan): ChapterRef[] => p.days.flatMap(dayChapters);

export type DayStatus = 'done' | 'today' | 'missed' | 'upcoming' | 'moved';

export const sameChapter = (a: ChapterRef, b: ChapterRef): boolean => a.book === b.book && a.chapter === b.chapter;
export const chapterKey = (c: ChapterRef): number => c.book * 1000 + c.chapter;

export function makePlan(p: Partial<Plan> & Pick<Plan, 'id' | 'name' | 'days'>): Plan {
  return { description: '', icon: 'menu_book', startMode: 'subscription', custom: false, ...p };
}
