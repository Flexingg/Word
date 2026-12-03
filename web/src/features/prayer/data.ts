import { useMemo } from 'react';
import { useCollection, useWriter, type PrayerData } from '../../data';
import { PrayerIndex, type Group, type Person, type Prayer } from '../../lib/prayer/model';

/** Live prayers, people and groups plus the grouping index and the combined sync state. */
export function usePrayerData() {
  const p = useCollection('prayers');
  const people = useCollection('prayerPeople');
  const groups = useCollection('prayerGroups');
  const index = useMemo(() => new PrayerIndex(p.docs, people.docs, [...groups.docs].sort((a, b) => a.sort - b.sort)), [p.docs, people.docs, groups.docs]);
  return {
    index,
    loading: p.loading || people.loading || groups.loading,
    fromCache: p.fromCache || people.fromCache || groups.fromCache,
    hasPendingWrites: p.hasPendingWrites || people.hasPendingWrites || groups.hasPendingWrites,
  };
}

export function blankPrayer(over: Partial<PrayerData> & { title: string }): PrayerData {
  return { details: '', status: 'active', answerNote: '', prayedCount: 0, verses: [], reminders: [], ...over };
}

/** Writes shared by the list, the editor and the pray-now flow. */
export function usePrayerActions(index: PrayerIndex) {
  const prayers = useWriter('prayers');
  const people = useWriter('prayerPeople');
  const groups = useWriter('prayerGroups');

  return useMemo(
    () => ({
      /** Increments the prayed count and stamps lastPrayed. */
      prayed(p: Pick<Prayer, 'id' | 'prayedCount'>) {
        return prayers.patch(p.id, { prayedCount: p.prayedCount + 1, lastPrayed: Date.now() });
      },
      savePerson(id: string | undefined, name: string, note: string, groupIds: string[]): string {
        const data = { name: name.trim(), note: note.trim(), groupIds };
        if (id) {
          void people.put(data, id);
          return id;
        }
        return people.put(data).id;
      },
      /** Removes a person; their prayers stay and move to the prayer life of the user. */
      deletePerson(id: string) {
        for (const p of index.all) if (p.personId === id) void prayers.patch(p.id, { personId: undefined });
        return people.remove(id);
      },
      addGroup(name: string): string | undefined {
        const n = name.trim();
        if (!n || index.groups.some((g: Group) => g.name.toLowerCase() === n.toLowerCase())) return undefined;
        return groups.put({ name: n, sort: Math.max(-1, ...index.groups.map((g) => g.sort)) + 1 }).id;
      },
      renameGroup(g: Group, name: string) {
        if (name.trim()) void groups.patch(g.id, { name: name.trim() });
      },
      deleteGroup(id: string) {
        for (const p of index.people as readonly Person[]) if (p.groupIds.includes(id)) void people.patch(p.id, { groupIds: p.groupIds.filter((x) => x !== id) });
        for (const p of index.all) if (p.groupId === id) void prayers.patch(p.id, { groupId: undefined });
        return groups.remove(id);
      },
    }),
    [prayers, people, groups, index],
  );
}
