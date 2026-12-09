import { useMemo } from 'react';
import { useCollection, type Doc } from '../../data';
import { sortedItems, type CatechismItem } from '../../lib/catechism/model';

/** My catechisms, newest edit first. */
export function useCatechisms() {
  const c = useCollection('catechisms');
  const docs = useMemo(() => [...c.docs].sort((a, b) => b.updated.getTime() - a.updated.getTime()), [c.docs]);
  return { ...c, docs };
}

export function useCatechism(id: string | undefined): { cat: Doc<'catechisms'> | undefined; loading: boolean } {
  const { docs, loading } = useCatechisms();
  return { cat: useMemo(() => docs.find((d) => d.id === id), [docs, id]), loading };
}

/** All memory cards (verses and catechism items). */
export function useCards() {
  return useCollection('memoryCards');
}

export const useSortedItems = (items: readonly CatechismItem[]): CatechismItem[] => useMemo(() => sortedItems(items), [items]);
